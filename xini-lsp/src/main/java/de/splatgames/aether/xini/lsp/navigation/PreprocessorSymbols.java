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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniLevel;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Marks the symbols of the preprocessor: where {@code #define} and {@code #undef} name them and where conditions test
 * them.
 *
 * <p>The symbols are read from the syntax tree alone, so they are marked in a file that does not load and in a branch
 * that is not active. A name that no symbol can have, such as {@code S(x)} in {@code #define S(x) x}, is none.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreprocessorSymbols {

    /**
     * Nodes visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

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
        final List<Occurrence> found = occurrences(context.syntax().tree().root(),
                context.cancellation());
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
     * Finds the symbol at a caret.
     *
     * <p>A name in a value or script is one only where the file defines it, or where the application or the language
     * does; every other name there means something else.
     *
     * @param load the load of the requesting document
     * @param offset the caret in UTF-16 units
     * @return the symbol, or {@code null} when none stands there
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Symbol at(@NotNull final NavigationLoad load, final int offset) {
        final XiniDocument document = document(load);
        if (document == null) {
            return null;
        }
        final List<Occurrence> found = occurrences(document.syntax().root(), load.cancellation());
        for (final Occurrence occurrence : found) {
            if (occurrence.range().start() <= offset && offset <= occurrence.range().end()) {
                return new Symbol(occurrence.name(), occurrence.range(), defines(found, occurrence.name()));
            }
        }
        final Site site = load.siteAt(offset);
        if (site instanceof final Site.SymbolUse use) {
            final String name = plain(use.name());
            final boolean defined = defines(found, name);
            return defined || use.state() == Site.SymbolState.HOST || use.state() == Site.SymbolState.BUILT_IN
                    ? new Symbol(name, use.span().range(), defined) : null;
        }
        if (site == null || site instanceof Site.KeyValue) {
            for (final Occurrence value : values(document, load.cancellation())) {
                if (value.range().start() <= offset && offset <= value.range().end()
                        && defines(found, value.name())) {
                    return new Symbol(value.name(), value.range(), true);
                }
            }
        }
        return null;
    }

    /**
     * Lists the places of a symbol in the requesting document, which no symbol leaves.
     *
     * <p>A place is listed when it means the symbol or may mean it: what a value {@code ${NAME}} reads in a branch that
     * is not active is not known, so it is listed even when the file also declares something else with the name.
     *
     * @param load the load of the requesting document
     * @param name the name of the symbol
     * @param declarations whether the {@code #define} lines are listed
     * @return the places in offset order, those of branches that are not active included
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<FileRange> references(@NotNull final NavigationLoad load, @NotNull final String name,
                                      final boolean declarations) {
        final XiniDocument document = document(load);
        if (document == null) {
            return List.of();
        }
        final Set<TextRange> ranges = new TreeSet<>(Comparator.comparingInt(TextRange::start)
                .thenComparingInt(TextRange::end));
        for (final Occurrence occurrence : occurrences(document.syntax().root(), load.cancellation())) {
            if (occurrence.name().equals(name) && (declarations || !occurrence.defines())) {
                ranges.add(occurrence.range());
            }
        }
        final Map<Integer, Site> sites = new HashMap<>();
        for (final Site site : load.index(load.document()).all()) {
            if (site instanceof final Site.SymbolUse use) {
                if (plain(use.name()).equals(name)) {
                    ranges.add(use.span().range());
                }
            } else if (!(site instanceof Site.KeyValue)) {
                sites.put(site.nameSpan().start(), site);
            }
        }
        for (final Occurrence value : values(document, load.cancellation())) {
            if (value.name().equals(name) && !sites.containsKey(value.range().start())) {
                ranges.add(value.range());
            }
        }
        final List<FileRange> result = new ArrayList<>();
        for (final TextRange range : ranges) {
            final FileRange host = load.load().locate(Span.of(document.unit().id(), range));
            if (host != null && result.size() < XiniReferences.MAX_REFERENCES) {
                result.add(host);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the requesting document as its load read it.
     *
     * @param load the load
     * @return the document, or {@code null} when it was not read or is an INI file, which has no symbols
     */
    @Nullable
    static XiniDocument document(@NotNull final NavigationLoad load) {
        for (final XiniDocument document : load.load().graph().documents()) {
            if (load.document().equals(document.unit().resource())) {
                return document.level() == XiniLevel.XINI ? document : null;
            }
        }
        return null;
    }

    /**
     * Reports whether a {@code #define} of the file names a symbol, in any branch.
     *
     * @param found the symbols of the directives
     * @param name the name of the symbol
     * @return whether one does
     */
    private static boolean defines(@NotNull final List<Occurrence> found, @NotNull final String name) {
        return found.stream().anyMatch(occurrence -> occurrence.defines() && occurrence.name().equals(name));
    }

    /**
     * Returns the name of a symbol as its directive writes it.
     *
     * @param written the name as a script writes it, which may have blanks beside its dots
     * @return the name without blanks
     */
    @NotNull
    static String plain(@NotNull final String written) {
        return written.chars().noneMatch(Character::isWhitespace) ? written
                : written.codePoints().filter(character -> !Character.isWhitespace(character)).collect(
                        StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    /**
     * Collects the values that are one name, as in {@code ${NAME}}, whatever the name means.
     *
     * @param document the file
     * @param cancellation request cancellation
     * @return the names in offset order
     */
    @NotNull
    static List<Occurrence> values(@NotNull final XiniDocument document, @NotNull final Cancellation cancellation) {
        final List<Occurrence> found = new ArrayList<>();
        int count = 0;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final TextRange name = node.kind().equals(XiniKind.COMPUTED_VALUE.kind())
                    ? DirectiveSites.wholeName(document.text(), node) : null;
            if (name != null) {
                found.add(new Occurrence(document.text().substring(name.start(), name.end()), name,
                        DocumentHighlightKind.READ, false));
            }
        }
        return found;
    }

    /**
     * Collects every symbol that a directive names.
     *
     * @param root the root of the syntax of a file
     * @param cancellation request cancellation
     * @return the occurrences in offset order
     */
    @NotNull
    static List<Occurrence> occurrences(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
        final List<Occurrence> found = new ArrayList<>();
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
        open.push(root);
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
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
            case DEFINE_DIRECTIVE -> of(new DefineDirectiveView(node).name(), DocumentHighlightKind.WRITE, true);
            case UNDEF_DIRECTIVE -> of(new UndefDirectiveView(node).name(), DocumentHighlightKind.WRITE, false);
            // Only the ifdef forms have a symbol of their own; a condition has symbol references.
            case IF_DIRECTIVE, ELIF_DIRECTIVE ->
                    of(new ConditionalDirectiveView(node).symbol(), DocumentHighlightKind.READ, false);
            case SYMBOL_REF -> {
                final ConditionExpressionView reference = new ConditionExpressionView(node);
                final String name = reference.symbolName();
                final List<SyntaxToken> parts = reference.symbolParts();
                yield name == null || !XiniSymbols.isValidName(name) ? null : new Occurrence(name,
                        TextRange.of(parts.getFirst().range().start(), parts.getLast().range().end()),
                        DocumentHighlightKind.READ, false);
            }
            default -> null;
        };
    }

    /**
     * Reports whether a token stands in a directive where a symbol belongs and is no name of one.
     *
     * @param token the token
     * @return whether it does
     */
    static boolean isMalformed(@NotNull final SyntaxToken token) {
        final XiniKind kind = XiniKind.of(token.parent().kind());
        if (kind == null || XiniSymbols.isValidName(token.text())) {
            return false;
        }
        final SyntaxToken name = switch (kind) {
            case DEFINE_DIRECTIVE -> new DefineDirectiveView(token.parent()).name();
            case UNDEF_DIRECTIVE -> new UndefDirectiveView(token.parent()).name();
            case IF_DIRECTIVE, ELIF_DIRECTIVE -> new ConditionalDirectiveView(token.parent()).symbol();
            default -> null;
        };
        return name != null && name.range().equals(token.range());
    }

    /**
     * Returns the occurrence of a symbol that is one token.
     *
     * @param token the name, or {@code null}
     * @param kind whether the name is defined or read
     * @param defines whether the directive gives the symbol its value
     * @return the occurrence, or {@code null} without a name that a symbol can have
     */
    @Nullable
    private static Occurrence of(@Nullable final SyntaxToken token, @NotNull final DocumentHighlightKind kind,
                                 final boolean defines) {
        return token == null || !XiniSymbols.isValidName(token.text()) ? null
                : new Occurrence(token.text(), token.range(), kind, defines);
    }

    /**
     * One symbol in the text.
     *
     * @param name name of the symbol, with its dots
     * @param range range of the name
     * @param kind whether the name is defined or read
     * @param defines whether the place is the name in a {@code #define}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Occurrence(@NotNull String name, @NotNull TextRange range, @NotNull DocumentHighlightKind kind,
                      boolean defines) {
    }

    /**
     * The symbol at a caret.
     *
     * @param name name of the symbol, with its dots
     * @param range range of the whole name at the caret
     * @param defined whether a {@code #define} of the file names it, in any branch
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Symbol(@NotNull String name, @NotNull TextRange range, boolean defined) {
    }
}
