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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.ExpectedTexts;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import de.splatgames.aether.xini.syntax.internal.LanguageVersion;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tracks one physical configuration line and coordinates parser diagnostics.
 *
 * <p>The parser counts repeated reports at its current significant position. A report discovered after a line has ended
 * can share that position with the next line, so this context permits one late report per line and one report before
 * each consumed token. Raw token scans avoid parser fuel and poll cancellation when their work can span many tokens.
 *
 * <p>An instance is confined to the parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineContext {

    /**
     * Number of raw tokens between cancellation polls in a proportional scan.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Maximum UTF-16 length retained before an excerpt suffix.
     */
    private static final int EXCERPT_LIMIT = 60;

    /**
     * Parser whose cursor defines the active line.
     */
    @NotNull
    private final Parser parser;

    /**
     * Whether the source belongs to the standard library.
     *
     * @since 0.2.0
     */
    private final boolean library;

    /**
     * Minor language version whose additions the source may use.
     *
     * @since 0.2.0
     */
    private final int minor;

    /**
     * Whether the file's own marker declares a version that this frontend does not know.
     *
     * @since 0.2.0
     */
    private boolean newerVersion;

    /**
     * Major language version the file's own marker declares; {@code 1} until a valid marker is seen.
     *
     * @since 0.2.0
     */
    private int declaredMajor = 1;

    /**
     * Minor language version the file's own marker declares; {@code 0} until a valid marker is seen.
     *
     * @since 0.2.0
     */
    private int declaredMinor;

    /**
     * Significant position at which the current line began.
     */
    private int lineStart;

    /**
     * Whether the current line already submitted a diagnostic after its final token.
     */
    private boolean late;

    /**
     * Whether an unknown modifier was already reported on the current line.
     */
    private boolean unknownReported;

    /**
     * Whether parsing currently occurs inside one top-level composite value.
     */
    private boolean composite;

    /**
     * Whether further diagnostics in the current composite are suppressed.
     */
    private boolean quiet;

    /**
     * Raw index of the framework's token-limit error token, {@code -1} when absent and {@code -2} before discovery.
     */
    private int tokenLimitIndex = -2;

    /**
     * Last significant parser position reported before token consumption.
     */
    private int reportedAt;

    /**
     * Creates line state for one event parser.
     *
     * @param parser parser to observe and report through
     * @throws NullPointerException if {@code parser} is {@code null}
     */
    LineContext(@NotNull final Parser parser) {
        this(parser, false, 0);
    }

    /**
     * Creates line state for one event parser and tells whether it reads a library source.
     *
     * @param parser parser to observe and report through
     * @param library whether the source belongs to the standard library
     * @param minor minor language version whose additions the source may use
     * @throws NullPointerException if {@code parser} is {@code null}
     * @since 0.2.0
     */
    LineContext(@NotNull final Parser parser, final boolean library, final int minor) {
        this.parser = Objects.requireNonNull(parser, "parser");
        this.library = library;
        this.minor = minor;
        this.lineStart = parser.position();
        this.reportedAt = -1;
    }

    /**
     * Tells whether the source may use the additions of language version 1.1.
     *
     * @return whether the minor version is at least {@code 1}
     * @since 0.2.0
     */
    boolean versionOneOne() {
        return this.minor >= 1;
    }

    /**
     * Records the version that the file's own marker declares.
     *
     * <p>A malformed version keeps 1.0; its own diagnostic comes from level detection.
     *
     * @param version the written version, such as {@code 1.2}
     * @since 0.2.0
     */
    void declaredVersion(@NotNull final String version) {
        final int dot = version.indexOf('.');
        final int major = number(dot < 0 ? version : version.substring(0, dot));
        final int minor = dot < 0 ? 0 : number(version.substring(dot + 1));
        this.newerVersion = major > LanguageVersion.MAJOR
                || major == LanguageVersion.MAJOR && minor > LanguageVersion.MINOR;
        final String line = dot < 0 ? version + ".0" : version;
        if (FeatureNames.isReleaseLine(line)) {
            this.declaredMajor = FeatureNames.major(line);
            this.declaredMinor = FeatureNames.minor(line);
        }
    }

    /**
     * Returns the major language version the file's own marker declares, which the {@code #feature} checks compare.
     *
     * @return the declared major version, {@code 1} without a valid marker
     * @since 0.2.0
     */
    int declaredMajor() {
        return this.declaredMajor;
    }

    /**
     * Returns the minor language version the file's own marker declares, unbounded by what this frontend knows.
     *
     * @return the declared minor version, {@code 0} without a valid marker
     * @since 0.2.0
     */
    int declaredMinor() {
        return this.declaredMinor;
    }

    /**
     * Tells whether the file declares a version that this frontend does not know, which is reported on its own.
     *
     * @return whether the declared version is newer than the newest supported one
     * @since 0.2.0
     */
    boolean declaresNewerVersion() {
        return this.newerVersion;
    }

    /**
     * Reads a short run of ASCII digits.
     *
     * @param digits the written number
     * @return its value, or {@code -1} when it is no number of at most nine digits
     * @since 0.2.0
     */
    private static int number(@NotNull final String digits) {
        if (digits.isEmpty() || digits.length() > 9 || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return -1;
        }
        return Integer.parseInt(digits);
    }

    /**
     * Starts tracking the physical line at the current significant token.
     */
    void beginLine() {
        this.lineStart = this.parser.position();
        this.late = false;
        this.unknownReported = false;
    }

    /**
     * Reports whether the cursor remains on the tracked physical line.
     *
     * @return {@code true} for a non-EOF token on the current line
     */
    boolean onLine() {
        return !this.parser.atEof()
                && (this.parser.position() == this.lineStart
                || (this.flags() & TokenFlags.AT_LINE_START) == 0);
    }

    /**
     * Reports whether the open form ends before the current token.
     *
     * <p>That is the end of the file, or the first line behind a form without its closing bracket. The answer holds
     * inside a form only: the line behind such a form is an ordinary line for the rules that read lines.
     *
     * @return whether no token of the open form is left
     * @since 0.2.0
     */
    boolean formEnded() {
        if (this.parser.atEof()) {
            return true;
        }
        final TokenInput tokens = this.parser.tokens();
        for (int index = this.index() - 1; index >= 0 && tokens.kind(index).isTrivia(); index--) {
            if (this.isCut(index)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a form of the file ends without its closing bracket at a token.
     *
     * @param index raw token index inside the stream
     * @return whether the token is the line terminator at which the form ends
     * @since 0.2.0
     */
    boolean isCut(final int index) {
        return (this.parser.tokens().flags(index) & XiniLexer.REGION_CUT) != 0
                && this.kindAt(index) == XiniKind.NEWLINE;
    }

    /**
     * Returns the current raw token index.
     *
     * @return index in the complete token input
     */
    int index() {
        return this.parser.currentIndex();
    }

    /**
     * Returns the declaration kind at a raw token index.
     *
     * @param index raw token index; an index at or behind the input size denotes EOF
     * @return XINI kind at the index
     */
    @NotNull
    XiniKind kindAt(final int index) {
        final TokenInput tokens = this.parser.tokens();
        if (index >= tokens.size()) {
            return XiniKind.EOF;
        }
        final XiniKind kind = XiniKind.of(tokens.kind(index));
        return kind == null ? XiniKind.ERROR_TOKEN : kind;
    }

    /**
     * Returns flags of the current raw token without burning parser fuel.
     *
     * @return token flag combination
     */
    int flags() {
        return this.parser.tokens().flags(this.index());
    }

    /**
     * Reports whether the current token already carries lexical failure information.
     *
     * @return {@code true} for malformed, unterminated or error tokens
     */
    boolean flagged() {
        final int flags = this.flags();
        return (flags & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0
                || this.kindAt(this.index()) == XiniKind.ERROR_TOKEN;
    }

    /**
     * Returns the source span of one raw token.
     *
     * @param index raw token index
     * @return half-open token span
     */
    @NotNull
    Span span(final int index) {
        final TokenInput tokens = this.parser.tokens();
        return Span.of(tokens.unitId(index), tokens.start(index), tokens.end(index));
    }

    /**
     * Returns a span from the start of one raw token through the end of another.
     *
     * @param from first raw token index
     * @param to last raw token index
     * @return half-open combined span
     */
    @NotNull
    Span span(final int from, final int to) {
        final TokenInput tokens = this.parser.tokens();
        return Span.of(tokens.unitId(from), tokens.start(from), tokens.end(to));
    }

    /**
     * Finds the next significant token when it remains on the same physical line.
     *
     * @param index raw token index from which to search
     * @return next significant raw index, or {@code -1} at the line or input end
     */
    int nextOnLine(final int index) {
        final TokenInput tokens = this.parser.tokens();
        for (int candidate = index + 1; candidate < tokens.size(); candidate++) {
            final XiniKind kind = this.kindAt(candidate);
            if (kind == XiniKind.NEWLINE) {
                return -1;
            }
            if (!tokens.kind(candidate).isTrivia()) {
                return (tokens.flags(candidate) & TokenFlags.AT_LINE_START) == 0 ? candidate : -1;
            }
        }
        return -1;
    }

    /**
     * Returns the next significant kind on the current line.
     *
     * @return the next kind, or {@code null} at the line end
     */
    @Nullable
    XiniKind nextKindOnLine() {
        final int next = this.nextOnLine(this.index());
        return next < 0 ? null : this.kindAt(next);
    }

    /**
     * Returns one raw token's exact spelling.
     *
     * @param index raw token index
     * @return token text
     */
    @NotNull
    String text(final int index) {
        return this.parser.tokens().text(index);
    }

    /**
     * Builds a bounded source excerpt over a raw token interval.
     *
     * @param from first raw token index
     * @param to last raw token index
     * @return at most 60 source units, followed by {@code ...} when truncated
     */
    @NotNull
    String excerpt(final int from, final int to) {
        final StringBuilder result = new StringBuilder(EXCERPT_LIMIT + 3);
        boolean truncated = false;
        for (int index = from; index <= to; index++) {
            final String token = this.text(index);
            final int room = EXCERPT_LIMIT + 1 - result.length();
            if (token.length() > room) {
                result.append(token, 0, Math.max(0, room));
                truncated = true;
                break;
            }
            result.append(token);
            if (result.length() > EXCERPT_LIMIT) {
                truncated = true;
                break;
            }
        }
        if (!truncated) {
            return result.toString();
        }
        int end = Math.min(EXCERPT_LIMIT, result.length());
        if (end > 0 && end < result.length()
                && Character.isHighSurrogate(result.charAt(end - 1))
                && Character.isLowSurrogate(result.charAt(end))) {
            end--;
        }
        return result.substring(0, end) + "...";
    }

    /**
     * Reports whether the current physical line is a section-header line.
     *
     * @return {@code true} when an opening bracket follows only possible modifier syntax
     */
    boolean sectionLine() {
        final TokenInput tokens = this.parser.tokens();
        final int start = this.index();
        boolean first = true;
        for (int index = start; index < tokens.size(); index++) {
            if ((index - start) % POLL_INTERVAL == 0) {
                this.parser.options().cancellation().checkCancelled();
            }
            final XiniKind kind = this.kindAt(index);
            if (!tokens.kind(index).isTrivia()) {
                if (!first && (tokens.flags(index) & TokenFlags.AT_LINE_START) != 0) {
                    return false;
                }
                first = false;
            }
            switch (kind) {
                case L_BRACKET -> {
                    return true;
                }
                case KEY_TEXT, STRING, RAW_STRING, DOT, L_PAREN, R_PAREN, COMMA, STRAY_TEXT,
                        WHITESPACE, HASH_COMMENT, SEMI_COMMENT -> {
                    // These forms may occur before a section opener.
                }
                default -> {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Reports one code and message at a primary source span.
     *
     * @param code diagnostic code
     * @param message bound diagnostic message
     * @param span primary source span
     */
    void report(@NotNull final DiagnosticCode code, @NotNull final Message message, @NotNull final Span span) {
        this.report(Diagnostic.builder(code, message).label(Label.primary(span)).build());
    }

    /**
     * Submits a diagnostic when the line and composite suppression rules permit it.
     *
     * @param diagnostic complete diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    void report(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (this.quiet) {
            return;
        }
        if (this.composite) {
            this.parser.report(diagnostic);
            this.quiet = true;
            return;
        }
        if (!this.onLine()) {
            if (this.late) {
                return;
            }
            this.late = true;
            this.parser.report(diagnostic);
            return;
        }
        if (this.reportedAt == this.parser.position()) {
            return;
        }
        this.reportedAt = this.parser.position();
        this.parser.report(diagnostic);
    }

    /**
     * Reports an unexpected current token without exposing source text.
     *
     * @param expected description of the expected construct
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    void reportExpected(@NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        if (this.onLine()) {
            if (this.flagged()) {
                return;
            }
            final String found = this.kindAt(this.index()).kind().display();
            this.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                    ExpectedTexts.expected(XiniSyntaxCodes.EXPECTED_TOKEN, expected, found),
                    this.span(this.index()));
        } else {
            this.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                    ExpectedTexts.expected(XiniSyntaxCodes.EXPECTED_TOKEN, expected, "the end of the line"),
                    this.parser.insertionSpan());
        }
    }

    /**
     * Reports stray name syntax, reserved append syntax or an expected-token mismatch.
     *
     * @param expected description used when the token is not stray text
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    void reportStray(@NotNull final String expected) {
        this.reportStray(expected, null);
    }

    /**
     * Returns the payload of the only error of a line that has nothing but stray text.
     *
     * <p>That the line has no key is noticed at its end, so the end decides whether the error stands in a conditional
     * branch that is left out.
     *
     * @return payload, or {@code null} when something else follows on the line
     * @since 0.2.0
     */
    @Nullable
    String strayLine() {
        final int first = this.index();
        int last = first;
        for (int next = this.nextOnLine(first); next >= 0; next = this.nextOnLine(next)) {
            if (this.kindAt(next) != XiniKind.STRAY_TEXT) {
                return null;
            }
            last = next;
        }
        return MissingPieces.noticedBehind(this.span(last).end() - this.span(first).start());
    }

    /**
     * Reports stray name syntax with a payload.
     *
     * @param expected description used when the token is not stray text
     * @param payload payload of the diagnostic, or {@code null}
     * @throws NullPointerException if {@code expected} is {@code null}
     * @since 0.2.0
     */
    void reportStray(@NotNull final String expected, @Nullable final String payload) {
        Objects.requireNonNull(expected, "expected");
        if (this.kindAt(this.index()) != XiniKind.STRAY_TEXT) {
            this.reportExpected(expected);
            return;
        }
        if (this.flagged()) {
            return;
        }
        final String token = this.text(this.index());
        final int codePoint = token.codePointAt(0);
        if ((codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)) {
            this.report(Diagnostic.builder(XiniPathSyntaxCodes.BIDI_CONTROL_IN_NAME,
                    XiniPathSyntaxCodes.BIDI_CONTROL_IN_NAME.message())
                    .payload(payload).label(Label.primary(this.span(this.index()))).build());
            return;
        }
        final TokenInput tokens = this.parser.tokens();
        if (token.equals("+")
                && (tokens.flags(this.index()) & TokenFlags.JOINT_WITH_NEXT) != 0
                && this.index() + 1 < tokens.size()
                && this.kindAt(this.index() + 1) == XiniKind.EQUALS) {
            this.report(XiniSyntaxCodes.RESERVED_APPEND, XiniSyntaxCodes.RESERVED_APPEND.message(),
                    this.span(this.index(), this.index() + 1));
            return;
        }
        final String display = codePoint >= 0x21 && codePoint <= 0x7E
                ? new String(Character.toChars(codePoint))
                : String.format(Locale.ROOT, "U+%04X", codePoint);
        this.report(Diagnostic.builder(XiniSyntaxCodes.INVALID_NAME_CHARACTER,
                XiniSyntaxCodes.INVALID_NAME_CHARACTER.message(Arg.code("char", display)))
                .payload(payload).label(Label.primary(this.span(this.index()))).build());
    }

    /**
     * Tells whether the current stray text starts a line that a newer language version reads as documentation.
     *
     * <p>With documentation comments on, such a line is trivia and never arrives here. Library sources have their own
     * rules for documentation, so a version would not help there.
     *
     * @return whether the hint about the version helps
     * @since 0.2.0
     */
    boolean startsDocLine() {
        final String token = this.text(this.index());
        return !this.library
                && (this.parser.tokens().flags(this.index()) & TokenFlags.AT_LINE_START) != 0
                && (token.startsWith("//!") || token.startsWith("///") && !token.startsWith("////"));
    }

    /**
     * Enters one top-level list or map and chooses its initial reporting state.
     *
     * @param quiet whether the opener has already received a diagnostic
     */
    void enterComposite(final boolean quiet) {
        this.composite = true;
        this.quiet = quiet;
    }

    /**
     * Leaves the current top-level composite and restores ordinary reporting.
     */
    void leaveComposite() {
        this.composite = false;
        this.quiet = false;
    }

    /**
     * Finds the closer selected by the lexer's combined square-and-curly bracket count.
     *
     * <p>Script regions are skipped because their braces belong to the script frame. The equivalent collection scan in
     * {@code ValueRules.composite()} additionally tracks the comment hint needed by collection diagnostics.
     *
     * @param open raw index of an opening square or curly bracket
     * @return raw index at which the combined depth returns to zero, or {@code -1} when the form has no closer
     */
    int compositeCloser(final int open) {
        final TokenInput tokens = this.parser.tokens();
        int depth = 0;
        for (int index = open; index < tokens.size(); index++) {
            if ((index - open) % POLL_INTERVAL == 0) {
                this.parser.options().cancellation().checkCancelled();
            }
            final XiniKind kind = this.kindAt(index);
            if (kind == XiniKind.SCRIPT_OPEN) {
                while (index + 1 < tokens.size() && this.kindAt(index) != XiniKind.SCRIPT_CLOSE && !this.isCut(index)) {
                    index++;
                    if ((index - open) % POLL_INTERVAL == 0) {
                        this.parser.options().cancellation().checkCancelled();
                    }
                }
            }
            if (this.isCut(index)) {
                return -1;
            }
            if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
                depth++;
            } else if (kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE) {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * Checks cancellation at the fixed interval of a scan.
     *
     * @param distance number of tokens the scan has read
     * @since 0.2.0
     */
    private void poll(final int distance) {
        if (distance % POLL_INTERVAL == 0) {
            this.parser.options().cancellation().checkCancelled();
        }
    }

    /**
     * Offers to close a list, a map or a computed value whose closing bracket is missing.
     *
     * <p>The place is known when the next lines of the file ended the form, or when the form is one line at the end of
     * the file.
     *
     * @param opener raw index of the opening bracket
     * @param end raw index of the line terminator at which the form ends, or of the end of the file
     * @return the fix, or {@code null} when the place is not known
     * @since 0.2.0
     */
    @Nullable
    Suggestion missingCloser(final int opener, final int end) {
        final TokenInput tokens = this.parser.tokens();
        int before = end - 1;
        while (before > opener && tokens.kind(before).isTrivia()) {
            this.poll(end - before);
            before--;
        }
        if (this.kindAt(end) == XiniKind.EOF) {
            for (int index = opener; index < before; index++) {
                this.poll(index - opener);
                if (this.kindAt(index) == XiniKind.NEWLINE) {
                    return null;
                }
            }
        }
        return this.missingEnd(opener, before);
    }

    /**
     * Offers to write the closing bracket of a group that ends with a line.
     *
     * <p>The brace of a block of several lines gets its own line, as deep as the line on which the block opens, and so
     * does the bracket of a list that begins behind the line of its opening one.
     *
     * @param opener raw index of the opening bracket
     * @param before raw index of the last token of the group
     * @return the fix, or {@code null} for a bracket whose place is not known
     * @since 0.2.0
     */
    @Nullable
    Suggestion missingEnd(final int opener, final int before) {
        final TokenInput tokens = this.parser.tokens();
        final String bracket = switch (this.kindAt(opener)) {
            case L_BRACE, SCRIPT_OPEN -> "}";
            case L_BRACKET -> "]";
            case L_PAREN -> ")";
            default -> null;
        };
        if (bracket == null || (tokens.flags(before) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
            return null;
        }
        String terminator = null;
        boolean first = true;
        for (int index = opener + 1; terminator == null && index < before; index++) {
            this.poll(index - opener);
            if (this.kindAt(index) == XiniKind.NEWLINE) {
                terminator = tokens.text(index).toString();
            }
            first &= tokens.kind(index).isTrivia();
            if (!"}".equals(bracket) && !(first && "]".equals(bracket))) {
                break;
            }
        }
        final boolean blank = "}".equals(bracket) && opener < before
                && this.kindAt(opener + 1) == XiniKind.WHITESPACE;
        final Span last = this.span(before);
        return TextFixes.likely("Add the missing `" + bracket + "`", TextEdit.insert(last.unit(), last.end(),
                terminator != null ? terminator + this.indentAt(opener) + bracket : blank ? " " + bracket : bracket));
    }

    /**
     * Returns the blanks before the line of a token.
     *
     * @param index raw index of the token
     * @return blanks, empty when the line stands at the margin
     * @since 0.2.0
     */
    @NotNull
    private String indentAt(final int index) {
        int first = index;
        while (first > 0 && this.kindAt(first - 1) != XiniKind.NEWLINE) {
            this.poll(index - first);
            first--;
        }
        return this.kindAt(first) == XiniKind.WHITESPACE ? this.parser.tokens().text(first).toString() : "";
    }

    /**
     * Reports whether the framework produced its synthetic token-limit error token.
     *
     * <p>An ordinary language lexer error also uses {@code ERROR_TOKEN}; only {@code AN0106} marks a truncated stream.
     * Its error location is found once because recovery can ask this question for every later token.
     *
     * @return {@code true} when the stream contains the token-limit error token
     */
    boolean truncated() {
        if (this.tokenLimitIndex == -2) {
            final TokenInput tokens = this.parser.tokens();
            int limitStart = -1;
            final List<Diagnostic> diagnostics = tokens.diagnostics();
            for (int index = 0; index < diagnostics.size(); index++) {
                if (index % POLL_INTERVAL == 0) {
                    this.parser.options().cancellation().checkCancelled();
                }
                final Diagnostic diagnostic = diagnostics.get(index);
                if (diagnostic.code().equals(LexCodes.TOO_MANY_TOKENS) && diagnostic.anchorSpan() != null) {
                    limitStart = diagnostic.anchorSpan().start();
                    break;
                }
            }
            this.tokenLimitIndex = -1;
            if (limitStart >= 0) {
                for (int index = 0; index < tokens.size(); index++) {
                    if (index % POLL_INTERVAL == 0) {
                        this.parser.options().cancellation().checkCancelled();
                    }
                    if (tokens.start(index) == limitStart && this.kindAt(index) == XiniKind.ERROR_TOKEN) {
                        this.tokenLimitIndex = index;
                        break;
                    }
                }
            }
        }
        return this.tokenLimitIndex >= 0;
    }

    /**
     * Reports whether the parser cursor has reached the framework's token-limit fallback token.
     *
     * @return {@code true} when the current raw token is at or after the fallback token
     */
    boolean truncatedHere() {
        return this.truncated() && this.index() >= this.tokenLimitIndex;
    }

    /**
     * Reports whether the current token precedes or reaches the token-limit fallback token.
     *
     * @return {@code true} when the next parser decision depends on truncated source text
     */
    boolean truncatedAtBoundary() {
        return this.truncated() && this.index() >= this.tokenLimitIndex - 1;
    }

    /**
     * Grants the first unknown-modifier report of the current line.
     *
     * @return {@code true} once after each {@link #beginLine()}
     */
    boolean reportUnknownModifierOnce() {
        if (this.unknownReported) {
            return false;
        }
        this.unknownReported = true;
        return true;
    }
}
