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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.nodes.lex.literal.EscapeProblem;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.xini.model.path.internal.QuotedText;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decodes the four delimited XINI string forms from their exact token spelling.
 *
 * <p>Ordinary strings and text blocks use the shared XINI escape table. Raw forms preserve backslashes. Both block
 * forms normalize line terminators, remove incidental indentation and trailing blanks, and require a line terminator
 * behind the opener. Text blocks additionally join a line whose stripped final unit is one unescaped backslash.
 * Problems retain offsets in the supplied token, even when layout removes characters before an escape.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=decodeString :
 * final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"a\\tb\"");
 * return Objects.requireNonNull(decoded.value(), "decoded.value");
 * }
 * <!-- @formatter:on -->
 *
 * <p>Text-block layout and escape processing happen in that order.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=decodeTextBlock :
 * final String source = "\"\"\"\n    Welcome to\n      XINI \\\n    today\n    \"\"\"";
 * final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK, source);
 * return Objects.requireNonNull(decoded.value(), "decoded.value");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance and thread safety</h2>
 * Each operation is iterative and linear in the held token text. At most {@value #MAX_PROBLEMS} escape findings are
 * retained, and decoding has no cancellation overload because the caller's source-size limit already bounds one token.
 * The type has no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedString
 */
@ApiStatus.Experimental
public final class StringLiterals {

    /**
     * Maximum number of escape findings retained for one token.
     */
    public static final int MAX_PROBLEMS = 8;

    /**
     * Prevents construction of the stateless decoder.
     */
    private StringLiterals() {
    }

    /**
     * Decodes a complete token spelling according to its syntactic form.
     *
     * <p>Unpaired surrogates take precedence over delimiter and escape checks. Untermination and malformed block
     * openers are syntax outcomes without model findings because the lexer already reports them. A malformed escape is
     * copied while scanning continues, but no partial decoded value is exposed.
     *
     * @param form one of the four string forms
     * @param rawText exact token text including delimiters
     * @return immutable decoding result with token-relative finding ranges
     * @throws NullPointerException if {@code form} or {@code rawText} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DecodedString decode(@NotNull final StringValueView.Form form, @NotNull final String rawText) {
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(rawText, "rawText");
        final int malformed = malformedIndex(rawText);
        if (malformed >= 0) {
            final ValueFinding finding = finding(ValueFinding.Kind.MALFORMED_UTF16, malformed, malformed + 1);
            return new DecodedString(DecodedString.Outcome.MALFORMED_TEXT, null, List.of(finding), false);
        }
        if (!isClosed(form, rawText)) {
            return new DecodedString(DecodedString.Outcome.UNTERMINATED, null, List.of(), false);
        }
        if (form == StringValueView.Form.TEXT_BLOCK || form == StringValueView.Form.RAW_TEXT_BLOCK) {
            final int contentStart = contentStart(rawText);
            if (contentStart < 0) {
                return new DecodedString(DecodedString.Outcome.MALFORMED_OPENER, null, List.of(), false);
            }
            return decodeBlock(form, rawText, contentStart, rawText.length() - 3);
        }
        if (form == StringValueView.Form.RAW_STRING) {
            return new DecodedString(DecodedString.Outcome.DECODED,
                    rawText.substring(1, rawText.length() - 1), List.of(), false);
        }
        final ProblemCollector problems = new ProblemCollector();
        final String value = decodeSegment(rawText, 1, rawText.length() - 1, false, problems);
        if (problems.hasProblems()) {
            return problems.invalidResult();
        }
        final ValueFinding suspicious = suspiciousEscape(rawText, 1, rawText.length() - 1);
        return new DecodedString(DecodedString.Outcome.DECODED, value,
                suspicious == null ? List.of() : List.of(suspicious), false);
    }

    /**
     * Determines whether a token spelling ends at a delimiter recognized by the lexer stepping rule.
     *
     * <p>A backslash in an escaped form skips one following Unicode code point. Raw forms do not treat a backslash
     * specially. No form accepts a line terminator in a one-line token.
     *
     * @param form one of the four string forms
     * @param rawText exact token text including delimiters
     * @return whether the complete supplied text is one closed token
     * @throws NullPointerException if {@code form} or {@code rawText} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isClosed(@NotNull final StringValueView.Form form, @NotNull final String rawText) {
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(rawText, "rawText");
        return switch (form) {
            case STRING -> isEscapedClosed(rawText, "\"", "\"", false);
            case RAW_STRING -> isRawStringClosed(rawText);
            case TEXT_BLOCK -> isEscapedClosed(rawText, "\"\"\"", "\"\"\"", true);
            case RAW_TEXT_BLOCK -> rawText.startsWith("'''") && rawText.length() >= 6
                    && rawText.indexOf("'''", 3) == rawText.length() - 3;
        };
    }

    /**
     * Applies block layout and optional per-line escape decoding.
     *
     * @param form escaped or raw block form
     * @param text complete token text
     * @param start first content unit after the opener terminator
     * @param end start of the closing delimiter
     * @return completed decoding result
     */
    @NotNull
    private static DecodedString decodeBlock(@NotNull final StringValueView.Form form,
                                             @NotNull final String text, final int start, final int end) {
        final List<Line> lines = lines(text, start, end);
        int minimum = Integer.MAX_VALUE;
        for (int index = 0; index < lines.size(); index++) {
            final Line line = lines.get(index);
            final int leading = leadingBlanks(text, line.start(), line.end());
            final boolean blank = leading == line.end() - line.start();
            if (!blank || index == lines.size() - 1) {
                minimum = Math.min(minimum, leading);
            }
        }
        if (minimum == Integer.MAX_VALUE) {
            minimum = 0;
        }

        final StringBuilder value = new StringBuilder(Math.max(0, end - start));
        final ProblemCollector problems = new ProblemCollector();
        for (int index = 0; index < lines.size(); index++) {
            final Line line = lines.get(index);
            int strippedEnd = line.end();
            while (strippedEnd > line.start() && isBlank(text.charAt(strippedEnd - 1))) {
                strippedEnd--;
            }
            int strippedStart = line.start();
            int removed = 0;
            while (strippedStart < strippedEnd && removed < minimum && isBlank(text.charAt(strippedStart))) {
                strippedStart++;
                removed++;
            }
            final boolean last = index == lines.size() - 1;
            if (form == StringValueView.Form.RAW_TEXT_BLOCK) {
                value.append(text, strippedStart, strippedEnd);
                if (!last) {
                    value.append('\n');
                }
                continue;
            }
            final int decodeEnd = !last || strippedEnd == line.end() || strippedEnd == strippedStart
                    || text.charAt(strippedEnd - 1) != '\\' ? strippedEnd : strippedEnd + 1;
            final String decoded = decodeSegment(text, strippedStart, decodeEnd, !last, problems);
            value.append(decoded);
            if (!last && !problems.consumeJoinedLine()) {
                value.append('\n');
            }
        }
        if (problems.hasProblems()) {
            return problems.invalidResult();
        }
        return new DecodedString(DecodedString.Outcome.DECODED, value.toString(), List.of(), false);
    }

    /**
     * Decodes one source-preserving segment and merges null-follower and framework escape problems by source offset.
     *
     * @param text complete token text
     * @param start inclusive segment start
     * @param end exclusive segment end
     * @param joinable whether a dangling final backslash joins the following block line
     * @param collector token-wide bounded problem collector
     * @return decoded segment, without a joining final backslash
     */
    @NotNull
    private static String decodeSegment(@NotNull final String text, final int start, final int end,
                                        final boolean joinable, @NotNull final ProblemCollector collector) {
        if (text.indexOf('\\', start, end) < 0) {
            collector.setJoinedLine(false);
            return text.substring(start, end);
        }
        int nul = QuotedText.indexOfNulBeforeDigit(text, start, end);
        while (nul >= 0) {
            collector.add(ValueFinding.Kind.NUL_BEFORE_DIGIT, nul, nul + 3);
            final int next = nul + 2;
            nul = next < end ? QuotedText.indexOfNulBeforeDigit(text, next, end) : -1;
        }
        final boolean[] joined = {false};
        final String decoded = Escapes.decode(text, start, end, QuotedText.ESCAPES,
                (problemStart, problemEnd, problem) -> {
                    final boolean joining = joinable && problem == EscapeProblem.DANGLING_ESCAPE
                            && problemEnd == end;
                    if (joining) {
                        joined[0] = true;
                    } else {
                        collector.add(mapProblem(text, problemStart, problem), problemStart, problemEnd);
                    }
                });
        collector.setJoinedLine(joined[0]);
        return joined[0] ? decoded.substring(0, decoded.length() - 1) : decoded;
    }

    /**
     * Maps one framework escape problem to the value model and reserves backslash-curly for interpolation.
     *
     * @param text complete token text
     * @param start problem start
     * @param problem framework category
     * @return model finding kind
     */
    @NotNull
    private static ValueFinding.Kind mapProblem(@NotNull final String text, final int start,
                                                @NotNull final EscapeProblem problem) {
        return switch (problem) {
            case UNKNOWN_ESCAPE -> start + 1 < text.length() && text.charAt(start + 1) == '{'
                    ? ValueFinding.Kind.INTERPOLATION_ESCAPE : ValueFinding.Kind.UNKNOWN_ESCAPE;
            case INCOMPLETE_ESCAPE, INVALID_HEX, DANGLING_ESCAPE -> ValueFinding.Kind.MALFORMED_ESCAPE;
            case CODE_POINT_OUT_OF_RANGE -> ValueFinding.Kind.CODE_POINT_OUT_OF_RANGE;
            case LONE_SURROGATE -> ValueFinding.Kind.SURROGATE_ESCAPE;
        };
    }

    /**
     * Finds the first suspicious active escape in an ordinary drive-prefixed string body.
     *
     * @param text complete token text
     * @param start body start
     * @param end body end
     * @return one finding, or {@code null} when the spelling is not suspicious
     */
    @Nullable
    private static ValueFinding suspiciousEscape(@NotNull final String text, final int start, final int end) {
        if (end - start < 3 || !isAsciiLetter(text.charAt(start)) || text.charAt(start + 1) != ':'
                || text.charAt(start + 2) != '\\') {
            return null;
        }
        int index = start + 2;
        while (index + 1 < end) {
            if (text.charAt(index) != '\\') {
                index++;
                continue;
            }
            final char next = text.charAt(index + 1);
            if (next == '\\' || next == '\"' || next == '\'') {
                index += 2;
                continue;
            }
            return new ValueFinding(ValueFinding.Kind.SUSPICIOUS_ESCAPE, index, index + 2,
                    ValueFinding.NO_RANGE, ValueFinding.NO_RANGE, text.substring(index, index + 2), null, null);
        }
        return null;
    }

    /**
     * Tests an escaped delimiter form with the lexer's code-point stepping rule.
     *
     * @param text candidate token text
     * @param opener required opener
     * @param closer required closer
     * @param multiline whether line terminators are content
     * @return whether the first encountered closer ends the complete text
     */
    private static boolean isEscapedClosed(@NotNull final String text, @NotNull final String opener,
                                           @NotNull final String closer, final boolean multiline) {
        if (!text.startsWith(opener)) {
            return false;
        }
        int index = opener.length();
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (!multiline && (current == '\n' || current == '\r')) {
                return false;
            }
            if (current == '\\') {
                if (index + 1 >= text.length()) {
                    return false;
                }
                final char next = text.charAt(index + 1);
                if (!multiline && (next == '\n' || next == '\r')) {
                    return false;
                }
                index += Character.isHighSurrogate(next) && index + 2 < text.length()
                        && Character.isLowSurrogate(text.charAt(index + 2)) ? 3 : 2;
                continue;
            }
            if (text.startsWith(closer, index)) {
                return index + closer.length() == text.length();
            }
            index++;
        }
        return false;
    }

    /**
     * Tests the one-line raw form without interpreting backslashes.
     *
     * @param text candidate token text
     * @return whether the first closing quote ends the complete text
     */
    private static boolean isRawStringClosed(@NotNull final String text) {
        if (text.length() < 2 || text.charAt(0) != '\'') {
            return false;
        }
        for (int index = 1; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (current == '\n' || current == '\r') {
                return false;
            }
            if (current == '\'') {
                return index == text.length() - 1;
            }
        }
        return false;
    }

    /**
     * Finds block content behind optional opener blanks and one line terminator.
     *
     * @param text closed block token
     * @return first content offset, or {@code -1} for a malformed opener
     */
    private static int contentStart(@NotNull final String text) {
        int index = 3;
        while (index < text.length() - 3 && isBlank(text.charAt(index))) {
            index++;
        }
        if (index >= text.length() - 3) {
            return -1;
        }
        if (text.charAt(index) == '\n') {
            return index + 1;
        }
        if (text.charAt(index) == '\r') {
            return index + 1 < text.length() - 3 && text.charAt(index + 1) == '\n' ? index + 2 : index + 1;
        }
        return -1;
    }

    /**
     * Splits a block body into source ranges without treating non-ASCII separators as terminators.
     *
     * @param text complete token text
     * @param start body start
     * @param end body end
     * @return non-empty ordered line range list, including the final line
     */
    @NotNull
    private static List<Line> lines(@NotNull final String text, final int start, final int end) {
        final List<Line> result = new ArrayList<>();
        int lineStart = start;
        int index = start;
        while (index < end) {
            final char current = text.charAt(index);
            if (current != '\n' && current != '\r') {
                index++;
                continue;
            }
            result.add(new Line(lineStart, index));
            if (current == '\r' && index + 1 < end && text.charAt(index + 1) == '\n') {
                index++;
            }
            index++;
            lineStart = index;
        }
        result.add(new Line(lineStart, end));
        return result;
    }

    /**
     * Counts leading XINI blanks in one line.
     *
     * @param text complete token text
     * @param start line start
     * @param end line end
     * @return number of leading space or tab units
     */
    private static int leadingBlanks(@NotNull final String text, final int start, final int end) {
        int index = start;
        while (index < end && isBlank(text.charAt(index))) {
            index++;
        }
        return index - start;
    }

    /**
     * Reports whether one unit is a XINI layout blank.
     *
     * @param character UTF-16 unit
     * @return whether it is space or horizontal tab
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether one unit is an ASCII letter suitable for a drive prefix.
     *
     * @param character UTF-16 unit
     * @return whether it lies in either ASCII letter range
     */
    private static boolean isAsciiLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    /**
     * Finds the first unpaired surrogate in a token.
     *
     * @param text candidate token text
     * @return its UTF-16 index, or {@code -1}
     */
    private static int malformedIndex(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return index;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Creates a payload-free finding at one token-relative range.
     *
     * @param kind finding category
     * @param start inclusive start
     * @param end exclusive end
     * @return new finding
     */
    @NotNull
    private static ValueFinding finding(@NotNull final ValueFinding.Kind kind, final int start, final int end) {
        return new ValueFinding(kind, start, end, ValueFinding.NO_RANGE, ValueFinding.NO_RANGE, null, null, null);
    }

    /**
     * Holds one source line before incidental layout is removed.
     *
     * @param start inclusive line start
     * @param end exclusive line end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Line(int start, int end) {
    }

    /**
     * Retains the first token-wide findings while counting later problems without allocating findings for them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ProblemCollector {
        /**
         * Findings retained in source order.
         */
        @NotNull
        private final List<ValueFinding> findings = new ArrayList<>(MAX_PROBLEMS);
        /**
         * Whether the cap dropped at least one problem.
         */
        private boolean truncated;
        /**
         * Whether the most recently decoded block line joins its successor.
         */
        private boolean joinedLine;

        /**
         * Creates an empty token-wide collector.
         */
        private ProblemCollector() {
        }

        /**
         * Records one problem if capacity remains.
         *
         * <p>An ordinary escape error takes precedence over a retained interpolation escape. The latter is diagnosed
         * by the script layer, while the former must remain visible so model inference rejects the value.
         *
         * @param kind problem category
         * @param start inclusive token-relative start
         * @param end exclusive token-relative end
         */
        private void add(@NotNull final ValueFinding.Kind kind, final int start, final int end) {
            final ValueFinding problem = finding(kind, start, end);
            if (this.findings.size() < MAX_PROBLEMS) {
                this.findings.add(problem);
                return;
            }
            this.truncated = true;
            if (kind != ValueFinding.Kind.INTERPOLATION_ESCAPE) {
                for (int index = this.findings.size() - 1; index >= 0; index--) {
                    if (this.findings.get(index).kind() == ValueFinding.Kind.INTERPOLATION_ESCAPE) {
                        this.findings.set(index, problem);
                        return;
                    }
                }
            }
        }

        /**
         * Reports whether at least one real problem was retained.
         *
         * @return whether invalid escape findings exist
         */
        private boolean hasProblems() {
            return !this.findings.isEmpty();
        }

        /**
         * Updates the transient line-join result.
         *
         * @param joinedLine whether the current line joins its successor
         */
        private void setJoinedLine(final boolean joinedLine) {
            this.joinedLine = joinedLine;
        }

        /**
         * Reads and clears the transient line-join result.
         *
         * @return whether the current line joins its successor
         */
        private boolean consumeJoinedLine() {
            final boolean result = this.joinedLine;
            this.joinedLine = false;
            return result;
        }

        /**
         * Builds the invalid-escape result after the complete token has been scanned.
         *
         * @return rejected decoding result
         */
        @NotNull
        private DecodedString invalidResult() {
            final List<ValueFinding> ordered = new ArrayList<>(this.findings);
            ordered.sort((first, second) -> Integer.compare(first.start(), second.start()));
            return new DecodedString(DecodedString.Outcome.INVALID_ESCAPE, null, ordered, this.truncated);
        }
    }
}
