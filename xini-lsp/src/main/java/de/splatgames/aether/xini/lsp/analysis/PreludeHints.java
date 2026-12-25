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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Tells where a file gives one of its own things a name that the standard library has too.
 *
 * <p>The hint stands at items of scripts, imports and unit declarations, not at parameters, locals and patterns, which
 * a reader sees beside their use. The functions that exist to stop a script have the warning {@code XINI2814} in files
 * that may take their names, so they get the hint in older files only. A name that the file rejected, as an import
 * of an item without {@code pub} or a unit with an error at its declaration, has no hint, because it names nothing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreludeHints {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     */
    private PreludeHints() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns one {@code XINI7205} hint for every name of the root document that the library has too.
     *
     * @param load load of the check
     * @return hints at the names, ascending, in the model's unit of the root document
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> hints(@NotNull final XiniEditorLoad load) {
        Objects.requireNonNull(load, "load");
        if (load.own() == null) {
            return List.of();
        }
        final QueryEngine evaluator = load.evaluator();
        final FileKey file = load.rootFile();
        final boolean ranked = evaluator.get(XiniModelQueries.HEADER, file).versionMinor()
                >= PreludeNames.RANKED_SINCE;
        final ScriptItems items = evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final List<Diagnostic> hints = new ArrayList<>();
        int steps = 0;
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            if (steps++ % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            if (declaration.isAccepted()) {
                add(hints, declaration.symbol().name().text(), declaration.symbol().namespace(),
                        declaration.nameSpan(), ranked);
            }
        }
        for (final ScriptItems.UseItem use : items.uses()) {
            if (steps++ % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            final String name = use.localName().text();
            for (final XiniNamespace namespace : List.of(XiniNamespace.TYPE, XiniNamespace.VALUE)) {
                if (since(name, namespace) != PreludeNames.ABSENT && exports(load, use, namespace)) {
                    add(hints, name, namespace, use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan(), ranked);
                    break;
                }
            }
        }
        for (final ScriptItems.PreludeUse use : items.preludeUses()) {
            if (steps++ % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            if (use.aliasSpan() != null && !use.localName().equals(use.name())) {
                add(hints, use.localName().text(), PreludeNames.namespaceOf(use.name().text()), use.aliasSpan(),
                        ranked);
            }
        }
        for (final QuantityDeclaration quantity : evaluator.get(XiniModelQueries.QUANTITY_TYPES, file)
                .declarations()) {
            if (steps++ % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            if (!quantity.isPoisoned()) {
                add(hints, ScriptIdentifiers.normalize(quantity.name()), XiniNamespace.TYPE, quantity.nameSpan(),
                        ranked);
            }
        }
        hints.sort(Comparator.comparingInt(hint -> hint.labels().getFirst().span().start()));
        return hints;
    }

    /**
     * Adds the hint for one name if the library has it.
     *
     * @param hints the hints so far
     * @param name the normalised name
     * @param namespace the namespace in which the file binds the name
     * @param span the span of the name
     * @param ranked whether the version of the file lets its own names win
     */
    private static void add(@NotNull final List<Diagnostic> hints, @NotNull final String name,
                            @NotNull final XiniNamespace namespace, @NotNull final Span span, final boolean ranked) {
        final int since = since(name, namespace);
        if (since == PreludeNames.ABSENT
                || ranked && namespace == XiniNamespace.VALUE && PreludeNames.isCheckFunction(name)) {
            return;
        }
        hints.add(Diagnostic.builder(XiniLspCodes.ALSO_IN_PRELUDE, XiniLspCodes.ALSO_IN_PRELUDE.message(
                        Arg.code("name", name), Arg.code("prelude", ScriptModuleNames.PRELUDE),
                        Arg.text("version", "1." + since), Arg.code("path", PreludeNames.path(name))))
                .primary(span, null)
                .build());
    }

    /**
     * Finds the minor version of the language that has a name of the library.
     *
     * @param name the normalised name
     * @param namespace the namespace of the name
     * @return the minor version, or {@link PreludeNames#ABSENT} when the library has no such name there
     */
    private static int since(@NotNull final String name, @NotNull final XiniNamespace namespace) {
        return switch (namespace) {
            case TYPE -> CheckType.isBuiltInName(name) ? 0 : PreludeNames.ABSENT;
            case VALUE -> PreludeNames.minorOf(name);
            case EXTERN -> PreludeNames.ABSENT;
        };
    }

    /**
     * Reports whether the file that an import names has the imported name in a namespace.
     *
     * @param load load of the check
     * @param use the import
     * @param namespace the namespace
     * @return whether the file declares such an item or quantity type with {@code pub}, which is what an import takes
     */
    private static boolean exports(@NotNull final XiniEditorLoad load, @NotNull final ScriptItems.UseItem use,
                                   @NotNull final XiniNamespace namespace) {
        final String name = use.name().text();
        for (final ResourceId target : load.evaluator().get(XiniModelQueries.MODULE_TABLE, load.key())
                .filesOf(use.module())) {
            final FileKey file = new FileKey(load.key(), target);
            final ScriptItems.Declaration item = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file)
                    .find(name, namespace);
            if (item != null) {
                return item.isPublic();
            }
            final QuantityDeclaration quantity = namespace == XiniNamespace.TYPE
                    ? load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, file).find(name) : null;
            if (quantity != null) {
                return quantity.isPublic() && !quantity.isPoisoned();
            }
        }
        return false;
    }
}
