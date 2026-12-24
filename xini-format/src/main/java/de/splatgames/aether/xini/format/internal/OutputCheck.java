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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Verifies intended syntax rewrites, parser findings and formatter idempotence without exposing source text.
 *
 * <p>Token comparison canonicalizes only the rewrites performed by the node formatter: modifier order when enabled,
 * include quote style when enabled, marker version spelling, a trailing unit-list comma, and physical terminators
 * inside tokens. A requested marker insertion is omitted from the output sequence for comparison. BOM and end-of-file
 * trivia are compared separately because the framework token verifier intentionally ignores trivia.
 *
 * <p>Every failure becomes one fixed-text bug diagnostic. Walks are iterative, poll cancellation for every visited
 * element, and are bounded by the syntax frontend limits. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class OutputCheck {

    /**
     * Task marker used to add one canonical trailing unit-list comma.
     */
    @NotNull
    private static final String SYNTHETIC_COMMA = "synthetic-comma";

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private OutputCheck() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the first safety failure in token, diagnostic and idempotence order.
     *
     * @param input original parse
     * @param output parse of first-pass output
     * @param sortModifiers whether canonical modifier ordering is an allowed rewrite
     * @param quoteIncludePaths whether canonical include quoting is an allowed rewrite
     * @param markerInserted whether the first pass inserted the canonical marker
     * @param once complete first-pass output
     * @param twice complete second-pass output
     * @param cancellation token checked during every proportional comparison
     * @return one fixed-text bug diagnostic, or {@code null} when every check succeeds
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Nullable
    public static Diagnostic verify(@NotNull final XiniParse input,
                                    @NotNull final XiniParse output,
                                    final boolean sortModifiers,
                                    final boolean quoteIncludePaths,
                                    final boolean markerInserted,
                                    @NotNull final String once,
                                    @NotNull final String twice,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(once, "once");
        Objects.requireNonNull(twice, "twice");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final List<TokenValue> expected = normalizedTokens(
                input, sortModifiers, quoteIncludePaths, false, cancellation);
        final List<TokenValue> actual = normalizedTokens(
                output, sortModifiers, quoteIncludePaths, markerInserted, cancellation);
        final int mismatch = firstMismatch(expected, actual, cancellation);
        if (mismatch >= 0 || !retainedTrivia(input, cancellation).equals(retainedTrivia(output, cancellation))) {
            final Span span = mismatch >= 0 && mismatch < expected.size()
                    ? expected.get(mismatch).span()
                    : Span.of(input.unit().id(), input.tree().textLength(), input.tree().textLength());
            return diagnostic(XiniFormatCodes.TOKENS_CHANGED, span);
        }
        if (!diagnosticMultiset(input, cancellation).equals(diagnosticMultiset(output, cancellation))) {
            return diagnostic(XiniFormatCodes.DIAGNOSTICS_CHANGED, Span.empty(input.unit().id(),
                    changedDiagnostic(input, output, expected, actual, cancellation)));
        }
        if (!once.equals(twice)) {
            int same = 0;
            while (same < Math.min(once.length(), twice.length()) && once.charAt(same) == twice.charAt(same)) {
                same++;
            }
            return diagnostic(XiniFormatCodes.NOT_IDEMPOTENT, Span.empty(input.unit().id(),
                    start(expected, tokenAt(starts(actual, cancellation), same))));
        }
        return null;
    }

    /**
     * Reports whether two parses have equal token sequences after only configured formatter normalizations.
     *
     * @param left first parse
     * @param right second parse
     * @param sortModifiers whether canonical modifier ordering is an allowed rewrite
     * @param quoteIncludePaths whether canonical include quoting is an allowed rewrite
     * @param ignoreInsertedMarker whether one canonical marker in {@code right} is omitted
     * @param cancellation token checked during both walks and comparison
     * @return {@code true} when normalized tokens and retained file-mark trivia are equal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Contract(pure = true)
    public static boolean tokensEquivalent(@NotNull final XiniParse left,
                                           @NotNull final XiniParse right,
                                           final boolean sortModifiers,
                                           final boolean quoteIncludePaths,
                                           final boolean ignoreInsertedMarker,
                                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<TokenValue> expected = normalizedTokens(
                left, sortModifiers, quoteIncludePaths, false, cancellation);
        final List<TokenValue> actual = normalizedTokens(
                right, sortModifiers, quoteIncludePaths, ignoreInsertedMarker, cancellation);
        return firstMismatch(expected, actual, cancellation) < 0
                && retainedTrivia(left, cancellation).equals(retainedTrivia(right, cancellation));
    }

    /**
     * Builds one normalized token sequence through an explicit syntax-element stack.
     *
     * @param parse parse whose tokens are normalized
     * @param sortModifiers whether canonical modifier ordering is enabled
     * @param quoteIncludePaths whether canonical include quoting is enabled
     * @param skipMarker whether one canonical XINI directive is omitted
     * @param cancellation token checked during the walk
     * @return immutable normalized token list
     */
    @NotNull
    private static @Unmodifiable List<TokenValue> normalizedTokens(@NotNull final XiniParse parse,
                                                                    final boolean sortModifiers,
                                                                    final boolean quoteIncludePaths,
                                                                    final boolean skipMarker,
                                                                    @NotNull final Cancellation cancellation) {
        final ArrayList<TokenValue> result = new ArrayList<>();
        final Deque<Object> stack = new ArrayDeque<>();
        stack.push(parse.tree().root());
        boolean markerSkipped = false;
        while (!stack.isEmpty()) {
            cancellation.checkCancelled();
            final Object task = stack.pop();
            if (task instanceof String) {
                result.add(new TokenValue(XiniKind.COMMA.name(), ",",
                        Span.of(parse.unit().id(), parse.tree().textLength(), parse.tree().textLength())));
                continue;
            }
            if (task instanceof final SyntaxToken token) {
                result.add(normalizeToken(token, quoteIncludePaths, cancellation));
                continue;
            }
            final SyntaxNode node = (SyntaxNode) task;
            final XiniKind kind = XiniKind.of(node.kind());
            if (skipMarker && !markerSkipped && kind == XiniKind.XINI_DIRECTIVE && isCanonicalMarker(node)) {
                markerSkipped = true;
                continue;
            }
            if (kind == XiniKind.MODIFIER_LIST && sortModifiers
                    && isModifierList(node, cancellation)) {
                final ArrayList<SyntaxNode> modifiers = new ArrayList<>(node.children());
                modifiers.sort(Comparator.comparingInt(modifier -> ModifierOrder.rank(modifier.firstToken())));
                for (int index = modifiers.size() - 1; index >= 0; index--) {
                    cancellation.checkCancelled();
                    stack.push(modifiers.get(index));
                }
                continue;
            }
            if (kind == XiniKind.UNIT_LIST && hasLineTerminator(node.text(), cancellation)
                    && pushCanonicalUnitList(node, stack, cancellation)) {
                continue;
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                cancellation.checkCancelled();
                stack.push(node.element(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Pushes a unit list with exactly one synthetic trailing comma when its direct shape is recognizable.
     *
     * @param node candidate unit-list node
     * @param stack pending normalization tasks
     * @param cancellation token checked during direct-element walks
     * @return {@code true} when canonical tasks were pushed
     */
    private static boolean pushCanonicalUnitList(@NotNull final SyntaxNode node, @NotNull final Deque<Object> stack,
                                                 @NotNull final Cancellation cancellation) {
        if (!(node.element(node.elementCount() - 1) instanceof final SyntaxToken close)
                || !XiniKindSets.CLOSE_BRACKETS.contains(close.kind())) {
            return false;
        }
        int lastEntry = -1;
        for (int index = 0; index < node.elementCount(); index++) {
            cancellation.checkCancelled();
            if (node.element(index) instanceof final SyntaxNode child
                    && XiniKind.of(child.kind()) == XiniKind.UNIT_ENTRY) {
                lastEntry = index;
            }
        }
        if (lastEntry < 0) {
            return false;
        }
        final int possibleComma = lastEntry + 1;
        final boolean hasTrailingComma = possibleComma < node.elementCount() - 1
                && node.element(possibleComma) instanceof final SyntaxToken comma
                && XiniKind.of(comma.kind()) == XiniKind.COMMA;
        final ArrayList<Object> ordered = new ArrayList<>();
        for (int index = 0; index < node.elementCount(); index++) {
            cancellation.checkCancelled();
            if (hasTrailingComma && index == possibleComma) {
                continue;
            }
            ordered.add(node.element(index));
            if (index == lastEntry) {
                ordered.add(SYNTHETIC_COMMA);
            }
        }
        for (int index = ordered.size() - 1; index >= 0; index--) {
            cancellation.checkCancelled();
            stack.push(ordered.get(index));
        }
        return true;
    }

    /**
     * Converts one token to the canonical comparison spelling of configured rewrites.
     *
     * @param token source token
     * @param quoteIncludePaths whether canonical include quoting is enabled
     * @param cancellation token checked during text normalization
     * @return normalized kind, text and original source span
     */
    @NotNull
    private static TokenValue normalizeToken(@NotNull final SyntaxToken token,
                                             final boolean quoteIncludePaths,
                                             @NotNull final Cancellation cancellation) {
        XiniKind kind = XiniKind.KINDS.require(token.kind());
        String text = normalizeTerminators(token.text(), cancellation);
        final SyntaxNode parent = token.parent();
        final XiniKind parentKind = parent == null ? null : XiniKind.of(parent.kind());
        if (parentKind == XiniKind.XINI_DIRECTIVE && kind == XiniKind.DIRECTIVE_ARGUMENT) {
            text = MarkerVersion.canonicalArgument(text);
        } else if (parentKind == XiniKind.INCLUDE_DIRECTIVE && kind == XiniKind.STRING
                && quoteIncludePaths && IncludeQuotes.canRequote(text, cancellation)) {
            kind = XiniKind.RAW_STRING;
            text = IncludeQuotes.requote(text, cancellation);
        }
        return new TokenValue(kind.name(), text, token.span());
    }

    /**
     * Collects BOM and end-of-file character trivia ignored by ordinary token comparison.
     *
     * @param parse parse to inspect
     * @param cancellation token checked during the token walk
     * @return immutable retained-trivia signature in document order
     */
    @NotNull
    private static @Unmodifiable List<String> retainedTrivia(
            @NotNull final XiniParse parse, @NotNull final Cancellation cancellation) {
        final ArrayList<String> result = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            cancellation.checkCancelled();
            addRetained(token.leadingTrivia(), result, cancellation);
            addRetained(token.trailingTrivia(), result, cancellation);
        }
        return List.copyOf(result);
    }

    /**
     * Appends retained file-mark trivia from one side of a token.
     *
     * @param trivia positioned trivia pieces
     * @param result mutable signature destination
     * @param cancellation token checked for each trivia piece
     */
    private static void addRetained(@NotNull final List<SyntaxTrivia> trivia,
                                    @NotNull final List<String> result,
                                    @NotNull final Cancellation cancellation) {
        for (final SyntaxTrivia piece : trivia) {
            cancellation.checkCancelled();
            final XiniKind kind = XiniKind.of(piece.kind());
            if (kind == XiniKind.BYTE_ORDER_MARK || kind == XiniKind.EOF_CHARACTER) {
                result.add(kind.name() + ':' + piece.text());
            }
        }
    }

    /**
     * Counts parse diagnostic identifiers in deterministic key order.
     *
     * @param parse parse whose findings are counted
     * @param cancellation token checked during the diagnostic walk
     * @return sorted code-id multiset
     */
    @NotNull
    private static Map<String, Integer> diagnosticMultiset(
            @NotNull final XiniParse parse, @NotNull final Cancellation cancellation) {
        final Map<String, Integer> counts = new TreeMap<>();
        for (final Diagnostic diagnostic : parse.diagnostics()) {
            cancellation.checkCancelled();
            final String id = diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id();
            counts.merge(id, 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    /**
     * Finds the place in the input of the first finding that only one of two parses has.
     *
     * @param input original parse
     * @param output parse of the formatted text
     * @param expected normalized tokens of the original parse
     * @param actual the equal tokens of the formatted text
     * @param cancellation token checked for every finding
     * @return an offset in the input
     */
    private static int changedDiagnostic(@NotNull final XiniParse input, @NotNull final XiniParse output,
                                         @NotNull final List<TokenValue> expected,
                                         @NotNull final List<TokenValue> actual,
                                         @NotNull final Cancellation cancellation) {
        final Set<Map.Entry<String, Integer>> before = findings(input, expected, cancellation);
        final Set<Map.Entry<String, Integer>> after = findings(output, actual, cancellation);
        int first = Integer.MAX_VALUE;
        for (final Map.Entry<String, Integer> finding : before) {
            first = after.contains(finding) ? first : Math.min(first, finding.getValue());
        }
        for (final Map.Entry<String, Integer> finding : after) {
            first = before.contains(finding) ? first : Math.min(first, finding.getValue());
        }
        return first == Integer.MAX_VALUE ? 0 : start(expected, first);
    }

    /**
     * Returns the findings of a parse by code and token.
     *
     * @param parse the parse
     * @param tokens its normalized tokens
     * @param cancellation token checked for every finding
     * @return each code with the index of the token that it stands at
     */
    @NotNull
    private static Set<Map.Entry<String, Integer>> findings(@NotNull final XiniParse parse,
                                                            @NotNull final List<TokenValue> tokens,
                                                            @NotNull final Cancellation cancellation) {
        final Set<Map.Entry<String, Integer>> findings = new HashSet<>();
        final NavigableMap<Integer, Integer> starts = starts(tokens, cancellation);
        for (final Diagnostic diagnostic : parse.diagnostics()) {
            cancellation.checkCancelled();
            final Span span = diagnostic.anchorSpan();
            findings.add(Map.entry(diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id(),
                    span == null ? 0 : tokenAt(starts, span.start())));
        }
        return findings;
    }

    /**
     * Returns the tokens by their place.
     *
     * @param tokens normalized tokens
     * @param cancellation token checked for every token
     * @return the index of each token by its offset, without the added comma of a unit, which has no place
     */
    @NotNull
    private static NavigableMap<Integer, Integer> starts(@NotNull final List<TokenValue> tokens,
                                                         @NotNull final Cancellation cancellation) {
        final NavigableMap<Integer, Integer> starts = new TreeMap<>();
        for (int index = 0; index < tokens.size(); index++) {
            cancellation.checkCancelled();
            if (!tokens.get(index).span().isEmpty()) {
                starts.put(tokens.get(index).span().start(), index);
            }
        }
        return starts;
    }

    /**
     * Finds the token at an offset.
     *
     * @param starts the tokens by their place
     * @param offset offset in their text
     * @return index of the last token that does not start behind the offset, or 0
     */
    private static int tokenAt(@NotNull final NavigableMap<Integer, Integer> starts, final int offset) {
        final Map.Entry<Integer, Integer> token = starts.floorEntry(offset);
        return token == null ? 0 : token.getValue();
    }

    /**
     * Returns where a token starts.
     *
     * @param tokens normalized tokens
     * @param index index of the token
     * @return its offset, or 0 when there is no such token
     */
    private static int start(@NotNull final List<TokenValue> tokens, final int index) {
        return index < tokens.size() ? tokens.get(index).span().start() : 0;
    }

    /**
     * Finds the first unequal position of two normalized token lists.
     *
     * @param expected original normalized tokens
     * @param actual output normalized tokens
     * @param cancellation token checked during comparison
     * @return first mismatch index, or {@code -1} when equal
     */
    private static int firstMismatch(@NotNull final List<TokenValue> expected,
                                     @NotNull final List<TokenValue> actual,
                                     @NotNull final Cancellation cancellation) {
        final int common = Math.min(expected.size(), actual.size());
        for (int index = 0; index < common; index++) {
            cancellation.checkCancelled();
            if (!expected.get(index).sameToken(actual.get(index))) {
                return index;
            }
        }
        return expected.size() == actual.size() ? -1 : common;
    }

    /**
     * Builds one fixed-text bug diagnostic at an input span.
     *
     * @param code formatter failure declaration
     * @param span input source span
     * @return completed diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final XiniFormatCodes code, @NotNull final Span span) {
        return Diagnostic.builder(code, code.message()).label(Label.primary(span)).build();
    }

    /**
     * Reports whether a modifier list has only complete direct modifier nodes.
     *
     * @param node candidate modifier list
     * @param cancellation token checked during the direct-child scan
     * @return {@code true} when stable sorting is structurally safe
     */
    private static boolean isModifierList(@NotNull final SyntaxNode node,
                                          @NotNull final Cancellation cancellation) {
        if (node.children().size() != node.elementCount()) {
            return false;
        }
        for (final SyntaxNode child : node.children()) {
            cancellation.checkCancelled();
            if (XiniKind.of(child.kind()) != XiniKind.MODIFIER || child.firstToken() == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a directive is the canonical marker inserted by the formatter.
     *
     * @param node XINI directive node
     * @return {@code true} for exactly {@code #xini 1} at token level
     */
    private static boolean isCanonicalMarker(@NotNull final SyntaxNode node) {
        final List<SyntaxToken> tokens = node.tokens();
        return tokens.size() == 2
                && XiniKind.of(tokens.get(0).kind()) == XiniKind.KW_XINI
                && XiniKind.of(tokens.get(1).kind()) == XiniKind.DIRECTIVE_ARGUMENT
                && tokens.get(1).text().equals("1");
    }

    /**
     * Reports whether source text contains a physical terminator.
     *
     * @param text source text to scan
     * @param cancellation token checked during the scan
     * @return {@code true} for CR or LF
     */
    private static boolean hasLineTerminator(@NotNull final String text,
                                             @NotNull final Cancellation cancellation) {
        for (int index = 0; index < text.length(); index++) {
            cancellation.checkCancelled();
            final char character = text.charAt(index);
            if (character == '\r' || character == '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * Normalizes CRLF and lone CR to LF inside token text.
     *
     * @param text exact token text
     * @param cancellation token checked during the scan
     * @return normalized text
     */
    @NotNull
    private static String normalizeTerminators(@NotNull final String text,
                                               @NotNull final Cancellation cancellation) {
        boolean hasCarriageReturn = false;
        for (int index = 0; index < text.length(); index++) {
            cancellation.checkCancelled();
            if (text.charAt(index) == '\r') {
                hasCarriageReturn = true;
                break;
            }
        }
        if (!hasCarriageReturn) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            cancellation.checkCancelled();
            final char character = text.charAt(index);
            if (character == '\r') {
                result.append('\n');
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
            } else {
                result.append(character);
            }
        }
        return result.toString();
    }

    /**
     * Stores one source-associated token comparison value.
     *
     * @param kind normalized kind name
     * @param text normalized token text
     * @param span original token span used when reporting a mismatch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TokenValue(@NotNull String kind, @NotNull String text, @NotNull Span span) {

        /**
         * Validates every record component.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private TokenValue {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Compares normalized kind and text while ignoring diagnostic source position.
         *
         * @param other comparison value
         * @return {@code true} when normalized token identities match
         */
        private boolean sameToken(@NotNull final TokenValue other) {
            return this.kind.equals(other.kind) && this.text.equals(other.text);
        }
    }
}
