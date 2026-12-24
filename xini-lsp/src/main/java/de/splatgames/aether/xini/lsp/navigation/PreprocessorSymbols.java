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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Marks the symbols of the preprocessor: where {@code #define} and {@code #undef} name them and where conditions test
 * them.
 *
 * <p>The symbols are read from the syntax tree alone, so they are marked in a file that does not load and in a branch
 * that is not active.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreprocessorSymbols {

    /**
     * Prevents instances of a class with static members only.
     */
    private PreprocessorSymbols() {
    }

    /**
     * Returns the occurrences of the symbol at a caret offset.
     *
     * @param context active feature context
     * @param offset caret offset
     * @return the occurrences in offset order, empty when no symbol is at the offset
     */
    @NotNull
    static @Unmodifiable List<DocumentHighlight> highlights(
            @NotNull final FeatureContext context, @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        final List<Occurrence> found = occurrences(context);
        String symbol = null;
        for (final Occurrence occurrence : found) {
            if (occurrence.range().start() <= offset && offset <= occurrence.range().end()) {
                symbol = occurrence.name();
                break;
            }
        }
        if (symbol == null) {
            return List.of();
        }
        final List<DocumentHighlight> result = new ArrayList<>();
        for (final Occurrence occurrence : found) {
            if (occurrence.name().equals(symbol) && result.size() < XiniReferences.MAX_REFERENCES) {
                result.add(new DocumentHighlight(occurrence.range(), occurrence.kind()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Collects every symbol of the document.
     *
     * @param context active feature context
     * @return the occurrences in offset order
     */
    @NotNull
    private static List<Occurrence> occurrences(@NotNull final FeatureContext context) {
        final List<Occurrence> found = new ArrayList<>();
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
        open.push(context.syntax().tree().root());
        while (!open.isEmpty()) {
            context.cancellation().checkCancelled();
            final SyntaxNode node = open.pop();
            final Occurrence occurrence = occurrence(node);
            if (occurrence != null) {
                found.add(occurrence);
            }
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    open.push(child);
                }
            }
        }
        found.sort(Comparator.comparingInt((@NotNull final Occurrence occurrence) -> occurrence.range().start()));
        return found;
    }

    /**
     * Returns the symbol that a node names itself.
     *
     * @param node node of the tree
     * @return the occurrence, or {@code null} for a node that names no symbol
     */
    @Nullable
    private static Occurrence occurrence(@NotNull final SyntaxNode node) {
        final XiniKind kind = XiniKind.of(node.kind());
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case DEFINE_DIRECTIVE -> of(new DefineDirectiveView(node).name(), DocumentHighlightKind.WRITE);
            case UNDEF_DIRECTIVE -> of(new UndefDirectiveView(node).name(), DocumentHighlightKind.WRITE);
            // Only #ifdef and #ifndef have a symbol of their own; a condition has symbol references.
            case IF_DIRECTIVE -> of(new ConditionalDirectiveView(node).symbol(), DocumentHighlightKind.READ);
            case SYMBOL_REF -> {
                final ConditionExpressionView reference = new ConditionExpressionView(node);
                final String name = reference.symbolName();
                final List<SyntaxToken> parts = reference.symbolParts();
                yield name == null ? null : new Occurrence(name,
                        TextRange.of(parts.getFirst().range().start(), parts.getLast().range().end()),
                        DocumentHighlightKind.READ);
            }
            default -> null;
        };
    }

    /**
     * Returns the occurrence of a symbol that is one token.
     *
     * @param token the name, or {@code null}
     * @param kind whether the name is defined or read
     * @return the occurrence, or {@code null} without a name
     */
    @Nullable
    private static Occurrence of(@Nullable final SyntaxToken token, @NotNull final DocumentHighlightKind kind) {
        return token == null || token.range().isEmpty() ? null : new Occurrence(token.text(), token.range(), kind);
    }

    /**
     * One symbol in the text.
     *
     * @param name name of the symbol, with its dots
     * @param range range of the name
     * @param kind whether the name is defined or read
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Occurrence(@NotNull String name, @NotNull TextRange range, @NotNull DocumentHighlightKind kind) {
    }
}
