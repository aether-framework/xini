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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Symbols that a condition at the caret can read, each with its origin and never with its value.
 *
 * <p>The symbols that the file defines above the caret come first, then those of the host, then those of the language.
 * Each group is sorted by name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SymbolItems {

    /**
     * Steps between two polls of the cancellation.
     */
    private static final int POLL = 1_024;

    /**
     * Prevents construction of the source.
     */
    private SymbolItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the symbols in force at the caret.
     *
     * @param at the caret
     * @param caret the name of a symbol
     * @return the items in their order; for {@code #undef} only what a file may remove
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@NotNull final LoadedCaret at,
                                                    @NotNull final CaretContext.Symbol caret) {
        final XiniLoadOptions options = at.load().evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS,
                at.load().key());
        final XiniSymbols host = (options == null ? XiniSymbols.platform() : options.symbols())
                .withMinor(Math.max(0, at.document().detection().markerMinor()));
        final Map<String, Integer> defined = new TreeMap<>();
        final Set<String> removed = new HashSet<>();
        read(at, caret.limit(), host, defined, removed);

        final List<CompletionItem> items = new ArrayList<>();
        for (final Map.Entry<String, Integer> entry : defined.entrySet()) {
            items.add(item(entry.getKey(), ItemTexts.definedAt(at.file().resource(), entry.getValue())));
        }
        final Set<String> names = new TreeSet<>(host.names());
        names.removeAll(defined.keySet());
        names.removeAll(removed);
        for (final XiniSymbols.Origin origin : List.of(XiniSymbols.Origin.HOST, XiniSymbols.Origin.BUILT_IN)) {
            for (final String name : names) {
                if (host.originOf(name) == origin && (!caret.undef() || host.isOverridable(name))) {
                    items.add(item(name, ItemTexts.origin(origin)));
                }
            }
        }
        return List.copyOf(items);
    }

    /**
     * Reads the definitions of the header that are in force at an offset.
     *
     * @param at the caret
     * @param limit the offset before which a definition counts
     * @param host the symbols that the file starts with
     * @param defined receives the one-based line of every definition by its name
     * @param removed receives the names that the file has removed
     */
    private static void read(@NotNull final LoadedCaret at, final int limit, @NotNull final XiniSymbols host,
                             @NotNull final Map<String, Integer> defined, @NotNull final Set<String> removed) {
        final SyntaxNode header = at.document().syntax().root().child(XiniKind.HEADER.kind());
        if (header == null) {
            return;
        }
        int steps = 0;
        for (final SyntaxNode node : header.descendants()) {
            if (++steps % POLL == 0) {
                at.context().cancellation().checkCancelled();
            }
            final int start = node.range().start();
            if (start >= limit) {
                return;
            }
            final boolean define = XiniKind.of(node.kind()) == XiniKind.DEFINE_DIRECTIVE;
            if (!define && XiniKind.of(node.kind()) != XiniKind.UNDEF_DIRECTIVE || !at.isInForce(start)
                    || at.active().excludes(start, limit)) {
                continue;
            }
            final String name = nameOf(define ? new DefineDirectiveView(node).name()
                    : new UndefDirectiveView(node).name(), host);
            if (name == null) {
                continue;
            }
            if (define) {
                defined.put(name, at.document().unit().text().lines().lineOf(start) + 1);
                removed.remove(name);
            } else {
                defined.remove(name);
                removed.add(name);
            }
        }
    }

    /**
     * Returns the name of a definition that counts.
     *
     * @param token the token of the name, or {@code null}
     * @param host the symbols that the file starts with
     * @return the name, or {@code null} when it is malformed or not the file's to define
     */
    @Nullable
    private static String nameOf(@Nullable final SyntaxToken token, @NotNull final XiniSymbols host) {
        final String name = token == null ? "" : token.text();
        return XiniSymbols.isValidName(name) && !XiniSymbols.isReservedForFiles(name)
                && (host.find(name) == null || host.isOverridable(name)) ? name : null;
    }

    /**
     * Creates the item of a symbol.
     *
     * @param name the name
     * @param origin where the symbol comes from
     * @return the item
     */
    @NotNull
    private static CompletionItem item(@NotNull final String name, @NotNull final String origin) {
        return CompletionItem.of(name, CompletionKind.CONSTANT).withDetail(origin);
    }
}
