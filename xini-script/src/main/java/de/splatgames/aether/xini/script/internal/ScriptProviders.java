/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.item.ExternCollector;
import de.splatgames.aether.xini.script.internal.item.ExternMatcher;
import de.splatgames.aether.xini.script.internal.item.ItemCollector;
import de.splatgames.aether.xini.script.internal.item.ScopeBuilder;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.syntax.SyntaxForwarding;
import de.splatgames.aether.xini.script.internal.type.TypeTableBuilder;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Implements XINI script query definitions.
 *
 * <p>Malformed script input produces diagnostics and poison results rather than exceptions. The class has no state and
 * grants no ambient authority; every source document arrives through model queries.
 *
 * <h2>Thread safety</h2>
 * All methods are pure query providers and are safe under evaluator-managed concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ScriptProviders {
    /**
     * Prevents construction of the static provider container.
     */
    private ScriptProviders() {
        throw new AssertionError("no instances");
    }

    /**
     * Obtains structured script syntax without replacing the loaded document tree.
     *
     * <p>Inactive-branch demotion intentionally mirrors the model condition reporter because its implementation is
     * package-private. The original labels and fixes are retained under {@code XINI1716}.
     *
     * @param context active query context
     * @param key file key
     * @return structured syntax or an unavailable result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static ScriptSyntax scriptSyntax(@NotNull final QueryContext context, @NotNull final FileKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        if (document.image() == null || document.level() != XiniLevel.XINI) {
            return ScriptSyntax.absent(document);
        }
        final XiniHeader header = context.get(XiniModelQueries.HEADER, key);
        if (!header.isVersionSupported()
                || context.get(XiniModelQueries.SCRIPT_MODE, key).effective() != ScriptMode.ALLOW) {
            return ScriptSyntax.absent(document);
        }
        if (document.options().scriptStructure() != ScriptStructure.OPAQUE
                || !hasScriptBody(document.syntax(), context.cancellation())) {
            // without a script body both parses are the same
            return ScriptSyntax.of(document, document.syntax());
        }
        final XiniParse structured = structured(document, document.unit(), context.cancellation());
        SyntaxForwarding.forward(context, document, structured,
                context.get(XiniModelQueries.ACTIVE_ITEMS, key));
        return ScriptSyntax.of(document, structured.tree());
    }

    /**
     * Reports whether a tree holds the body of a script. Every script form has one, also when it is not complete.
     *
     * @param tree the tree
     * @param cancellation token that ends the walk
     * @return whether a structured parse can differ from the tree
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    private static boolean hasScriptBody(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        final SyntaxKind body = XiniKind.SCRIPT_BODY.kind();
        final Deque<GreenNode> pending = new ArrayDeque<>();
        pending.push(tree.green());
        int visited = 0;
        while (!pending.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final GreenNode node = pending.pop();
            if (node.kind().equals(body)) {
                return true;
            }
            for (int index = node.childCount() - 1; index >= 0; index--) {
                if (node.child(index) instanceof final GreenNode child) {
                    pending.push(child);
                }
            }
        }
        return false;
    }

    /**
     * Parses a text with the structure of its scripts.
     *
     * @param document document whose level and options apply
     * @param unit the text, which may differ from that of the document
     * @param cancellation token that ends the parse
     * @return the parse with its own diagnostics
     * @since 0.2.0
     */
    @NotNull
    public static XiniParse structured(@NotNull final XiniDocument document, @NotNull final SourceUnit unit,
                                       @NotNull final Cancellation cancellation) {
        return XiniLanguage.of(document.level(),
                document.options().withScriptStructure(ScriptStructure.STRUCTURED)).parse(unit, cancellation);
    }

    /**
     * Collects script items from one structured file.
     *
     * @param context active query context
     * @param key file key
     * @return immutable collected items
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptItems scriptItems(@NotNull final QueryContext context, @NotNull final FileKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final ScriptSyntax syntax = context.get(XiniScriptQueries.SCRIPT_SYNTAX, key);
        if (syntax.tree() == null) {
            return ScriptItems.empty(key.resource());
        }
        return ItemCollector.collect(key.resource(), syntax, context.get(XiniModelQueries.ACTIVE_ITEMS, key),
                context.get(XiniModelQueries.HEADER, key), context.get(XiniModelQueries.QUANTITY_TYPES, key),
                context.diagnostics(), context.cancellation());
    }

    /**
     * Builds lowered script types for one load.
     *
     * @param context active query context
     * @param key load key
     * @return immutable type table
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TypeTable typeTable(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return TypeTableBuilder.build(Objects.requireNonNull(context, "context"), Objects.requireNonNull(key, "key"));
    }

    /**
     * Builds script name scopes for one load.
     *
     * @param context active query context
     * @param key load key
     * @return immutable scope result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptScopes scopes(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return ScopeBuilder.build(Objects.requireNonNull(context, "context"), Objects.requireNonNull(key, "key"));
    }

    /**
     * Collects the host functions and capabilities that one file declares.
     *
     * @param context active query context
     * @param key file key
     * @return immutable declarations, empty for a file whose script is not analysed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ExternDeclarations externDeclarations(@NotNull final QueryContext context,
                                                        @NotNull final FileKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final ScriptSyntax syntax = context.get(XiniScriptQueries.SCRIPT_SYNTAX, key);
        if (syntax.tree() == null) {
            return ExternDeclarations.EMPTY;
        }
        return ExternCollector.collect(syntax.tree().root(), context.get(XiniModelQueries.ACTIVE_ITEMS, key),
                context.get(XiniScriptQueries.SCRIPT_ITEMS, key), context.diagnostics(), context.cancellation());
    }

    /**
     * Matches the declared host functions and capabilities of one load against the grants of the host.
     *
     * @param context active query context
     * @param key load key
     * @return immutable bindings
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ExternBindings externBindings(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return ExternMatcher.match(Objects.requireNonNull(context, "context"), Objects.requireNonNull(key, "key"));
    }

    /**
     * Demands every check of the scripts of a load, so that their diagnostics are accumulated under one query.
     *
     * <p>The order is fixed, so two evaluators give the same diagnostics in the same order: the bindings, the
     * dependencies, the effects, whose slices check every body of the files that run scripts in a fixed order, and the
     * write grants. Only a few queries are demanded here, so a large load does not exceed the dependencies that one
     * execution may record.
     *
     * @param context active query context
     * @param key the load
     * @return {@code true}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Boolean scriptCheck(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        context.get(XiniScriptQueries.EXTERN_BINDINGS, key);
        context.get(XiniScriptQueries.KEY_DEPENDENCIES, key);
        context.get(XiniScriptQueries.SCRIPT_EFFECTS, key);
        context.get(KeyQueries.WRITE_GRANTS, key);
        context.get(KeyQueries.OVERRIDE_KINDS, key);
        return Boolean.TRUE;
    }
}
