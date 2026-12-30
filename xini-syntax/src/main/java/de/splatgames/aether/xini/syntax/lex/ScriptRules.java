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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TextChecks;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Applies the stateless token rules shared by all script-bearing lexer frames.
 *
 * <p>Frame replacement counts delimiters without recursion. Strings and comments consume their internal punctuation,
 * while templates push an interpolation frame only at a backslash followed by a left curly bracket. Every successful
 * call consumes at least one UTF-16 unit, and malformed input is represented by tokens and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRules {

    /**
     * Most characters behind a semicolon that are read to find the end of the line.
     *
     * @since 0.2.0
     */
    private static final int MAX_LINE_LOOK_AHEAD = 256;

    /**
     * Contains the two script blank units.
     */
    @NotNull
    private static final CharClass BLANK = CharClass.HORIZONTAL_SPACE;

    /**
     * Contains source characters other than LF and CR.
     */
    @NotNull
    private static final CharClass LINE_BODY = CharClass.range(0, Character.MAX_CODE_POINT)
            .minus(CharClass.LINE_TERMINATOR);

    /**
     * Starts a script identifier.
     */
    @NotNull
    private static final CharClass IDENT_START = CharClass.UNICODE_ID_START.or(CharClass.of("_"));

    /**
     * Continues a script identifier or malformed numeric tail.
     */
    @NotNull
    private static final CharClass IDENT_PART = CharClass.UNICODE_ID_CONTINUE;

    /**
     * Contains ordinary single-line string text.
     */
    @NotNull
    private static final CharClass STRING_TEXT = LINE_BODY.minus(CharClass.of("\"\\"));

    /**
     * Contains ordinary text-block text.
     */
    @NotNull
    private static final CharClass BLOCK_TEXT = CharClass.range(0, Character.MAX_CODE_POINT)
            .minus(CharClass.of("\"\\"));

    /**
     * Contains ordinary raw-string text.
     */
    @NotNull
    private static final CharClass RAW_BODY = LINE_BODY.minus(CharClass.of("'"));

    /**
     * Contains ordinary nested-comment text.
     */
    @NotNull
    private static final CharClass COMMENT_TEXT = CharClass.range(0, Character.MAX_CODE_POINT)
            .minus(CharClass.of("*/"));

    /**
     * Coalesces adjacent characters that cannot begin any script token.
     */
    @NotNull
    private static final CharClass SCRIPT_STRAY = LINE_BODY.minus(BLANK).minus(IDENT_START)
            .minus(CharClass.ASCII_DIGIT)
            .minus(CharClass.of("\"'/()[]{},;:.=<>+-*%&|^!?@#$"));

    /**
     * Whether a number sign directly before a left bracket begins a library attribute.
     *
     * @since 0.2.0
     */
    private final boolean library;

    /**
     * Lexer without recovery that tells whether an open form closes, or {@code null} when no form ends early.
     *
     * @since 0.2.0
     */
    @Nullable
    private final Lexer unrecovered;

    /**
     * Creates the script token rules of one lexer.
     *
     * @param library whether the attributes of library files are accepted
     * @param unrecovered lexer without recovery that tells whether an open form closes, or {@code null} when no form
     *         ends early
     * @since 0.2.0
     */
    ScriptRules(final boolean library, @Nullable final Lexer unrecovered) {
        this.library = library;
        this.unrecovered = unrecovered;
    }

    /**
     * Scans one token that starts on a script frame.
     *
     * @param cx active lexer context
     * @param frame frame captured at the token start
     * @return declaration of the consumed token
     */
    @NotNull
    XiniKind script(@NotNull final LexContext cx, @NotNull final XiniMode.Script frame) {
        final int current = cx.peek();
        if (current == '\n' || current == '\r') {
            cx.advance();
            if (current == '\r') {
                cx.eat('\n');
            }
            if ((frame.region() == XiniMode.Script.Region.HEAD
                    || frame.region() == XiniMode.Script.Region.LINE_BODY) && frame.depth() == 0) {
                if (frame.region() == XiniMode.Script.Region.LINE_BODY) {
                    this.checkContinuation(cx);
                } else if (MissingOpener.opens(cx, XiniMode.Script.Region.BLOCK, frame, this.unrecovered)) {
                    return XiniKind.NEWLINE;
                }
                cx.flag(XiniLexer.REGION_END);
                leaveFrame(cx);
            } else if (MissingCloser.before(cx, frame, this.unrecovered)) {
                XiniRules.cut(cx);
            }
            return XiniKind.NEWLINE;
        }
        if (BLANK.contains(current)) {
            cx.eatWhile(BLANK);
            return XiniKind.WHITESPACE;
        }
        if (current == '\\' && cx.peek(1) == '{' && frame.region() == XiniMode.Script.Region.INTERPOLATION
                && !cx.modes().isBase()) {
            // the next interpolation of the same text begins, so the brace of this one is missing
            cx.flag(XiniLexer.REGION_CUT);
            leaveFrame(cx);
            if (cx.mode() instanceof final XiniMode.Template around) {
                return this.template(cx, around);
            }
        }
        if (current == '"') {
            return cx.lookingAt("\"\"\"") ? this.textBlock(cx) : this.string(cx);
        }
        if (current == '\'') {
            return cx.lookingAt("'''") ? this.rawTextBlock(cx) : this.rawString(cx);
        }
        if (current == '/') {
            return this.slash(cx);
        }
        if (isAsciiDigit(current)) {
            return this.number(cx);
        }
        if (IDENT_START.contains(cx.peekCodePoint())) {
            return this.word(cx);
        }
        if (current == '$' && cx.peek(1) == '{') {
            cx.advance(2);
            cx.error(XiniScriptSyntaxCodes.NESTED_SCRIPT_OPENER,
                    XiniScriptSyntaxCodes.NESTED_SCRIPT_OPENER.message(), cx.tokenStart(), cx.offset());
            cx.flag(TokenFlags.MALFORMED);
            this.changeDepth(frame, cx, 1);
            return XiniKind.ERROR_TOKEN;
        }
        if (this.library && current == '#' && cx.peek(1) == '[') {
            cx.advance();
            return XiniKind.HASH;
        }
        if (current == '#' && (cx.peek(1) == '[' || (cx.peek(1) == '!' && cx.peek(2) == '['))) {
            return this.reservedAttribute(cx);
        }
        if (current == '#') {
            cx.eatWhile(LINE_BODY);
            final Diagnostic.Builder report = Diagnostic.builder(XiniScriptSyntaxCodes.HASH_IN_SCRIPT,
                            XiniScriptSyntaxCodes.HASH_IN_SCRIPT.message())
                    .primary(cx.unit().span(cx.tokenStart(), cx.tokenStart() + 1), null);
            // a directive that stands in a script is no comment that lost its slashes
            if (DirectiveNames.recognize(cx.text(), cx.tokenStart(), cx.offset()) < 0
                    && DirectiveNames.nearMiss(cx.text(), cx.tokenStart(), cx.offset()) < 0) {
                final Diagnostic.Builder _ = report.suggestReplace(
                        cx.unit().span(cx.tokenStart(), cx.tokenStart() + 1), "//",
                        "script comments start with two slashes");
            }
            cx.report(report.build());
            cx.flag(TokenFlags.MALFORMED);
            return XiniKind.ERROR_TOKEN;
        }
        final XiniKind punctuation = this.punctuation(cx, frame);
        if (punctuation != null) {
            return punctuation;
        }
        final int codePoint = cx.advanceCodePoint();
        cx.eatWhile(SCRIPT_STRAY);
        cx.error(XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER,
                XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER.message(Arg.code("char", display(codePoint))),
                cx.tokenStart(), cx.tokenStart() + Character.charCount(codePoint));
        cx.flag(TokenFlags.MALFORMED);
        return XiniKind.ERROR_TOKEN;
    }

    /**
     * Scans an attribute written as {@code #[...]} or {@code #![...]} in a script of an ordinary file.
     *
     * <p>The whole attribute is one comment token flagged malformed, with one diagnostic, so that the item behind it
     * is read as if the attribute were not there. An attribute that is not closed on its line ends at the
     * line end. Brackets inside it nest, and a string inside it may hold a bracket.
     *
     * @param cx active lexer context at the number sign
     * @return the comment token that stands for the attribute
     * @since 0.2.0
     */
    @NotNull
    private XiniKind reservedAttribute(@NotNull final LexContext cx) {
        final String text = cx.text();
        int position = cx.offset() + (cx.peek(1) == '!' ? 3 : 2);
        int depth = 1;
        while (position < text.length() && depth > 0) {
            final char next = text.charAt(position);
            if (next == '\n' || next == '\r') {
                break;
            }
            if (next == '"') {
                position++;
                while (position < text.length() && text.charAt(position) != '"' && text.charAt(position) != '\n'
                        && text.charAt(position) != '\r') {
                    position += text.charAt(position) == '\\' ? 2 : 1;
                }
                position = Math.min(position, text.length());
                if (position < text.length() && text.charAt(position) == '"') {
                    position++;
                }
                continue;
            }
            depth += next == '[' ? 1 : next == ']' ? -1 : 0;
            position++;
        }
        position = Math.min(position, text.length());
        cx.advance(position - cx.offset());
        cx.report(Diagnostic.builder(XiniSyntaxCodes.RESERVED_ATTRIBUTE, XiniSyntaxCodes.RESERVED_ATTRIBUTE.message())
                .primary(cx.unit().span(cx.tokenStart(), cx.offset()), null)
                .help("write an attribute of a script as `@deprecated(\"...\")`, `@allow(\"...\")` or `@volatile`, "
                        + "or write a comment as `// ...`")
                .build());
        cx.flag(TokenFlags.MALFORMED);
        return XiniKind.LINE_COMMENT;
    }

    /**
     * Scans one script-alphabet token without applying script-frame transitions.
     *
     * @param cx active lexer context
     * @return token declaration, or {@code null} when no condition token starts here
     */
    @Nullable
    XiniKind conditionToken(@NotNull final LexContext cx) {
        final int current = cx.peek();
        if (isAsciiDigit(current)) {
            return this.number(cx);
        }
        if (IDENT_START.contains(cx.peekCodePoint())) {
            return this.word(cx);
        }
        if (current == '/') {
            cx.advance();
            return cx.eat('=') ? XiniKind.SLASH_EQ : XiniKind.SLASH;
        }
        return this.punctuation(cx, null);
    }

    /**
     * Scans one literal-text or delimiter token on a template frame.
     *
     * @param cx active lexer context
     * @param frame frame captured at the token start
     * @return template text, interpolation opener or template end
     */
    @NotNull
    XiniKind template(@NotNull final LexContext cx, @NotNull final XiniMode.Template frame) {
        if (frame.form() == XiniMode.Template.Form.STRING && cx.peek() == '"') {
            cx.advance();
            leaveFrame(cx);
            return XiniKind.TEMPLATE_END;
        }
        if (frame.form() == XiniMode.Template.Form.TEXT_BLOCK && cx.lookingAt("\"\"\"")) {
            cx.advance(3);
            leaveFrame(cx);
            return XiniKind.TEMPLATE_END;
        }
        if (cx.peek() == '\\' && cx.peek(1) == '{') {
            cx.advance(2);
            final XiniMode.Script interpolation = new XiniMode.Script(XiniMode.Script.Region.INTERPOLATION, 1);
            cx.push(interpolation);
            if (cx.mode().equals(interpolation)) {
                return XiniKind.INTERPOLATION_OPEN;
            }
            cx.flag(TokenFlags.MALFORMED);
            return XiniKind.ERROR_TOKEN;
        }
        return frame.form() == XiniMode.Template.Form.STRING
                ? this.templateStringText(cx) : this.templateBlockText(cx);
    }

    /**
     * Scans the decimal tuple index directly following a dot and leaves its frame.
     *
     * @param cx active lexer context
     * @return integer literal declaration
     */
    @NotNull
    XiniKind tupleIndex(@NotNull final LexContext cx) {
        cx.eatWhile(CharClass.ASCII_DIGIT);
        leaveFrame(cx);
        return XiniKind.INT_LITERAL;
    }

    /**
     * Reports script-specific control-character errors on a completed token.
     *
     * @param cx active lexer context after scanning
     * @param kind completed token kind
     */
    void postCheck(@NotNull final LexContext cx, @NotNull final XiniKind kind) {
        if (kind == XiniKind.WHITESPACE || kind == XiniKind.NEWLINE) {
            return;
        }
        if (kind == XiniKind.ERROR_TOKEN && cx.text().charAt(cx.tokenStart()) != '#'
                && !(cx.text().charAt(cx.tokenStart()) == '$'
                && cx.tokenStart() + 1 < cx.offset() && cx.text().charAt(cx.tokenStart() + 1) == '{')) {
            return;
        }
        final String text = cx.text();
        for (int index = cx.tokenStart(); index < cx.offset(); index++) {
            final char unit = text.charAt(index);
            if (isForbiddenControl(unit)) {
                cx.error(XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER,
                        XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER.message(
                                Arg.code("char", display(unit))), index, index + 1);
                cx.flag(TokenFlags.MALFORMED);
                break;
            }
        }
        final int position = TextChecks.findTextFlowControl(text, cx.tokenStart(), cx.offset());
        if (position >= 0) {
            final int codePoint = text.codePointAt(position);
            final Diagnostic diagnostic = Diagnostic.builder(XiniScriptSyntaxCodes.TEXT_FLOW_CONTROL,
                            XiniScriptSyntaxCodes.TEXT_FLOW_CONTROL.message())
                    .primary(cx.unit().span(position, position + Character.charCount(codePoint)), null)
                    .note("framework code: AN0105")
                    .build();
            cx.report(diagnostic);
            cx.flag(TokenFlags.MALFORMED);
        }
    }

    /**
     * Scans one identifier-shaped token and resolves script keywords.
     *
     * @param cx active lexer context
     * @return identifier, underscore or script keyword declaration
     */
    @NotNull
    private XiniKind word(@NotNull final LexContext cx) {
        cx.advanceCodePoint();
        cx.eatWhile(IDENT_PART);
        if (cx.lexemeEquals("_")) {
            return XiniKind.UNDERSCORE;
        }
        final SyntaxKind resolved = cx.keywordOr(XiniKind.IDENT.kind());
        return XiniKindSets.SCRIPT_KEYWORDS.contains(resolved) ? XiniKind.of(resolved) : XiniKind.IDENT;
    }

    /**
     * Scans slash operators and the two script comment forms.
     *
     * @param cx active lexer context
     * @return slash operator or comment declaration
     */
    @NotNull
    private XiniKind slash(@NotNull final LexContext cx) {
        if (cx.peek(1) == '/') {
            cx.advance(2);
            cx.eatWhile(LINE_BODY);
            final String text = cx.text();
            final int start = cx.tokenStart();
            return start + 2 < cx.offset() && text.charAt(start + 2) == '/'
                    && (start + 3 >= cx.offset() || text.charAt(start + 3) != '/')
                    ? XiniKind.DOC_COMMENT : XiniKind.LINE_COMMENT;
        }
        if (cx.peek(1) == '*') {
            final int opening = cx.tokenStart();
            cx.advance(2);
            int depth = 1;
            while (!cx.atEnd()) {
                cx.eatWhile(COMMENT_TEXT);
                if (cx.lookingAt("/*")) {
                    cx.advance(2);
                    if (depth < Integer.MAX_VALUE) {
                        depth++;
                    }
                } else if (cx.lookingAt("*/")) {
                    cx.advance(2);
                    depth--;
                    if (depth == 0) {
                        return XiniKind.BLOCK_COMMENT;
                    }
                } else {
                    cx.advance();
                }
            }
            cx.error(XiniScriptSyntaxCodes.UNTERMINATED_LITERAL,
                    XiniScriptSyntaxCodes.UNTERMINATED_LITERAL.message(Arg.text("what", "comment")),
                    opening, opening + 2);
            cx.flag(TokenFlags.UNTERMINATED);
            return XiniKind.BLOCK_COMMENT;
        }
        if (cx.peek(1) == '=') {
            cx.advance(2);
            return XiniKind.SLASH_EQ;
        }
        cx.advance();
        return XiniKind.SLASH;
    }

    /**
     * Scans and classifies one script number token.
     *
     * @param cx active lexer context
     * @return classified literal declaration
     */
    @NotNull
    private XiniKind number(@NotNull final LexContext cx) {
        final int start = cx.tokenStart();
        cx.eatWhile(IDENT_PART);
        if (cx.peek() == '.' && isAsciiDigit(cx.peek(1))) {
            cx.advance();
            cx.eatWhile(IDENT_PART);
        }
        while ((cx.peek() == '+' || cx.peek() == '-') && (cx.lexeme().endsWith("e") || cx.lexeme().endsWith("E"))) {
            cx.advance();
            cx.eatWhile(IDENT_PART);
        }
        final ScriptNumbers.Scan scan = ScriptNumbers.scan(cx.text(), start, cx.offset());
        cx.peek();
        cx.reset(scan.end());
        if (scan.malformed()) {
            if (scan.leadingZero()) {
                final Diagnostic diagnostic = Diagnostic.builder(XiniScriptSyntaxCodes.MALFORMED_NUMBER,
                                XiniScriptSyntaxCodes.MALFORMED_NUMBER.message())
                        .primary(cx.unit().span(start, scan.end()), null)
                        .help("octal is written `0o17`")
                        .build();
                cx.report(diagnostic);
            } else {
                cx.error(XiniScriptSyntaxCodes.MALFORMED_NUMBER,
                        XiniScriptSyntaxCodes.MALFORMED_NUMBER.message());
            }
            cx.flag(TokenFlags.MALFORMED);
        }
        return scan.kind();
    }

    /**
     * Scans a double-quoted string or enters template mode at its first interpolation.
     *
     * @param cx active lexer context
     * @return string or template-start declaration
     */
    @NotNull
    private XiniKind string(@NotNull final LexContext cx) {
        final int opening = cx.tokenStart();
        cx.advance();
        final int bodyStart = cx.offset();
        while (true) {
            cx.eatWhile(STRING_TEXT);
            if (cx.peek() == '"') {
                cx.advance();
                return XiniKind.STRING;
            }
            if (cx.peek() == '\\' && cx.peek(1) == '{') {
                cx.reset(bodyStart);
                final XiniMode.Template template = new XiniMode.Template(XiniMode.Template.Form.STRING);
                cx.push(template);
                if (cx.mode().equals(template)) {
                    return XiniKind.TEMPLATE_START;
                }
                this.scanRefusedString(cx);
                cx.flag(TokenFlags.MALFORMED);
                return XiniKind.STRING;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() == -1 || cx.peek() == '\n' || cx.peek() == '\r') {
                    return this.unterminated(cx, opening, 1, XiniKind.STRING);
                }
                cx.advanceCodePoint();
            } else {
                return this.unterminated(cx, opening, 1, XiniKind.STRING);
            }
        }
    }

    /**
     * Completes a string after a template push was refused.
     *
     * @param cx active lexer context behind the opening quote
     */
    private void scanRefusedString(@NotNull final LexContext cx) {
        while (true) {
            cx.eatWhile(STRING_TEXT);
            if (cx.peek() == '"') {
                cx.advance();
                return;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() == -1 || cx.peek() == '\n' || cx.peek() == '\r') {
                    return;
                }
                cx.advanceCodePoint();
            } else {
                return;
            }
        }
    }

    /**
     * Scans a triple-double-quoted text block or enters template mode.
     *
     * @param cx active lexer context
     * @return text-block or template-start declaration
     */
    @NotNull
    private XiniKind textBlock(@NotNull final LexContext cx) {
        final int opening = cx.tokenStart();
        XiniRules.blockOpener(cx, "\"\"\"");
        final int bodyStart = cx.offset();
        while (true) {
            cx.eatWhile(BLOCK_TEXT);
            if (cx.lookingAt("\"\"\"")) {
                cx.advance(3);
                return XiniKind.TEXT_BLOCK;
            }
            if (cx.peek() == '\\' && cx.peek(1) == '{') {
                cx.reset(bodyStart);
                final XiniMode.Template template = new XiniMode.Template(XiniMode.Template.Form.TEXT_BLOCK);
                cx.push(template);
                if (cx.mode().equals(template)) {
                    return XiniKind.TEMPLATE_START;
                }
                this.scanRefusedBlock(cx);
                cx.flag(TokenFlags.MALFORMED);
                return XiniKind.TEXT_BLOCK;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() != -1) {
                    cx.advanceCodePoint();
                }
            } else if (cx.peek() == '"') {
                cx.advance();
            } else {
                return this.unterminated(cx, opening, 3, XiniKind.TEXT_BLOCK);
            }
        }
    }

    /**
     * Completes a text block after a template push was refused.
     *
     * @param cx active lexer context behind its opening delimiter
     */
    private void scanRefusedBlock(@NotNull final LexContext cx) {
        while (true) {
            cx.eatWhile(BLOCK_TEXT);
            if (cx.lookingAt("\"\"\"")) {
                cx.advance(3);
                return;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() != -1) {
                    cx.advanceCodePoint();
                }
            } else if (cx.peek() == '"') {
                cx.advance();
            } else {
                return;
            }
        }
    }

    /**
     * Scans a single-quoted raw string.
     *
     * @param cx active lexer context
     * @return raw-string declaration
     */
    @NotNull
    private XiniKind rawString(@NotNull final LexContext cx) {
        final int opening = cx.tokenStart();
        cx.advance();
        cx.eatWhile(RAW_BODY);
        if (!cx.eat('\'')) {
            return this.unterminated(cx, opening, 1, XiniKind.RAW_STRING);
        }
        return XiniKind.RAW_STRING;
    }

    /**
     * Scans a raw text block through its first closing delimiter.
     *
     * @param cx active lexer context
     * @return raw-text-block declaration
     */
    @NotNull
    private XiniKind rawTextBlock(@NotNull final LexContext cx) {
        final int opening = cx.tokenStart();
        XiniRules.blockOpener(cx, "'''");
        if (!cx.eatThrough("'''")) {
            return this.unterminated(cx, opening, 3, XiniKind.RAW_TEXT_BLOCK);
        }
        return XiniKind.RAW_TEXT_BLOCK;
    }

    /**
     * Reports and flags one unterminated script literal.
     *
     * @param cx active lexer context
     * @param opening opening-delimiter offset
     * @param length opening-delimiter length
     * @param kind token kind retained for recovery
     * @return {@code kind}
     */
    @NotNull
    private XiniKind unterminated(@NotNull final LexContext cx, final int opening, final int length,
                                  @NotNull final XiniKind kind) {
        cx.error(XiniScriptSyntaxCodes.UNTERMINATED_LITERAL,
                XiniScriptSyntaxCodes.UNTERMINATED_LITERAL.message(Arg.text("what", "string")),
                opening, opening + length);
        cx.flag(TokenFlags.UNTERMINATED);
        if (length == 1 && cx.mode() instanceof final XiniMode.Script frame
                && frame.region() == XiniMode.Script.Region.INTERPOLATION) {
            // the quote was most likely the end of the text around an interpolation without its brace
            cx.flag(XiniLexer.REGION_CUT);
            leaveFrame(cx);
            if (cx.mode() instanceof final XiniMode.Template around
                    && around.form() == XiniMode.Template.Form.STRING) {
                leaveFrame(cx);
            }
        }
        return kind;
    }

    /**
     * Scans one text part of a single-line template.
     *
     * @param cx active lexer context
     * @return template-text declaration
     */
    @NotNull
    private XiniKind templateStringText(@NotNull final LexContext cx) {
        final int start = cx.tokenStart();
        while (true) {
            cx.eatWhile(STRING_TEXT);
            if ((cx.peek() == '\\' && cx.peek(1) == '{') || cx.peek() == '"') {
                return XiniKind.TEMPLATE_TEXT;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() == -1 || cx.peek() == '\n' || cx.peek() == '\r') {
                    break;
                }
                cx.advanceCodePoint();
            } else {
                break;
            }
        }
        cx.error(XiniScriptSyntaxCodes.UNTERMINATED_LITERAL,
                XiniScriptSyntaxCodes.UNTERMINATED_LITERAL.message(Arg.text("what", "string")),
                start, cx.offset());
        cx.flag(TokenFlags.UNTERMINATED);
        leaveFrame(cx);
        return XiniKind.TEMPLATE_TEXT;
    }

    /**
     * Scans one text part of a text-block template.
     *
     * @param cx active lexer context
     * @return template-text declaration
     */
    @NotNull
    private XiniKind templateBlockText(@NotNull final LexContext cx) {
        final int start = cx.tokenStart();
        while (true) {
            cx.eatWhile(BLOCK_TEXT);
            if (cx.lookingAt("\"\"\"") || (cx.peek() == '\\' && cx.peek(1) == '{')) {
                return XiniKind.TEMPLATE_TEXT;
            }
            if (cx.peek() == '\\') {
                cx.advance();
                if (cx.peek() != -1) {
                    cx.advanceCodePoint();
                }
            } else if (cx.peek() == '"') {
                cx.advance();
            } else {
                cx.error(XiniScriptSyntaxCodes.UNTERMINATED_LITERAL,
                        XiniScriptSyntaxCodes.UNTERMINATED_LITERAL.message(Arg.text("what", "string")),
                        start, cx.offset());
                cx.flag(TokenFlags.UNTERMINATED);
                return XiniKind.TEMPLATE_TEXT;
            }
        }
    }

    /**
     * Matches script punctuation by longest spelling and applies frame transitions.
     *
     * @param cx active lexer context
     * @param frame script frame at token start, or {@code null} to suppress every frame transition
     * @return punctuation declaration, or {@code null} for a stray character
     */
    @Nullable
    private XiniKind punctuation(@NotNull final LexContext cx, @Nullable final XiniMode.Script frame) {
        final String[] spellings = {"..=", "<<=", "::", "..", "->", "=>", "==", "!=", "<=", "<<", "&&",
                "||", "??", "+=", "-=", "*=", "%=", "&=", "|=", "^=", "+%", "-%", "*%", "+|", "-|", "*|"};
        final XiniKind[] kinds = {XiniKind.DOT_DOT_EQ, XiniKind.SHL_EQ, XiniKind.COLON_COLON, XiniKind.DOT_DOT,
                XiniKind.ARROW, XiniKind.FAT_ARROW, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ, XiniKind.SHL,
                XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION, XiniKind.PLUS_EQ, XiniKind.MINUS_EQ,
                XiniKind.STAR_EQ, XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ,
                XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT, XiniKind.PLUS_PIPE,
                XiniKind.MINUS_PIPE, XiniKind.STAR_PIPE};
        for (int index = 0; index < spellings.length; index++) {
            if (cx.lookingAt(spellings[index])) {
                cx.advance(spellings[index].length());
                return kinds[index];
            }
        }
        final int current = cx.peek();
        XiniKind kind = switch (current) {
            case '(' -> XiniKind.L_PAREN;
            case ')' -> XiniKind.R_PAREN;
            case '[' -> XiniKind.L_BRACKET;
            case ']' -> XiniKind.R_BRACKET;
            case '{' -> XiniKind.L_BRACE;
            case '}' -> XiniKind.R_BRACE;
            case ',' -> XiniKind.COMMA;
            case ';' -> XiniKind.SEMI;
            case ':' -> XiniKind.COLON;
            case '.' -> XiniKind.DOT;
            case '=' -> XiniKind.EQUALS;
            case '<' -> XiniKind.LT;
            case '>' -> XiniKind.GT;
            case '+' -> XiniKind.PLUS;
            case '-' -> XiniKind.MINUS;
            case '*' -> XiniKind.STAR;
            case '%' -> XiniKind.PERCENT;
            case '&' -> XiniKind.AMP;
            case '|' -> XiniKind.PIPE;
            case '^' -> XiniKind.CARET;
            case '!' -> XiniKind.BANG;
            case '?' -> XiniKind.QUESTION;
            case '@' -> XiniKind.AT;
            default -> null;
        };
        if (kind == null) {
            return null;
        }
        cx.advance();
        if (frame == null) {
            return kind;
        }
        if (current == '{') {
            this.openBrace(frame, cx);
        } else if (current == '}') {
            kind = this.closeBrace(frame, cx);
        } else if ((current == '(' || current == '[') && this.countsBrackets(frame)) {
            this.changeDepth(frame, cx, 1);
        } else if ((current == ')' || current == ']') && this.countsBrackets(frame)) {
            this.changeDepth(frame, cx, -1);
        } else if (current == '=' && frame.region() == XiniMode.Script.Region.HEAD && frame.depth() == 0) {
            cx.replace(frame.with(XiniMode.Script.Region.LINE_BODY, 0));
        } else if (current == ';' && frame.region() == XiniMode.Script.Region.LINE_BODY && frame.depth() == 0) {
            cx.error(XiniScriptSyntaxCodes.SEMICOLON_IN_LINE_BODY,
                    XiniScriptSyntaxCodes.SEMICOLON_IN_LINE_BODY.message(Arg.text("problem", endsLine(cx)
                            ? "is not needed here; remove it"
                            : "is not allowed here; put several statements in `{ }`")));
            cx.flag(TokenFlags.MALFORMED);
        } else if (current == '.' && isAsciiDigit(cx.peek())) {
            cx.push(new XiniMode.TupleIndex());
        }
        return kind;
    }

    /**
     * Reports whether nothing but blanks, comments and further semicolons follows on the line.
     *
     * <p>A comment that goes over the end of the line ends it. The look-ahead is bounded, because a line can consist of
     * semicolons only and each of them asks.
     *
     * @param cx active lexer context
     * @return whether the line, or the file, ends here; {@code false} when that is further away than the bound
     * @since 0.2.0
     */
    private static boolean endsLine(@NotNull final LexContext cx) {
        int comments = 0;
        for (int ahead = 0; ahead < MAX_LINE_LOOK_AHEAD; ahead++) {
            final int next = cx.peek(ahead);
            if (next == -1 || next == '\n' || next == '\r') {
                return true;
            }
            if (next == '/' && cx.peek(ahead + 1) == '*') {
                comments++;
                ahead++;
            } else if (comments > 0) {
                if (next == '*' && cx.peek(ahead + 1) == '/') {
                    comments--;
                    ahead++;
                }
            } else if (next == '/' && cx.peek(ahead + 1) == '/') {
                return true;
            } else if (next != ' ' && next != '\t' && next != ';') {
                return false;
            }
        }
        return false;
    }

    /**
     * Reports whether paired parentheses and brackets contribute to a frame's depth.
     *
     * <p>Value, block and interpolation regions close on braces alone, so their ordinary paired punctuation must not
     * suppress the brace that ends the region. Heads and single-expression line bodies need the count to distinguish
     * a physical line break inside a nested expression from a form boundary.
     *
     * @param frame frame at token start
     * @return whether parentheses and brackets adjust the frame depth
     */
    private boolean countsBrackets(@NotNull final XiniMode.Script frame) {
        return frame.region() == XiniMode.Script.Region.HEAD
                || frame.region() == XiniMode.Script.Region.LINE_BODY;
    }

    /**
     * Applies an opening curly bracket to one region.
     *
     * @param frame region frame at token start
     * @param cx active lexer context
     */
    private void openBrace(@NotNull final XiniMode.Script frame, @NotNull final LexContext cx) {
        if (frame.region() == XiniMode.Script.Region.HEAD && frame.depth() == 0) {
            cx.replace(frame.with(XiniMode.Script.Region.BLOCK, 1));
        } else {
            this.changeDepth(frame, cx, 1);
        }
    }

    /**
     * Applies a closing curly bracket and returns its region-specific kind.
     *
     * @param frame region frame at token start
     * @param cx active lexer context
     * @return ordinary or region-specific closing kind
     */
    @NotNull
    private XiniKind closeBrace(@NotNull final XiniMode.Script frame, @NotNull final LexContext cx) {
        if (frame.region() == XiniMode.Script.Region.VALUE && frame.depth() == 1) {
            cx.flag(XiniLexer.REGION_END);
            XiniRules.leaveAboveValue(cx);
            return XiniKind.SCRIPT_CLOSE;
        }
        if ((frame.region() == XiniMode.Script.Region.BLOCK || frame.region() == XiniMode.Script.Region.ITEMS)
                && (frame.depth() == 1 || frame.resumed())) {
            return this.closeBody(frame, cx);
        }
        if (frame.region() == XiniMode.Script.Region.INTERPOLATION && frame.depth() == 1) {
            leaveFrame(cx);
            return XiniKind.INTERPOLATION_CLOSE;
        }
        this.changeDepth(frame, cx, -1);
        return XiniKind.R_BRACE;
    }

    /**
     * Applies a closing curly bracket that can end a function body or a script block.
     *
     * @param frame region frame at token start
     * @param cx active lexer context
     * @return kind of the bracket
     * @since 0.2.0
     */
    @NotNull
    private XiniKind closeBody(@NotNull final XiniMode.Script frame, @NotNull final LexContext cx) {
        final boolean ends = frame.resumed() ? MissingOpener.ends(cx, frame)
                : !MissingOpener.goesOn(cx, frame, this.unrecovered);
        if (ends ? frame.resumed() : frame.depth() == 1) {
            // a brace was supplied before this one, which must not go without an error
            cx.flag(XiniLexer.REGION_CUT);
        }
        if (ends) {
            cx.flag(XiniLexer.REGION_END);
            cx.replace(new XiniMode.Trailer(false));
        } else if (frame.depth() > 1) {
            this.changeDepth(frame, cx, -1);
        }
        return XiniKind.R_BRACE;
    }

    /**
     * Saturatingly adjusts the current region depth.
     *
     * @param frame frame at token start
     * @param cx active lexer context
     * @param change positive or negative one
     */
    private void changeDepth(@NotNull final XiniMode.Script frame, @NotNull final LexContext cx, final int change) {
        final int depth;
        if (change > 0) {
            depth = frame.depth() == Integer.MAX_VALUE ? Integer.MAX_VALUE : frame.depth() + 1;
        } else {
            depth = Math.max(0, frame.depth() - 1);
        }
        cx.replace(frame.with(frame.region(), depth));
    }

    /**
     * Warns when the next physical line begins with a continuation-shaped operator.
     *
     * @param cx active lexer context behind the ending line terminator
     */
    private void checkContinuation(@NotNull final LexContext cx) {
        final int mark = cx.offset();
        cx.eatWhile(BLANK);
        final int position = cx.offset();
        final int first = cx.peek();
        final int second = cx.peek(1);
        cx.reset(mark);
        final boolean operator = first == '+' || first == '-' || first == '*' || first == '%' || first == '&'
                || first == '|' || first == '^' || first == '<' || first == '>' || first == '.'
                || (first == '/' && second != '/' && second != '*')
                || (first == '=' && second == '=') || (first == '!' && second == '=')
                || (first == '?' && second == '?');
        if (operator) {
            cx.warning(XiniScriptSyntaxCodes.CONTINUATION_LINE,
                    XiniScriptSyntaxCodes.CONTINUATION_LINE.message(), position, position + 1);
        }
    }

    /**
     * Leaves one pushed frame, or restores the ordinary line frame for a foreign base frame.
     *
     * @param cx active lexer context
     */
    private static void leaveFrame(@NotNull final LexContext cx) {
        if (cx.modes().isBase()) {
            cx.replace(new XiniMode.Line(false));
        } else {
            cx.pop();
        }
    }

    /**
     * Tests an ASCII decimal digit represented as an integer sentinel or unit.
     *
     * @param character candidate unit
     * @return whether it is between zero and nine
     */
    private static boolean isAsciiDigit(final int character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Formats one illegal code point without exposing surrounding source text.
     *
     * @param codePoint illegal code point
     * @return printable ASCII as one character, otherwise upper-case {@code U+} notation
     */
    @NotNull
    private static String display(final int codePoint) {
        if (codePoint >= 0x21 && codePoint <= 0x7E) {
            return new String(Character.toChars(codePoint));
        }
        final String digits = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        return "U+" + "0".repeat(Math.max(0, 4 - digits.length())) + digits;
    }

    /**
     * Tests the forbidden C0 and DEL characters inside script tokens.
     *
     * @param unit candidate UTF-16 unit
     * @return whether the unit is forbidden
     */
    private static boolean isForbiddenControl(final char unit) {
        return unit <= 0x08 || unit == 0x0B || unit == 0x0C
                || (unit >= 0x0E && unit <= 0x1F) || unit == 0x7F;
    }
}
