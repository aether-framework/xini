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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.internal.item.ScriptBlockWalk;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lists the script sites of one file for its audit row.
 *
 * <p>The sites of sections - computed values, functions and checks - are listed in every script mode, at the start of
 * the key path or of the item, so that a file shows the same rows whether its scripts run or not. A file whose scripts
 * are analysed adds the functions and methods of its {@code script} blocks; one that is not analysed lists each active
 * block as one site, since its items were never collected. Constants and types are no sites. Sites in a branch that is
 * not taken are left out, as they can run in no mode.
 *
 * <p>The rows hold the place and kind of each site only. The uses of an analysed body and its transitive effects are
 * filled in by the script analysis; until then the lists are empty and the effects are
 * {@link AuditedScript.Effects#NONE}.
 *
 * <h2>Thread safety</h2>
 * An instance is confined to one query execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditSites {

    /**
     * Orders the sites of a file by position; two sites never share one, the kind only makes the order total.
     */
    @NotNull
    private static final Comparator<AuditedScript> ORDER = Comparator.comparingInt(AuditedScript::offset)
            .thenComparing(AuditedScript::kind);

    /**
     * Active query context.
     */
    @NotNull
    private final QueryContext context;
    /**
     * The file.
     */
    @NotNull
    private final FileKey key;
    /**
     * The document of the file.
     */
    @NotNull
    private final XiniDocument document;
    /**
     * The effective script mode of the file.
     */
    @NotNull
    private final ScriptMode mode;
    /**
     * Whether the scripts of the file are analysed.
     */
    private final boolean analysed;
    /**
     * Public paths of the file whose definition is secret.
     */
    @NotNull
    private final Set<XiniPath> secretPublic = new HashSet<>();
    /**
     * Local paths of the file whose definition is secret.
     */
    @NotNull
    private final Set<XiniPath> secretLocal = new HashSet<>();

    /**
     * Prepares the listing of one file.
     *
     * @param context active query context
     * @param key the file
     * @param document its document
     * @param mode its effective script mode
     * @param keys what the file defines, or {@code null} when the key table does not know the file
     */
    private AuditSites(@NotNull final QueryContext context, @NotNull final FileKey key,
                       @NotNull final XiniDocument document, @NotNull final ScriptMode mode,
                       @Nullable final KeyTable.FileKeys keys) {
        this.context = context;
        this.key = key;
        this.document = document;
        this.mode = mode;
        this.analysed = context.get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree() != null;
        if (keys != null) {
            for (final KeyTable.Item item : keys.items()) {
                if (item.secret()) {
                    (item.local() ? this.secretLocal : this.secretPublic).add(item.path());
                }
            }
        }
    }

    /**
     * Lists the script sites of one file.
     *
     * @param context active query context
     * @param key the file
     * @param document its document
     * @param mode its effective script mode
     * @param keys what the file defines, or {@code null} when the key table does not know the file
     * @param entries the entries of the file
     * @param active branch activity of the file
     * @return the sites in source order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<AuditedScript> collect(@NotNull final QueryContext context, @NotNull final FileKey key,
                                       @NotNull final XiniDocument document, @NotNull final ScriptMode mode,
                                       @Nullable final KeyTable.FileKeys keys, @NotNull final FileEntries entries,
                                       @NotNull final ActiveItems active) {
        return new AuditSites(context, key, document, mode, keys).collect(entries, active);
    }

    /**
     * Lists the sites.
     *
     * @param entries the entries of the file
     * @param active branch activity of the file
     * @return the sites in source order
     */
    @NotNull
    private List<AuditedScript> collect(@NotNull final FileEntries entries, @NotNull final ActiveItems active) {
        final Cancellation cancellation = this.context.cancellation();
        final List<AuditedScript> rows = new ArrayList<>();
        int count = 0;
        for (final Declaration declaration : entries.declarations()) {
            AuditBuilder.poll(cancellation, count++);
            if (declaration.value() instanceof XiniValue.Script) {
                final boolean local = declaration.effectiveModifiers().contains(XiniModifier.LOCAL);
                rows.add(this.row(AuditedScript.Kind.COMPUTED, declaration.path(), null, null,
                        declaration.keySpan().start(), declaration.isSecret() || this.isSecret(declaration.path(),
                                local)));
            }
        }
        for (final SectionItems.Item item : this.context.get(KeyQueries.SECTION_ITEMS, this.key).items()) {
            AuditBuilder.poll(cancellation, count++);
            if (item.active()) {
                final AuditedScript.Kind kind = switch (item.kind()) {
                    case FUNCTION -> AuditedScript.Kind.FUNCTION;
                    case MUT_FUNCTION -> AuditedScript.Kind.MUT_FUNCTION;
                    case CHECK -> AuditedScript.Kind.CHECK;
                    case DATA, COMPUTED -> throw new AssertionError("a section item is a function or a check");
                };
                rows.add(this.row(kind, item.path(), null, null, item.start(),
                        item.secret() || this.isSecret(item.path(), item.local())));
            }
        }
        if (this.analysed) {
            final ScriptItems items = this.context.get(XiniScriptQueries.SCRIPT_ITEMS, this.key);
            for (final ScriptItems.Declaration declaration : items.declarations()) {
                AuditBuilder.poll(cancellation, count++);
                if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.FN) {
                    rows.add(this.row(AuditedScript.Kind.ITEM_FUNCTION, null, null,
                            declaration.symbol().name().text(), declaration.span().start(), false));
                }
            }
            for (final ScriptItems.ImplBlock block : items.impls()) {
                for (final ScriptItems.Method method : block.methods()) {
                    AuditBuilder.poll(cancellation, count++);
                    rows.add(this.row(AuditedScript.Kind.METHOD, null, block.typeName().text(),
                            method.name().text(), method.span().start(), false));
                }
            }
        } else {
            for (final SyntaxNode block : ScriptBlockWalk.activeBlocks(this.document.syntax().root(), active,
                    cancellation)) {
                rows.add(this.row(AuditedScript.Kind.SCRIPT_BLOCK, null, null, null, block.range().start(), false));
            }
        }
        rows.sort(ORDER);
        return rows;
    }

    /**
     * Reports whether the file's definition of a path is secret, by itself or by a section of any file.
     *
     * @param path the path
     * @param local whether the definition is local
     * @return {@code true} for a secret definition
     */
    private boolean isSecret(@NotNull final XiniPath path, final boolean local) {
        return (local ? this.secretLocal : this.secretPublic).contains(path);
    }

    /**
     * Creates the row of one site.
     *
     * @param kind what the site is
     * @param path the path of a section site, or {@code null}
     * @param owner the type of a method, or {@code null}
     * @param name the name of an item, or {@code null}
     * @param offset the start of the key path, the item or the block
     * @param secret whether the site is secret
     * @return the row
     */
    @NotNull
    private AuditedScript row(@NotNull final AuditedScript.Kind kind, @Nullable final XiniPath path,
                              @Nullable final String owner, @Nullable final String name, final int offset,
                              final boolean secret) {
        final LineColumn position = AuditBuilder.position(this.document, offset);
        return new AuditedScript(this.key.resource(), kind, path, owner, name, offset, position.line() + 1,
                position.column() + 1, this.mode, this.analysed, secret, List.of(), List.of(), List.of(), List.of(),
                AuditedScript.Effects.NONE);
    }
}
