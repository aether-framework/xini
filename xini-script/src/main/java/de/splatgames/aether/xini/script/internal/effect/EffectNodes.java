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

package de.splatgames.aether.xini.script.internal.effect;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Lists every script of the files of a load that run scripts, in a fixed order, and checks them in slices.
 *
 * <p>A query execution may record a bounded number of dependencies, and a load may hold a million keys. So the
 * analysis of the whole load never demands one query per script itself: it demands one slice per {@link #SLICE}
 * scripts, and each slice demands the checked body, the direct facts and the few marks of its scripts. The list holds
 * section scripts first, in the order of the files and of the table, then the functions, constants and methods of the
 * {@code script} blocks of each file.
 *
 * @param nodes the scripts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record EffectNodes(@NotNull List<Node> nodes) {

    /**
     * Number of scripts in one slice.
     */
    public static final int SLICE = 4_096;

    /**
     * Copies the list.
     *
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EffectNodes {
        nodes = List.copyOf(nodes);
    }

    /**
     * Lists the scripts of a load.
     *
     * @param context active query context
     * @param load the load
     * @return the scripts
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static EffectNodes build(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final List<Node> result = new ArrayList<>();
        final Set<KeyDefinition> seen = new HashSet<>();
        final Set<ItemRef> items = new HashSet<>();
        final ScriptScopes scopes = context.get(XiniScriptQueries.SCOPES, load);
        for (final KeyTable.FileKeys file : context.get(KeyQueries.KEY_TABLE, load).files()) {
            if (scopes.fileScope(file.file()) == null) {
                continue;
            }
            for (final KeyTable.Item item : file.items()) {
                context.checkCancelled();
                final KeyDefinition definition = new KeyDefinition(new FileKey(load, file.file()), item.path());
                if (item.kind() != KeyTable.Kind.DATA && seen.add(definition)) {
                    result.add(new Node(definition, null, item.kind(), item.declaredSecret()));
                }
            }
        }
        for (final ResourceId file : scopes.analysedFiles()) {
            final FileKey key = new FileKey(load, file);
            final ScriptItems found = context.get(XiniScriptQueries.SCRIPT_ITEMS, key);
            for (final ScriptItems.Declaration declaration : found.declarations()) {
                context.checkCancelled();
                final ItemKind kind = declaration.symbol().kind();
                final ItemRef item = new ItemRef(key, declaration.symbol().name().text());
                if (declaration.isAccepted() && (kind == ItemKind.FN || kind == ItemKind.CONST) && items.add(item)) {
                    result.add(new Node(null, item, null, false));
                }
            }
            for (final ScriptItems.ImplBlock block : found.impls()) {
                final String owner = block.typeName().text();
                final ScriptItems.Declaration type = found.find(owner, XiniNamespace.TYPE);
                if (type == null || (type.symbol().kind() != ItemKind.STRUCT
                        && type.symbol().kind() != ItemKind.ENUM)) {
                    continue;
                }
                for (final ScriptItems.Method method : block.methods()) {
                    context.checkCancelled();
                    final ItemRef item = new ItemRef(key, owner, method.name().text());
                    if (items.add(item)) {
                        result.add(new Node(null, item, null, false));
                    }
                }
            }
        }
        return new EffectNodes(result);
    }

    /**
     * Returns the number of slices.
     *
     * @return the number of slices that cover the list
     */
    int slices() {
        return (this.nodes.size() + SLICE - 1) / SLICE;
    }

    /**
     * Checks one slice of the scripts of a load and reads their direct facts.
     *
     * @param context active query context
     * @param slice the load and the number of the slice
     * @return the facts of each script of the slice, in the order of the list
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Slice slice(@NotNull final QueryContext context, @NotNull final SliceKey slice) {
        final List<Node> all = context.get(KeyQueries.EFFECT_NODES, slice.load()).nodes();
        final int start = Math.min(all.size(), slice.index() * SLICE);
        final int end = Math.min(all.size(), start + SLICE);
        final List<Entry> result = new ArrayList<>(end - start);
        for (final Node node : all.subList(start, end)) {
            context.checkCancelled();
            final KeyDefinition definition = node.definition();
            if (definition == null) {
                final ItemRef item = Objects.requireNonNull(node.item(), "item");
                if (isConstant(context, item)) {
                    context.get(XiniScriptQueries.CONSTANT_BODY, item);
                    result.add(new Entry(BodyEffects.NONE, false, null));
                } else {
                    result.add(new Entry(context.get(KeyQueries.ITEM_EFFECTS, item), false, null));
                }
                continue;
            }
            context.get(XiniScriptQueries.CHECKED_KEY, definition);
            final BodyEffects effects = context.get(KeyQueries.KEY_EFFECTS, definition);
            final KeyTable.Kind kind = Objects.requireNonNull(node.kind(), "kind");
            final boolean secret = kind.isFunction() && context.get(KeyQueries.KEY_OUTLINE, definition).secret();
            Span name = null;
            if (kind == KeyTable.Kind.MUT_FUNCTION) {
                final SyntaxNode syntax = context.get(KeyQueries.KEY_SCRIPT, definition).node();
                final SyntaxToken token = syntax == null ? null : new FunctionItemView(syntax).nameToken();
                name = token == null ? syntax == null ? null : syntax.span() : token.span();
            }
            result.add(new Entry(effects, secret, name));
        }
        return new Slice(result);
    }

    /**
     * Tells a constant from a function.
     *
     * @param context active query context
     * @param item an item that the list holds
     * @return whether it is a constant
     */
    private static boolean isConstant(@NotNull final QueryContext context, @NotNull final ItemRef item) {
        if (item.owner() != null) {
            return false;
        }
        final ScriptItems.Declaration declaration = context.get(XiniScriptQueries.SCRIPT_ITEMS, item.file())
                .find(item.name(), XiniNamespace.VALUE);
        return declaration != null && declaration.symbol().kind() == ItemKind.CONST;
    }

    /**
     * Describes one script.
     *
     * @param definition the section script, or {@code null} for an item
     * @param item the item, or {@code null} for a section script
     * @param kind kind of the section script, or {@code null} for an item
     * @param declared whether the own file of a section script says {@code secret}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Node(@Nullable KeyDefinition definition, @Nullable ItemRef item, @Nullable KeyTable.Kind kind,
                boolean declared) {
    }

    /**
     * Names one slice.
     *
     * @param load the load
     * @param index number of the slice, from zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SliceKey(@NotNull LoadKey load, int index) {

        /**
         * Rejects a missing load and a negative number.
         *
         * @throws NullPointerException if {@code load} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SliceKey {
            Objects.requireNonNull(load, "load");
            if (index < 0) {
                throw new IllegalArgumentException("a slice has no negative number");
            }
        }
    }

    /**
     * Holds the facts of the scripts of one slice.
     *
     * @param entries the facts, in the order of the list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slice(@NotNull List<Entry> entries) {

        /**
         * Copies the list.
         *
         * @throws NullPointerException if the list or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Slice {
            entries = List.copyOf(entries);
        }
    }

    /**
     * Holds the facts of one script.
     *
     * @param effects what the body does itself
     * @param secretPath whether a section function stands at a {@code secret} path
     * @param name the name of a {@code mut fn}, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull BodyEffects effects, boolean secretPath, @Nullable Span name) {

        /**
         * Rejects missing facts.
         *
         * @throws NullPointerException if {@code effects} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Entry {
            Objects.requireNonNull(effects, "effects");
        }
    }
}
