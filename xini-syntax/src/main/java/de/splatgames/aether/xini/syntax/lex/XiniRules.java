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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TextChecks;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.internal.MarkerScan;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Applies the stateless XINI-level configuration token rules.
 *
 * <p>All line position and composite nesting state lives in the supplied mode stack. Bulk framework scans provide
 * cancellation polling; bounded post-scans inspect only the token just consumed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniRules implements LevelRules {

    /**
     * Longest rest of a line that is read behind a word that is similar to a directive, in UTF-16 units.
     */
    private static final int MAX_DIRECTIVE = 512;
    /**
     * What follows an include: one quoted path.
     */
    private static final Pattern INCLUDED = Pattern.compile("\"[^\"\\\\]+\"|'[^']+'");
    /**
     * What follows a definition: an upper-case name, and a number, a text, a truth value or nothing.
     */
    private static final Pattern DEFINED = Pattern.compile(
            "[A-Z][A-Z0-9_]*(\\s+([0-9]+|true|false|\"[^\"\\\\]*\"|'[^']*'))?");
    /**
     * Contains every code point except LF and CR, including lone surrogate values.
     */
    @NotNull
    private static final CharClass LINE_BODY = CharClass.range(0, Character.MAX_CODE_POINT)
            .minus(CharClass.LINE_TERMINATOR);

    /**
     * Contains the two XINI blank characters, U+0020 and U+0009.
     */
    @NotNull
    private static final CharClass BLANK = CharClass.HORIZONTAL_SPACE;

    /**
     * Contains every non-blank unit of a physical line.
     */
    @NotNull
    private static final CharClass NON_BLANK = LINE_BODY.minus(BLANK);

    /**
     * Maps canonical directive-name indexes to keyword kinds.
     */
    @NotNull
    private static final XiniKind[] DIRECTIVE_KINDS = {
            XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
            XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF, XiniKind.KW_IFDEF,
            XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ERROR,
            XiniKind.KW_WARNING, XiniKind.KW_REGION, XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF,
            XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN, XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE,
            XiniKind.KW_SCHEMA, XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW, XiniKind.KW_UNSAFE
    };

    /**
     * Starts a bare key or section segment.
     */
    @NotNull
    private static final CharClass NAME_START = CharClass.UNICODE_ID_START
            .or(CharClass.of("_"))
            .or(CharClass.ASCII_DIGIT);

    /**
     * Continues a bare key or section segment.
     */
    @NotNull
    private static final CharClass NAME_PART = CharClass.UNICODE_ID_CONTINUE.or(CharClass.of("-"));

    /**
     * Starts an identifier in type syntax.
     */
    @NotNull
    private static final CharClass TYPE_START = CharClass.UNICODE_ID_START.or(CharClass.of("_"));

    /**
     * Continues an identifier in type syntax.
     */
    @NotNull
    private static final CharClass TYPE_PART = CharClass.UNICODE_ID_CONTINUE;

    /**
     * Groups characters that cannot begin another token in key position.
     */
    @NotNull
    private static final CharClass KEY_STRAY = LINE_BODY.minus(BLANK)
            .minus(NAME_START)
            .minus(CharClass.of("\"'.(),:=[;#"));

    /**
     * Groups characters that cannot begin another token inside an open section header.
     */
    @NotNull
    private static final CharClass HEADER_STRAY = LINE_BODY.minus(BLANK)
            .minus(NAME_START)
            .minus(CharClass.of("\"'.[]"));

    /**
     * Groups characters that cannot begin another type token.
     */
    @NotNull
    private static final CharClass TYPE_STRAY = LINE_BODY.minus(BLANK)
            .minus(TYPE_START)
            .minus(CharClass.of("=;#<>,()?.:"));

    /**
     * Groups stray type-head characters without consuming a unit-list opener.
     */
    @NotNull
    private static final CharClass UNIT_HEAD_STRAY = TYPE_STRAY.minus(CharClass.of("{"));

    /**
     * Contains unquoted list and map element text.
     */
    @NotNull
    private static final CharClass ELEMENT_RUN = LINE_BODY.minus(BLANK).minus(CharClass.of(",]}=;#"));

    /**
     * Contains ordinary units of a single-line escaped string.
     */
    @NotNull
    private static final CharClass STRING_BODY = LINE_BODY.minus(CharClass.of("\""));

    /**
     * Contains ordinary units of a single-line raw string.
     */
    @NotNull
    private static final CharClass RAW_BODY = LINE_BODY.minus(CharClass.of("'"));

    /**
     * Script token rules shared by computed values and item regions.
     */
    @NotNull
    private final ScriptRules scripts;

    /**
     * Whether the forms of library files are accepted.
     */
    private final boolean library;

    /**
     * Whether documentation comments are recognized at the data level.
     */
    private final boolean docs;

    /**
     * Lexer without recovery that tells whether an open form closes, or {@code null} when no form ends early.
     */
    @Nullable
    private final Lexer unrecovered;

    /**
     * Creates the rules of one XINI-level lexer.
     *
     * @param library whether the forms of library files are accepted
     * @param docs whether documentation comments are recognized at the data level
     * @param unrecovered lexer without recovery that tells whether an open form closes, or {@code null} when no form
     *         ends early
     */
    XiniRules(final boolean library, final boolean docs, @Nullable final Lexer unrecovered) {
        this.scripts = new ScriptRules(library, unrecovered);
        this.library = library;
        this.docs = docs;
        this.unrecovered = unrecovered;
    }

    /**
     * Scans one XINI-level token according to the active frame.
     *
     * @param cx active lexer context
     * @return declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    @Override
    public XiniKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        int current = cx.peek();
        if (current == 0xFEFF && cx.tokenStart() == 0 && cx.unit().text().bomLength() == 0) {
            cx.advance();
            return XiniKind.BYTE_ORDER_MARK;
        }
        while ((cx.mode() instanceof XiniMode.TupleIndex && !isAsciiDigit(current))
                || (cx.mode() instanceof XiniMode.Template template
                && template.form() == XiniMode.Template.Form.STRING && (current == '\n' || current == '\r'))) {
            if (cx.mode() instanceof XiniMode.Template) {
                cx.error(XiniScriptSyntaxCodes.UNTERMINATED_LITERAL,
                        XiniScriptSyntaxCodes.UNTERMINATED_LITERAL.message(Arg.text("what", "string")),
                        cx.tokenStart(), cx.tokenStart() + 1);
            }
            this.leaveFrame(cx);
            current = cx.peek();
        }
        if (cx.mode() instanceof XiniMode.Template template) {
            final XiniKind kind = this.scripts.template(cx, template);
            this.scripts.postCheck(cx, kind);
            this.flagTextEnd(cx);
            return kind;
        }
        if (cx.mode() instanceof XiniMode.TupleIndex) {
            final XiniKind kind = this.scripts.tupleIndex(cx);
            this.scripts.postCheck(cx, kind);
            this.flagTextEnd(cx);
            return kind;
        }
        if (cx.mode() instanceof XiniMode.Script script) {
            final XiniKind kind = this.scripts.script(cx, script);
            this.scripts.postCheck(cx, kind);
            this.flagTextEnd(cx);
            return kind;
        }
        if (current == '\n' || current == '\r') {
            cx.advance();
            if (current == '\r') {
                cx.eat('\n');
            }
            if (cx.mode() instanceof XiniMode.Composite composite
                    && MissingCloser.before(cx, composite, this.unrecovered)) {
                cut(cx);
            } else {
                this.leaveLine(cx);
            }
            return XiniKind.NEWLINE;
        }
        if (BLANK.contains(current)) {
            cx.eatWhile(BLANK);
            if (cx.mode() instanceof XiniMode.Trailer trailer && !trailer.spaced()) {
                cx.replace(new XiniMode.Trailer(true));
            } else if (cx.mode() instanceof XiniMode.Condition condition && !condition.spaced()) {
                cx.replace(new XiniMode.Condition(true));
            }
            return XiniKind.WHITESPACE;
        }

        final LexMode startMode = cx.mode();
        final XiniKind kind = this.scanByMode(cx, startMode, current);
        this.postCheck(cx, startMode, kind);
        this.flagTextEnd(cx);
        return kind;
    }

    /**
     * Dispatches a non-blank, non-terminator token from its starting frame.
     *
     * @param cx active lexer context
     * @param startMode active frame at the token start
     * @param current first UTF-16 unit
     * @return declaration of the consumed token
     */
    @NotNull
    private XiniKind scanByMode(@NotNull final LexContext cx, @NotNull final LexMode startMode, final int current) {
        if (startMode instanceof XiniMode.Directive(final XiniKind name)) {
            return this.directive(cx, current, name);
        }
        if (startMode instanceof XiniMode.Condition(final boolean spaced)) {
            final XiniKind kind = this.condition(cx, current, spaced);
            if (spaced) {
                cx.replace(new XiniMode.Condition(false));
            }
            return kind;
        }
        if (startMode instanceof XiniMode.Key) {
            return this.key(cx, current);
        }
        if (startMode instanceof XiniMode.SectionHeader(final boolean closed)) {
            return closed ? this.closedHeader(cx, current) : this.openHeader(cx, current);
        }
        if (startMode instanceof XiniMode.Type(final XiniMode.Type.Form form)) {
            return this.type(cx, current, form);
        }
        if (startMode instanceof XiniMode.Value) {
            return this.value(cx, current);
        }
        if (startMode instanceof XiniMode.Composite composite) {
            return this.composite(cx, current, composite);
        }
        if (startMode instanceof XiniMode.Trailer(final boolean spaced)) {
            return this.trailer(cx, current, spaced);
        }
        return this.line(cx, current);
    }

    /**
     * Scans the first non-blank token of a line and establishes its lasting frame.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return comment, section opener or key-position token
     */
    @NotNull
    private XiniKind line(@NotNull final LexContext cx, final int current) {
        if (current == ';') {
            return this.comment(cx, current);
        }
        if (current == '#') {
            return this.hash(cx);
        }
        if (this.inLibraryHeader(cx) && cx.lookingAt("//!")) {
            cx.eatWhile(LINE_BODY);
            return XiniKind.LINE_COMMENT;
        }
        final XiniKind doc = this.docLine(cx, current);
        if (doc != null) {
            return doc;
        }
        this.leaveHeader(cx);
        if (current == '[') {
            cx.advance();
            cx.push(new XiniMode.SectionHeader(false));
            return XiniKind.L_BRACKET;
        }
        cx.push(new XiniMode.Key());
        return this.key(cx, current);
    }

    /**
     * Scans a documentation line when one starts at the current character.
     *
     * <p>The caller guarantees that nothing but blanks precedes the character on its line.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return the declaration of the consumed line, or {@code null} when nothing was consumed
     */
    @Nullable
    private XiniKind docLine(@NotNull final LexContext cx, final int current) {
        if (!this.docs || current != '/' || cx.peek(1) != '/') {
            return null;
        }
        final XiniKind kind;
        if (cx.peek(2) == '!') {
            // A library file documents itself in its header only, where the caller has already taken the line.
            if (this.library) {
                return null;
            }
            kind = XiniKind.INNER_DOC_LINE;
        } else if (cx.peek(2) == '/' && cx.peek(3) != '/') {
            kind = XiniKind.DOC_LINE;
        } else {
            return null;
        }
        cx.eatWhile(LINE_BODY);
        return kind;
    }

    /**
     * Scans a directive keyword or an ordinary number-sign comment.
     *
     * @param cx active lexer context at a number sign
     * @return directive keyword or hash-comment declaration
     */
    @NotNull
    private XiniKind hash(@NotNull final LexContext cx) {
        cx.eatWhile(LINE_BODY);
        final int end = cx.offset();
        final int index = DirectiveNames.recognize(cx.text(), cx.tokenStart(), end);
        if (index >= 0) {
            final XiniKind kind = DIRECTIVE_KINDS[index];
            cx.reset(cx.tokenStart() + 1 + DirectiveNames.spelling(index).length());
            countGroup(cx, kind);
            cx.push(kind == XiniKind.KW_IF || kind == XiniKind.KW_ELIF
                    ? new XiniMode.Condition(false) : new XiniMode.Directive(kind));
            return kind;
        }
        if (this.inLibraryHeader(cx) && closedFileAttribute(cx.text(), cx.tokenStart(), end)) {
            return XiniKind.HASH_COMMENT;
        }
        if (this.attribute(cx, end)) {
            return XiniKind.HASH_COMMENT;
        }
        final int nearMiss = DirectiveNames.nearMiss(cx.text(), cx.tokenStart(), end);
        if (nearMiss >= 0) {
            final String name = "#" + DirectiveNames.spelling(nearMiss);
            final Span place = cx.unit().span(cx.tokenStart(),
                    DirectiveNames.nearMissEnd(cx.text(), cx.tokenStart(), end));
            final Diagnostic.Builder builder = Diagnostic.builder(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS,
                    XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.message(Arg.code("name", name))).primary(place, null);
            // below the first section or key the directive would be an error
            if (cx.mode() instanceof XiniMode.Line line && line.header()
                    && isMeant(name, cx.text(), place.end(), end)) {
                final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Change to `" + name + "`",
                        TextEdit.replace(place, name)));
            }
            cx.report(builder.build());
        } else {
            this.featureAlias(cx, end);
        }
        return XiniKind.HASH_COMMENT;
    }

    /**
     * Warns on a {@code #experimental} line, which from language version 1.1 is meant as a feature request.
     *
     * <p>The warning names {@code #feature} and carries no fix: the request needs a feature name and a release line
     * that only the author knows.
     *
     * @param cx active lexer context
     * @param end exclusive physical-line end
     */
    private void featureAlias(@NotNull final LexContext cx, final int end) {
        final int wordEnd = DirectiveNames.featureAliasEnd(cx.text(), cx.tokenStart(), end);
        if (wordEnd < 0 || !declaresFeatureVersion(cx)) {
            return;
        }
        cx.report(Diagnostic.builder(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS,
                        XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.message(Arg.code("name", "#feature")))
                .primary(cx.unit().span(cx.tokenStart(), wordEnd), null)
                .help("write `#feature experimental <name> for <release line>`")
                .build());
    }

    /**
     * Tells whether the marker of the file names version 1.1 or later, the first version in which the near miss
     * {@code #experimental} is reported.
     *
     * @param cx active lexer context
     * @return {@code true} for a valid marker of 1.1 or later
     */
    private static boolean declaresFeatureVersion(@NotNull final LexContext cx) {
        final MarkerScan.Marker marker = MarkerScan.find(cx.text(), cx.unit().text().bomLength() == 0);
        return marker != null && (marker.major() > 1 || marker.major() == 1 && marker.minor() >= 1);
    }

    /**
     * Tells whether the rest of a line shows that a directive was meant and not a sentence.
     *
     * <p>A condition can only follow from the lines around it, and a request for scripts is offered where one is
     * missing, so neither is decided here.
     *
     * @param name the directive with a similar name
     * @param text complete source text
     * @param start offset behind the word
     * @param end exclusive physical-line end
     * @return {@code true} for an include with one quoted path and for a definition of an upper-case name
     */
    private static boolean isMeant(@NotNull final String name, @NotNull final String text, final int start,
                                   final int end) {
        if (end - start > MAX_DIRECTIVE) {
            return false;
        }
        final String rest = text.substring(start, end).strip();
        return switch (name) {
            case "#include", "#include?" -> INCLUDED.matcher(rest).matches();
            case "#define" -> DEFINED.matcher(rest).matches();
            default -> false;
        };
    }

    /**
     * Tells whether a line is one complete file attribute, {@code #![name]} or {@code #![name(...)]}, with nothing but
     * blanks behind it.
     *
     * @param text complete source text
     * @param start offset of the number sign
     * @param end exclusive physical-line end
     * @return whether the line has the closed form
     */
    private static boolean closedFileAttribute(@NotNull final String text, final int start, final int end) {
        if (!text.startsWith("#![", start)) {
            return false;
        }
        int last = end;
        while (last > start && (text.charAt(last - 1) == ' ' || text.charAt(last - 1) == '\t')) {
            last--;
        }
        int index = start + 3;
        final int nameStart = index;
        while (index < last && (Character.isLetterOrDigit(text.charAt(index)) || text.charAt(index) == '_')) {
            index++;
        }
        if (index == nameStart || text.charAt(last - 1) != ']') {
            return false;
        }
        return index == last - 1 || text.charAt(index) == '(' && text.charAt(last - 2) == ')';
    }

    /**
     * Reports a number-sign comment that starts a line with the reserved attribute opener {@code #[} or {@code #![}.
     *
     * @param cx active lexer context at a number sign
     * @param end exclusive physical-line end
     * @return whether the line was reported
     */
    private boolean attribute(@NotNull final LexContext cx, final int end) {
        final int start = cx.tokenStart();
        if (!startsLine(cx.text(), start)) {
            return false;
        }
        final int open = start + 1;
        final int bracket = open < end && cx.text().charAt(open) == '!' ? open + 1 : open;
        if (bracket >= end || cx.text().charAt(bracket) != '[') {
            return false;
        }
        cx.report(Diagnostic.builder(XiniSyntaxCodes.RESERVED_ATTRIBUTE,
                        XiniSyntaxCodes.RESERVED_ATTRIBUTE.message())
                .primary(cx.unit().span(start, bracket + 1), null)
                .help("remove the line or write the comment as `# [...]`")
                .build());
        cx.flag(TokenFlags.MALFORMED);
        return true;
    }

    /**
     * Tells whether nothing but blanks, or a byte-order mark and blanks, precedes an offset on its line.
     *
     * @param text complete source text
     * @param offset offset of the first non-blank character to test
     * @return whether the offset starts the content of its line
     */
    private static boolean startsLine(@NotNull final String text, final int offset) {
        int before = offset;
        while (before > 0 && isBlank(text.charAt(before - 1))) {
            before--;
        }
        return before == 0 || text.charAt(before - 1) == '\n' || text.charAt(before - 1) == '\r'
                || before == 1 && text.charAt(0) == 0xFEFF;
    }

    /**
     * Reports whether a line start lies in the header of a library file.
     *
     * @param cx active lexer context at a line start
     * @return whether the file documentation and the file attributes may stand here
     */
    private boolean inLibraryHeader(@NotNull final LexContext cx) {
        return this.library && cx.mode() instanceof XiniMode.Line line && line.header();
    }

    /**
     * Ends the lexical header phase before its first content token.
     *
     * @param cx active lexer context
     */
    private void leaveHeader(@NotNull final LexContext cx) {
        if (cx.mode() instanceof XiniMode.Line line && line.header()) {
            cx.replace(new XiniMode.Line(false, line.cuts(), line.groups()));
        }
    }

    /**
     * Counts the conditional groups that are open on the lines of the file.
     *
     * @param cx active lexer context at a directive
     * @param kind keyword of the directive
     */
    private static void countGroup(@NotNull final LexContext cx, @NotNull final XiniKind kind) {
        if (!(cx.mode() instanceof XiniMode.Line line)) {
            return;
        }
        if (kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF) {
            cx.replace(new XiniMode.Line(line.header(), line.cuts(), line.groups() + 1));
        } else if (kind == XiniKind.KW_ENDIF && line.groups() > 0) {
            cx.replace(new XiniMode.Line(line.header(), line.cuts(), line.groups() - 1));
        }
    }

    /**
     * Scans one token in the restricted single-line condition language.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @param spaced whether a blank precedes this token
     * @return declaration of the consumed token
     */
    @NotNull
    private XiniKind condition(@NotNull final LexContext cx, final int current, final boolean spaced) {
        if (current == ';' || current == '#') {
            if (spaced) {
                return this.comment(cx, current);
            }
            return this.conditionError(cx, "a comment needs a blank before it");
        }
        if (current == '"') {
            if (cx.lookingAt("\"\"\"")) {
                return this.conditionError(cx, "a text block is not allowed in a condition");
            }
            this.string(cx, true);
            return XiniKind.STRING;
        }
        if (current == '\'') {
            if (cx.lookingAt("'''")) {
                return this.conditionError(cx, "a text block is not allowed in a condition");
            }
            this.rawString(cx, true);
            return XiniKind.RAW_STRING;
        }
        if (current == '/' && (cx.peek(1) == '/' || cx.peek(1) == '*')) {
            return this.conditionError(cx, "a comment on a directive line starts with `;` or `#` after a blank");
        }
        final XiniKind kind = this.scripts.conditionToken(cx);
        if (kind != null) {
            return kind;
        }
        final int codePoint = cx.peekCodePoint();
        this.trimmedRest(cx);
        if (codePoint <= 0x1F || codePoint == 0x7F || (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)) {
            cx.flag(TokenFlags.MALFORMED);
            return XiniKind.ERROR_TOKEN;
        }
        cx.error(XiniPreprocessSyntaxCodes.INVALID_CONDITION,
                XiniPreprocessSyntaxCodes.INVALID_CONDITION.message(
                        Arg.text("reason", "unexpected character " + (codePoint >= 0x21 && codePoint <= 0x7E
                                ? "`" + new String(Character.toChars(codePoint)) + "`" : "U+" + hex(codePoint)))),
                cx.tokenStart(), cx.tokenStart() + Character.charCount(codePoint));
        cx.flag(TokenFlags.MALFORMED);
        return XiniKind.ERROR_TOKEN;
    }

    /**
     * Retains the rest of an invalid condition line in one lexer-owned error token.
     *
     * @param cx active lexer context
     * @param reason fixed non-secret-bearing reason
     * @return error token declaration
     */
    @NotNull
    private XiniKind conditionError(@NotNull final LexContext cx, @NotNull final String reason) {
        final int first = cx.tokenStart();
        this.trimmedRest(cx);
        cx.error(XiniPreprocessSyntaxCodes.INVALID_CONDITION,
                XiniPreprocessSyntaxCodes.INVALID_CONDITION.message(
                        Arg.text("reason", reason)), first, first + 1);
        cx.flag(TokenFlags.MALFORMED);
        return XiniKind.ERROR_TOKEN;
    }

    /**
     * Scans one token after a directive keyword on the same physical line.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @param name directive keyword kind
     * @return argument, string, comment or stray-text declaration
     */
    @NotNull
    private XiniKind directive(@NotNull final LexContext cx, final int current, @NotNull final XiniKind name) {
        if (name == XiniKind.KW_REGION || name == XiniKind.KW_ENDREGION) {
            this.trimmedRest(cx);
            return XiniKind.DIRECTIVE_ARGUMENT;
        }
        if (current == ';' || current == '#') {
            return this.comment(cx, current);
        }
        if (current == '"') {
            this.string(cx, true);
            final int end = cx.offset();
            cx.eatWhile(NON_BLANK);
            return cx.offset() == end ? XiniKind.STRING : XiniKind.STRAY_TEXT;
        }
        if (current == '\'') {
            this.rawString(cx, true);
            final int end = cx.offset();
            cx.eatWhile(NON_BLANK);
            return cx.offset() == end ? XiniKind.RAW_STRING : XiniKind.STRAY_TEXT;
        }
        cx.eatWhile(NON_BLANK);
        return XiniKind.DIRECTIVE_ARGUMENT;
    }

    /**
     * Scans one key-position token.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return key text, punctuation, string, comment or stray text
     */
    @NotNull
    private XiniKind key(@NotNull final LexContext cx, final int current) {
        if (current == ';' || current == '#') {
            return this.comment(cx, current);
        }
        if (current == '"') {
            this.string(cx, true);
            return XiniKind.STRING;
        }
        if (current == '\'') {
            this.rawString(cx, true);
            return XiniKind.RAW_STRING;
        }
        final XiniKind punctuation = this.keyPunctuation(cx, current);
        if (punctuation != null) {
            return punctuation;
        }
        if (NAME_START.contains(cx.peekCodePoint())) {
            cx.advanceCodePoint();
            cx.eatWhile(NAME_PART);
            final XiniKind item = this.itemKeyword(cx);
            return item == null ? XiniKind.KEY_TEXT : item;
        }
        cx.advanceCodePoint();
        cx.eatWhile(KEY_STRAY);
        return XiniKind.STRAY_TEXT;
    }

    /**
     * Scans key punctuation and enters the frame selected by a delimiter.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return punctuation kind, or {@code null} when the character is not key punctuation
     */
    @Nullable
    private XiniKind keyPunctuation(@NotNull final LexContext cx, final int current) {
        final XiniKind simple = switch (current) {
            case '.' -> XiniKind.DOT;
            case '(' -> XiniKind.L_PAREN;
            case ')' -> XiniKind.R_PAREN;
            case ',' -> XiniKind.COMMA;
            default -> null;
        };
        if (simple != null) {
            cx.advance();
            return simple;
        }
        if (current == ':') {
            cx.advance();
            this.enterFromKey(cx, new XiniMode.Type(XiniMode.Type.Form.ANNOTATION));
            return XiniKind.COLON;
        }
        if (current == '=') {
            cx.advance();
            this.enterFromKey(cx, new XiniMode.Value());
            return XiniKind.EQUALS;
        }
        if (current == '[') {
            cx.advance();
            this.enterFromKey(cx, new XiniMode.SectionHeader(false));
            return XiniKind.L_BRACKET;
        }
        return null;
    }

    /**
     * Enters a delimiter-selected frame without replacing a base frame after a refused key push.
     *
     * @param cx active lexer context
     * @param mode frame selected by the delimiter
     */
    private void enterFromKey(@NotNull final LexContext cx, @NotNull final XiniMode mode) {
        if (cx.mode() instanceof XiniMode.Key) {
            cx.replace(mode);
        } else {
            cx.push(mode);
        }
    }

    /**
     * Recognizes a script-item keyword only when its complete head pattern follows.
     *
     * @param cx active context behind one key word
     * @return contextual item kind when its region was entered, otherwise {@code null}
     */
    @Nullable
    private XiniKind itemKeyword(@NotNull final LexContext cx) {
        final XiniKind candidate;
        if (cx.lexemeEquals("fn")) {
            candidate = this.matchesNamedItem(cx, '(') ? XiniKind.KW_FN : null;
        } else if (cx.lexemeEquals("check")) {
            candidate = this.matchesNamedItem(cx, '=') ? XiniKind.KW_CHECK : null;
        } else if (cx.lexemeEquals("script")) {
            if (!this.matchesScriptBlock(cx)) {
                return this.scriptWithoutBrace(cx);
            }
            candidate = XiniKind.KW_SCRIPT;
        } else if (cx.lexemeEquals("unit")) {
            return this.unitKeyword(cx);
        } else if (cx.lexemeEquals("pub")) {
            return this.pubKeyword(cx);
        } else {
            candidate = null;
        }
        if (candidate == null) {
            return null;
        }
        final XiniMode.Script frame = new XiniMode.Script(candidate == XiniKind.KW_SCRIPT
                ? XiniMode.Script.Region.ITEMS : XiniMode.Script.Region.HEAD, 0, indent(cx));
        this.enterFromKey(cx, frame);
        return cx.mode().equals(frame) ? candidate : null;
    }

    /**
     * Enters a script block whose opening brace is missing.
     *
     * @param cx active lexer context behind {@code script}
     * @return script keyword kind when nothing else stands on the line and a block follows, otherwise {@code null}
     */
    @Nullable
    private XiniKind scriptWithoutBrace(@NotNull final LexContext cx) {
        if (!(cx.mode() instanceof XiniMode.Key) || !this.standsAlone(cx)) {
            return null;
        }
        final XiniMode.Script head = new XiniMode.Script(XiniMode.Script.Region.ITEMS, 0, indent(cx));
        return MissingOpener.opens(cx, head.region(), head, this.unrecovered) ? XiniKind.KW_SCRIPT : null;
    }

    /**
     * Reports whether the current word is the only one on its line.
     *
     * @param cx active lexer context behind the word
     * @return whether only blanks stand beside it
     */
    private boolean standsAlone(@NotNull final LexContext cx) {
        final int mark = cx.offset();
        cx.eatWhile(BLANK);
        final int next = cx.peek();
        cx.reset(mark);
        return (next == '\n' || next == '\r') && startsLine(cx.text(), cx.tokenStart());
    }

    /**
     * Commits a recognized unit declaration and enters its type-head frame.
     *
     * @param cx active lexer context behind {@code unit}
     * @return unit keyword kind when the declaration pattern follows, otherwise {@code null}
     */
    @Nullable
    private XiniKind unitKeyword(@NotNull final LexContext cx) {
        if (!this.matchesUnitHead(cx)) {
            return null;
        }
        final XiniMode.Type frame = new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD);
        this.enterFromKey(cx, frame);
        return cx.mode().equals(frame) ? XiniKind.KW_UNIT : null;
    }

    /**
     * Recognizes {@code pub} only when a committed unit declaration follows directly.
     *
     * @param cx active lexer context behind {@code pub}
     * @return public keyword kind when the complete declaration pattern follows, otherwise {@code null}
     */
    @Nullable
    private XiniKind pubKeyword(@NotNull final LexContext cx) {
        if (!(cx.mode() instanceof XiniMode.Key)) {
            return null;
        }
        final int mark = cx.offset();
        boolean matches = cx.eatWhile(BLANK) > 0 && cx.lookingAt("unit");
        if (matches) {
            cx.advance(4);
            matches = !NAME_PART.contains(cx.peekCodePoint()) && this.matchesUnitHead(cx);
        }
        cx.reset(mark);
        return matches ? XiniKind.KW_PUB : null;
    }

    /**
     * Tests the name-shaped prefix and opening punctuation of a unit declaration.
     *
     * @param cx active lexer context behind {@code unit}
     * @return whether blanks, a key-shaped name and a colon or opening brace follow
     */
    private boolean matchesUnitHead(@NotNull final LexContext cx) {
        final int mark = cx.offset();
        boolean matches = cx.eatWhile(BLANK) > 0 && NAME_START.contains(cx.peekCodePoint());
        if (matches) {
            cx.advanceCodePoint();
            cx.eatWhile(NAME_PART);
            cx.eatWhile(BLANK);
            matches = cx.peek() == ':' || cx.peek() == '{';
        }
        cx.reset(mark);
        return matches;
    }

    /**
     * Tests a function or check head without retaining the consumed lookahead.
     *
     * @param cx active lexer context
     * @param punctuation required punctuation after the item name
     * @return whether blanks, an identifier, optional blanks and the punctuation follow
     */
    private boolean matchesNamedItem(@NotNull final LexContext cx, final char punctuation) {
        final int mark = cx.offset();
        final int blanks = cx.eatWhile(BLANK);
        boolean matches = blanks > 0 && TYPE_START.contains(cx.peekCodePoint());
        if (matches) {
            cx.advanceCodePoint();
            cx.eatWhile(TYPE_PART);
            cx.eatWhile(BLANK);
            matches = cx.peek() == punctuation && (punctuation != '=' || cx.peek(1) != '=');
        }
        cx.reset(mark);
        return matches;
    }

    /**
     * Tests optional blanks followed by the opening bracket of a script block.
     *
     * @param cx active lexer context
     * @return whether the block opener follows
     */
    private boolean matchesScriptBlock(@NotNull final LexContext cx) {
        final int mark = cx.offset();
        cx.eatWhile(BLANK);
        final boolean matches = cx.peek() == '{';
        cx.reset(mark);
        return matches;
    }

    /**
     * Scans one token inside an open section header.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return segment, punctuation, string or stray text
     */
    @NotNull
    private XiniKind openHeader(@NotNull final LexContext cx, final int current) {
        if (current == '"') {
            this.string(cx, true);
            return XiniKind.STRING;
        }
        if (current == '\'') {
            this.rawString(cx, true);
            return XiniKind.RAW_STRING;
        }
        if (current == '.') {
            cx.advance();
            return XiniKind.DOT;
        }
        if (current == '[') {
            cx.advance();
            return XiniKind.L_BRACKET;
        }
        if (current == ']') {
            cx.advance();
            cx.replace(new XiniMode.SectionHeader(true));
            return XiniKind.R_BRACKET;
        }
        if (NAME_START.contains(cx.peekCodePoint())) {
            cx.advanceCodePoint();
            cx.eatWhile(NAME_PART);
            return XiniKind.SECTION_TEXT;
        }
        cx.advanceCodePoint();
        cx.eatWhile(HEADER_STRAY);
        return XiniKind.STRAY_TEXT;
    }

    /**
     * Scans the comment or trimmed stray text after a closed section header.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return comment or stray-text declaration
     */
    @NotNull
    private XiniKind closedHeader(@NotNull final LexContext cx, final int current) {
        if (current == ';' || current == '#') {
            return this.comment(cx, current);
        }
        return this.trimmedRest(cx);
    }

    /**
     * Scans one token in an entry annotation or unit-declaration type head.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @param form grammatical form that owns the type region
     * @return type identifier, punctuation, comment or stray text
     */
    @NotNull
    private XiniKind type(@NotNull final LexContext cx,
                          final int current,
                          @NotNull final XiniMode.Type.Form form) {
        final boolean unitHead = form == XiniMode.Type.Form.UNIT_HEAD;
        if (current == '=') {
            cx.advance();
            if (!unitHead) {
                cx.replace(new XiniMode.Value());
            }
            return XiniKind.EQUALS;
        }
        if (unitHead && current == '{') {
            cx.advance();
            cx.replace(new XiniMode.Composite(1, indent(cx)));
            return XiniKind.L_BRACE;
        }
        if (current == ';' || current == '#') {
            return this.comment(cx, current);
        }
        if (current == ':' && cx.peek(1) == ':') {
            cx.advance(2);
            return XiniKind.COLON_COLON;
        }
        if (current == '-' && cx.peek(1) == '>') {
            cx.advance(2);
            return XiniKind.ARROW;
        }
        final XiniKind punctuation = switch (current) {
            case '<' -> XiniKind.LT;
            case '>' -> XiniKind.GT;
            case ',' -> XiniKind.COMMA;
            case '(' -> XiniKind.L_PAREN;
            case ')' -> XiniKind.R_PAREN;
            case '?' -> XiniKind.QUESTION;
            case '.' -> XiniKind.DOT;
            case ':' -> XiniKind.COLON;
            default -> null;
        };
        if (punctuation != null) {
            cx.advance();
            return punctuation;
        }
        if (TYPE_START.contains(cx.peekCodePoint())) {
            cx.advanceCodePoint();
            cx.eatWhile(TYPE_PART);
            return XiniKind.IDENT;
        }
        cx.advanceCodePoint();
        cx.eatWhile(unitHead ? UNIT_HEAD_STRAY : TYPE_STRAY);
        return XiniKind.STRAY_TEXT;
    }

    /**
     * Scans and commits the first value token.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @return committed value-form token
     */
    @NotNull
    private XiniKind value(@NotNull final LexContext cx, final int current) {
        final XiniKind kind;
        if (current == '$' && cx.peek(1) == '{') {
            cx.advance(2);
            final XiniMode.Script script = new XiniMode.Script(XiniMode.Script.Region.VALUE, 1, indent(cx));
            cx.push(script);
            if (cx.mode().equals(script)) {
                return XiniKind.SCRIPT_OPEN;
            }
            cx.flag(TokenFlags.MALFORMED);
            this.closeValue(cx);
            return XiniKind.ERROR_TOKEN;
        }
        if (current == '"') {
            if (cx.lookingAt("\"\"\"")) {
                this.textBlock(cx);
                kind = XiniKind.TEXT_BLOCK;
            } else {
                this.string(cx, true);
                kind = XiniKind.STRING;
            }
        } else if (current == '\'') {
            if (cx.lookingAt("'''")) {
                this.rawTextBlock(cx);
                kind = XiniKind.RAW_TEXT_BLOCK;
            } else {
                this.rawString(cx, true);
                kind = XiniKind.RAW_STRING;
            }
        } else if (current == '[' || current == '{') {
            cx.advance();
            cx.push(new XiniMode.Composite(1, indent(cx)));
            kind = current == '[' ? XiniKind.L_BRACKET : XiniKind.L_BRACE;
            if (cx.mode() instanceof XiniMode.Composite) {
                return kind;
            }
        } else if (current == '$' && cx.peek(1) == '"') {
            cx.advance();
            this.string(cx, false);
            cx.error(XiniValueSyntaxCodes.RESERVED_TEMPLATE_STRING,
                    XiniValueSyntaxCodes.RESERVED_TEMPLATE_STRING.message(), cx.tokenStart(), cx.tokenStart() + 2);
            cx.flag(TokenFlags.MALFORMED);
            kind = XiniKind.ERROR_TOKEN;
        } else {
            this.bareValue(cx);
            kind = XiniKind.BARE_VALUE;
        }
        this.closeValue(cx);
        return kind;
    }

    /**
     * Scans one token inside a list or map and updates counted nesting.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @param frame frame at token start
     * @return element, punctuation, string or comment declaration
     */
    @NotNull
    private XiniKind composite(@NotNull final LexContext cx, final int current,
                               @NotNull final XiniMode.Composite frame) {
        final int depth = frame.depth();
        if (current == '$' && cx.peek(1) == '{') {
            cx.advance(2);
            cx.error(XiniScriptSyntaxCodes.SCRIPT_OPENER_NOT_ALLOWED,
                    XiniScriptSyntaxCodes.SCRIPT_OPENER_NOT_ALLOWED.message(), cx.tokenStart(), cx.offset());
            cx.flag(TokenFlags.MALFORMED);
            final XiniMode.Script script = new XiniMode.Script(XiniMode.Script.Region.VALUE, 1, frame.indent());
            cx.push(script);
            return cx.mode().equals(script) ? XiniKind.SCRIPT_OPEN : XiniKind.ERROR_TOKEN;
        }
        if (current == '"') {
            if (cx.lookingAt("\"\"\"")) {
                this.textBlock(cx);
                return XiniKind.TEXT_BLOCK;
            }
            this.string(cx, true);
            return XiniKind.STRING;
        }
        if (current == '\'') {
            if (cx.lookingAt("'''")) {
                this.rawTextBlock(cx);
                return XiniKind.RAW_TEXT_BLOCK;
            }
            this.rawString(cx, true);
            return XiniKind.RAW_STRING;
        }
        if (current == ';' || current == '#') {
            final XiniKind comment = this.comment(cx, current);
            if (current == '#') {
                reportDirective(cx);
            }
            return comment;
        }
        if (current == ',') {
            cx.advance();
            return XiniKind.COMMA;
        }
        if (current == '=') {
            cx.advance();
            return XiniKind.EQUALS;
        }
        if (current == '[' || current == '{') {
            cx.advance();
            cx.replace(frame.withDepth(depth == Integer.MAX_VALUE ? Integer.MAX_VALUE : depth + 1));
            return current == '[' ? XiniKind.L_BRACKET : XiniKind.L_BRACE;
        }
        if (current == ']' || current == '}') {
            cx.advance();
            if (depth > 1) {
                cx.replace(frame.withDepth(depth - 1));
            } else {
                leaveAboveValue(cx);
            }
            return current == ']' ? XiniKind.R_BRACKET : XiniKind.R_BRACE;
        }
        if (this.docs && current == '/' && startsLine(cx.text(), cx.tokenStart())) {
            final XiniKind doc = this.docLine(cx, current);
            if (doc != null) {
                return doc;
            }
        }
        cx.eatWhile(ELEMENT_RUN);
        return XiniKind.BARE_VALUE;
    }

    /**
     * Reports a line between brackets or braces that starts with the name of a conditional directive.
     *
     * <p>Directives act on whole lines of the file, so such a line does not act and stays a comment. Accepting it would
     * keep what a condition was written to leave out. Any other directive name changes no line
     * that is read, so its line is a comment without a report.
     *
     * @param cx active lexer context behind a number-sign comment
     */
    private static void reportDirective(@NotNull final LexContext cx) {
        final String text = cx.text();
        final int index = DirectiveNames.recognize(text, cx.tokenStart(), cx.offset());
        if (!DirectiveNames.isConditional(index) || !startsLine(text, cx.tokenStart())) {
            return;
        }
        final String name = "#" + DirectiveNames.spelling(index);
        cx.report(Diagnostic.builder(XiniPreprocessSyntaxCodes.DIRECTIVE_IN_VALUE,
                        XiniPreprocessSyntaxCodes.DIRECTIVE_IN_VALUE.message(Arg.code("name", name)))
                .primary(cx.unit().span(cx.tokenStart(), cx.tokenStart() + name.length()), null)
                .help("move the directive outside the brackets, for example write the whole declaration "
                        + "in each branch; for a comment, put a blank behind the `#`")
                .build());
    }

    /**
     * Leaves the outermost composite according to the frame beneath it.
     *
     * @param cx active lexer context after the closing bracket
     */
    static void leaveAboveValue(@NotNull final LexContext cx) {
        final ModeStack modes = cx.modes();
        if (modes.isBase()) {
            cx.replace(new XiniMode.Line(false));
            return;
        }
        final LexMode below = modes.frames().get(modes.depth() - 2);
        if (below instanceof XiniMode.Value) {
            cx.pop();
            cx.replace(new XiniMode.Trailer(false));
        } else if (below instanceof XiniMode.Line) {
            cx.replace(new XiniMode.Trailer(false));
        } else {
            cx.pop();
        }
    }

    /**
     * Ends every open form at a line terminator, so that the next line is a line of the file.
     *
     * @param cx active lexer context after the line terminator
     */
    static void cut(@NotNull final LexContext cx) {
        cx.flag(XiniLexer.REGION_CUT);
        while (!cx.modes().isBase()) {
            cx.pop();
        }
        final int groups = cx.mode() instanceof final XiniMode.Line line ? line.groups() : 0;
        cx.replace(new XiniMode.Line(false, MissingCloser.cuts(cx) + 1, groups));
    }

    /**
     * Counts the blanks before the line that holds the current token.
     *
     * @param cx active lexer context
     * @return number of blanks at the start of the line
     */
    private static int indent(@NotNull final LexContext cx) {
        final String text = cx.text();
        int start = cx.tokenStart();
        while (start > cx.rangeStart() && text.charAt(start - 1) != '\n' && text.charAt(start - 1) != '\r') {
            start--;
        }
        int end = start;
        while (end < cx.tokenStart() && isBlank(text.charAt(end))) {
            end++;
        }
        return end - start;
    }

    /**
     * Scans the permitted comment or trimmed stray text after a closed value form.
     *
     * @param cx active lexer context
     * @param current first UTF-16 unit
     * @param spaced whether blank trivia follows the completed form
     * @return comment or stray-text declaration
     */
    @NotNull
    private XiniKind trailer(@NotNull final LexContext cx, final int current, final boolean spaced) {
        if (spaced && (current == ';' || current == '#')) {
            return this.comment(cx, current);
        }
        return this.trimmedRest(cx);
    }

    /**
     * Scans an escaped single-line string from its opening quote.
     *
     * @param cx active lexer context
     * @param reportUnclosed whether an unclosed form reports and flags {@code XINI1000}
     */
    private void string(@NotNull final LexContext cx, final boolean reportUnclosed) {
        final int opening = cx.offset();
        cx.advance();
        while (true) {
            cx.eatWhile(STRING_BODY);
            if (cx.eat('"') && !isEscaped(cx, cx.offset() - 1)) {
                return;
            }
            if (cx.atEnd() || cx.peek() == '\r' || cx.peek() == '\n') {
                if (reportUnclosed) {
                    cx.error(XiniValueSyntaxCodes.UNCLOSED_STRING, XiniValueSyntaxCodes.UNCLOSED_STRING.message(),
                            opening, opening + 1);
                    cx.flag(TokenFlags.UNTERMINATED);
                }
                return;
            }
        }
    }

    /**
     * Scans a raw single-line string from its opening quote.
     *
     * @param cx active lexer context
     * @param reportUnclosed whether an unclosed form reports and flags {@code XINI1007}
     */
    private void rawString(@NotNull final LexContext cx, final boolean reportUnclosed) {
        final int opening = cx.offset();
        cx.advance();
        cx.eatWhile(RAW_BODY);
        if (!cx.eat('\'') && reportUnclosed) {
            cx.error(XiniValueSyntaxCodes.UNCLOSED_RAW_STRING,
                    XiniValueSyntaxCodes.UNCLOSED_RAW_STRING.message(), opening, opening + 1);
            cx.flag(TokenFlags.UNTERMINATED);
        }
    }

    /**
     * Scans one triple-double-quoted text block, including all line terminators.
     *
     * @param cx active lexer context at the opening delimiter
     */
    private void textBlock(@NotNull final LexContext cx) {
        final int opening = cx.offset();
        blockOpener(cx, "\"\"\"");
        while (cx.eatThrough("\"\"\"")) {
            final int closing = cx.offset() - 3;
            if (!isEscaped(cx, closing)) {
                return;
            }
            cx.reset(closing + 1);
        }
        cx.error(XiniValueSyntaxCodes.UNCLOSED_TEXT_BLOCK,
                XiniValueSyntaxCodes.UNCLOSED_TEXT_BLOCK.message(), opening, opening + 3);
        cx.flag(TokenFlags.UNTERMINATED);
    }

    /**
     * Tests whether a delimiter character is preceded by an odd-length slash run.
     *
     * <p>The bulk scan reaches the delimiter with cancellation polling; the local walk preserves the escape-pair
     * rule without treating an even slash run as an escape.
     *
     * @param cx active lexer context after consuming the delimiter
     * @param delimiterStart UTF-16 offset of the delimiter's first unit
     * @return whether the delimiter starts with an escaped unit
     */
    private static boolean isEscaped(@NotNull final LexContext cx, final int delimiterStart) {
        final String text = cx.text();
        int slashes = 0;
        for (int index = delimiterStart - 1; index >= cx.tokenStart() && text.charAt(index) == '\\'; index--) {
            slashes++;
        }
        return slashes % 2 != 0;
    }

    /**
     * Scans one triple-single-quoted raw text block through its first closing delimiter.
     *
     * @param cx active lexer context at the opening delimiter
     */
    private void rawTextBlock(@NotNull final LexContext cx) {
        final int opening = cx.offset();
        blockOpener(cx, "'''");
        if (!cx.eatThrough("'''")) {
            cx.error(XiniValueSyntaxCodes.UNCLOSED_RAW_TEXT_BLOCK,
                    XiniValueSyntaxCodes.UNCLOSED_RAW_TEXT_BLOCK.message(), opening, opening + 3);
            cx.flag(TokenFlags.UNTERMINATED);
        }
    }

    /**
     * Consumes and validates a text-block opening delimiter without ending malformed blocks early.
     *
     * @param cx active lexer context
     * @param delimiter fixed three-unit delimiter
     */
    static void blockOpener(@NotNull final LexContext cx, @NotNull final String delimiter) {
        final int opening = cx.offset();
        cx.advance(3);
        final int bodyStart = cx.offset();
        cx.eatWhile(BLANK);
        final int next = cx.peek();
        cx.reset(bodyStart);
        if (next != -1 && next != '\r' && next != '\n') {
            cx.error(XiniValueSyntaxCodes.TEXT_BLOCK_OPENER,
                    XiniValueSyntaxCodes.TEXT_BLOCK_OPENER.message(Arg.code("delimiter", delimiter)),
                    opening, opening + 3);
            cx.flag(TokenFlags.MALFORMED);
        }
    }

    /**
     * Scans a bare value, cuts its first blank-prefixed inline comment and trims only XINI blanks.
     *
     * @param cx active lexer context
     */
    private void bareValue(@NotNull final LexContext cx) {
        cx.eatWhile(LINE_BODY);
        final String text = cx.text();
        int end = cx.offset();
        for (int index = cx.tokenStart() + 1; index < cx.offset(); index++) {
            final char candidate = text.charAt(index);
            if ((candidate == ';' || candidate == '#') && isBlank(text.charAt(index - 1))) {
                end = index;
                break;
            }
        }
        while (end - 1 > cx.tokenStart() && isBlank(text.charAt(end - 1))) {
            end--;
        }
        cx.reset(end);
    }

    /**
     * Replaces a completed value frame by its trailer when that frame is still active.
     *
     * @param cx active lexer context
     */
    private void closeValue(@NotNull final LexContext cx) {
        if (cx.mode() instanceof XiniMode.Value) {
            cx.replace(new XiniMode.Trailer(false));
        }
    }

    /**
     * Scans a comment through the physical line end.
     *
     * @param cx active lexer context
     * @param current comment starter
     * @return hash or semicolon comment declaration
     */
    @NotNull
    private XiniKind comment(@NotNull final LexContext cx, final int current) {
        cx.eatWhile(LINE_BODY);
        if (current == '#') {
            this.attribute(cx, cx.offset());
        }
        return current == '#' ? XiniKind.HASH_COMMENT : XiniKind.SEMI_COMMENT;
    }

    /**
     * Scans and trims the remainder of a physical line as stray text.
     *
     * @param cx active lexer context
     * @return stray-text declaration
     */
    @NotNull
    private XiniKind trimmedRest(@NotNull final LexContext cx) {
        cx.eatWhile(LINE_BODY);
        int end = cx.offset();
        while (end - 1 > cx.tokenStart() && isBlank(cx.text().charAt(end - 1))) {
            end--;
        }
        cx.reset(end);
        return XiniKind.STRAY_TEXT;
    }

    /**
     * Leaves every line-scoped frame while preserving a composite or ordinary line frame.
     *
     * @param cx active lexer context after a line terminator
     */
    private void leaveLine(@NotNull final LexContext cx) {
        while (isLineScoped(cx.mode())) {
            if (cx.modes().isBase()) {
                cx.replace(new XiniMode.Line(false));
                return;
            }
            cx.pop();
        }
    }

    /**
     * Tests the frames whose lifetime ends at a physical line terminator.
     *
     * @param mode active mode frame
     * @return whether the frame must be left
     */
    private static boolean isLineScoped(@NotNull final LexMode mode) {
        return mode instanceof XiniMode.Key || mode instanceof XiniMode.SectionHeader
                || mode instanceof XiniMode.Type || mode instanceof XiniMode.Value
                || mode instanceof XiniMode.Trailer || mode instanceof XiniMode.Directive
                || mode instanceof XiniMode.Condition;
    }

    /**
     * Reports forbidden controls and text-flow controls for the completed token.
     *
     * @param cx active lexer context after scanning
     * @param startMode frame active at the token start
     * @param kind declaration of the completed token
     */
    private void postCheck(@NotNull final LexContext cx, @NotNull final LexMode startMode,
                           @NotNull final XiniKind kind) {
        final String text = cx.text();
        for (int index = cx.tokenStart(); index < cx.offset(); index++) {
            final char unit = text.charAt(index);
            if (isForbiddenControl(unit)) {
                cx.error(XiniSyntaxCodes.CONTROL_CHARACTER,
                        XiniSyntaxCodes.CONTROL_CHARACTER.message(Arg.text("code", hex(unit))), index, index + 1);
                cx.flag(TokenFlags.MALFORMED);
                break;
            }
        }

        final String construct = textFlowConstruct(startMode, kind);
        if (construct != null) {
            final int position = TextChecks.findTextFlowControl(text, cx.tokenStart(), cx.offset());
            if (position >= 0) {
                final int codePoint = text.codePointAt(position);
                final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.TEXT_FLOW_CONTROL,
                                XiniSyntaxCodes.TEXT_FLOW_CONTROL.message(
                                        Arg.text("code", hex(codePoint)), Arg.text("construct", construct)))
                        .primary(cx.unit().span(position, position + Character.charCount(codePoint)), null)
                        .note("framework code: AN0105")
                        .build();
                cx.report(diagnostic);
                cx.flag(TokenFlags.MALFORMED);
            }
        }
        if (kind == XiniKind.STRING || kind == XiniKind.TEXT_BLOCK
                || (kind == XiniKind.ERROR_TOKEN && !(startMode instanceof XiniMode.Condition))) {
            this.checkConfigurationInterpolation(cx, kind == XiniKind.TEXT_BLOCK ? 3 : 1);
        } else if (kind == XiniKind.BARE_VALUE) {
            final int position = text.indexOf("${", cx.tokenStart() + 1, cx.offset());
            if (position >= 0) {
                cx.warning(XiniScriptSyntaxCodes.SCRIPT_OPENER_IN_TEXT,
                        XiniScriptSyntaxCodes.SCRIPT_OPENER_IN_TEXT.message(), position, position + 2);
            }
        }
    }

    /**
     * Reports the first interpolation opener in one escaped configuration string.
     *
     * @param cx active lexer context after scanning
     * @param openerLength one or three opening delimiter units
     */
    private void checkConfigurationInterpolation(@NotNull final LexContext cx, final int openerLength) {
        final String text = cx.text();
        int index = cx.tokenStart() + openerLength;
        while (index + 1 < cx.offset()) {
            if (text.charAt(index) == '\\') {
                if (text.charAt(index + 1) == '{') {
                    cx.error(XiniScriptSyntaxCodes.INTERPOLATION_OUTSIDE_SCRIPT,
                            XiniScriptSyntaxCodes.INTERPOLATION_OUTSIDE_SCRIPT.message(), index, index + 2);
                    cx.flag(TokenFlags.MALFORMED);
                    return;
                }
                index += 2;
            } else {
                index++;
            }
        }
    }

    /**
     * Flags an end-of-input token that closes a zero-depth head or line body.
     *
     * @param cx active lexer context after one script-bearing token
     */
    private void flagTextEnd(@NotNull final LexContext cx) {
        if (cx.mode() instanceof XiniMode.Script script
                && (script.region() == XiniMode.Script.Region.HEAD
                || script.region() == XiniMode.Script.Region.LINE_BODY)
                && script.depth() == 0 && cx.peek() == -1 && cx.offset() == cx.text().length()) {
            cx.flag(XiniLexer.REGION_END);
        }
    }

    /**
     * Leaves one auxiliary frame or restores a line frame for a foreign base stack.
     *
     * @param cx active lexer context
     */
    private void leaveFrame(@NotNull final LexContext cx) {
        if (cx.modes().isBase()) {
            cx.replace(new XiniMode.Line(false));
        } else {
            cx.pop();
        }
    }

    /**
     * Tests an ASCII digit represented as an integer sentinel or unit.
     *
     * @param character candidate unit
     * @return whether it lies between zero and nine
     */
    private static boolean isAsciiDigit(final int character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Selects the non-secret-bearing noun for a token subject to text-flow checks.
     *
     * @param startMode frame active at token start
     * @param kind completed token kind
     * @return fixed diagnostic noun, or {@code null} when parser context owns the check
     */
    @Nullable
    private static String textFlowConstruct(@NotNull final LexMode startMode, @NotNull final XiniKind kind) {
        if (kind == XiniKind.HASH_COMMENT || kind == XiniKind.SEMI_COMMENT
                || kind == XiniKind.DOC_LINE || kind == XiniKind.INNER_DOC_LINE) {
            return "a comment";
        }
        if (kind == XiniKind.ERROR_TOKEN && startMode instanceof XiniMode.Condition) {
            return "a directive";
        }
        if (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING || kind == XiniKind.TEXT_BLOCK
                || kind == XiniKind.RAW_TEXT_BLOCK || kind == XiniKind.ERROR_TOKEN) {
            return "a string";
        }
        if (kind == XiniKind.DIRECTIVE_ARGUMENT) {
            return "a directive";
        }
        if (kind == XiniKind.BARE_VALUE) {
            return "text";
        }
        if (kind == XiniKind.STRAY_TEXT && startMode instanceof XiniMode.Directive) {
            return "a directive";
        }
        if (kind == XiniKind.STRAY_TEXT
                && ((startMode instanceof XiniMode.SectionHeader header && header.closed())
                || startMode instanceof XiniMode.Type || startMode instanceof XiniMode.Trailer)) {
            return "text";
        }
        return null;
    }

    /**
     * Formats a code point as at least four upper-case hexadecimal digits.
     *
     * @param codePoint Unicode code point
     * @return digits without a {@code U+} prefix
     */
    @NotNull
    private static String hex(final int codePoint) {
        final String digits = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        return "0".repeat(Math.max(0, 4 - digits.length())) + digits;
    }

    /**
     * Tests the forbidden C0 and DEL set used at XINI level.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is forbidden
     */
    private static boolean isForbiddenControl(final char unit) {
        return unit <= 0x08 || unit == 0x0B || unit == 0x0C
                || (unit >= 0x0E && unit <= 0x1F) || unit == 0x7F;
    }

    /**
     * Tests the two XINI blank units without applying broader Unicode whitespace rules.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is U+0020 or U+0009
     */
    static boolean isBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }
}
