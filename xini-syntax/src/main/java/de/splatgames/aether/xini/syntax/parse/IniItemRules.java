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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.ExpectedTexts;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Objects;

/**
 * Implements the line-oriented INI item grammar over one event parser.
 *
 * <p>Every continuing loop consumes at least one significant token. Recovery uses the line-start token flag because a
 * token kind alone cannot distinguish an item from malformed text remaining on the preceding line. Profile-specific
 * name maps are lookup-only and therefore do not affect deterministic diagnostic order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniItemRules extends ParserBase<XiniKind> {

    /**
     * Maximum name units retained in a diagnostic argument.
     */
    private static final int NAME_EXCERPT_LIMIT = 60;

    /**
     * Profile controlling lexical and structural INI rules.
     */
    @NotNull
    private final XiniProfile profile;

    /**
     * Whether deeper-indented lines can continue a delimited entry.
     */
    private final boolean continuation;

    /**
     * Whether configparser structure diagnostics are active.
     */
    private final boolean strict;

    /**
     * Whether only the first section of a name counts and entries above all sections are ignored.
     */
    private final boolean ignoresRepeated;

    /**
     * First raw token index for each section identity, present unless repeated sections are one section.
     */
    @Nullable
    private final HashMap<String, Integer> sections;

    /**
     * Span of the first header without a name, recorded only where a repeated section is ignored.
     */
    @Nullable
    private Span firstUnnamed;

    /**
     * First raw token index for each key identity in the current named section.
     */
    @Nullable
    private HashMap<String, Integer> keys;

    /**
     * Raw token index of the current strict section name, or {@code -1} when no name is retained.
     */
    private int sectionNameIndex;

    /**
     * Whether delimited keys belong to a named section whose duplicates are checked.
     */
    private boolean keysChecked;

    /**
     * Creates item rules over the same parser as their enclosing grammar.
     *
     * @param parser parser to drive
     * @param profile INI loader profile
     * @throws NullPointerException if {@code parser} or {@code profile} is {@code null}
     */
    IniItemRules(@NotNull final Parser parser, @NotNull final XiniProfile profile) {
        super(parser, XiniKind.KINDS);
        this.profile = Objects.requireNonNull(profile, "profile");
        this.continuation = this.profile.lexicalRules().continuation();
        this.strict = switch (this.profile) {
            case INI_1, WINDOWS -> false;
            case CONFIGPARSER -> true;
        };
        this.ignoresRepeated = switch (this.profile) {
            case INI_1, CONFIGPARSER -> false;
            case WINDOWS -> true;
        };
        this.sections = this.strict || this.ignoresRepeated ? new HashMap<>() : null;
        this.firstUnnamed = null;
        this.keys = null;
        this.sectionNameIndex = -1;
        this.keysChecked = false;
    }

    /**
     * Parses root entries followed by zero or more sections.
     */
    void file() {
        final Marker root = this.open();
        final int rootStart = this.parser().position();
        if (!this.atEof() && !this.at(XiniKind.L_BRACKET) && this.current() != XiniKind.ERROR_TOKEN) {
            if (this.strict) {
                this.report(XiniPathSyntaxCodes.ENTRY_BEFORE_SECTION,
                        XiniPathSyntaxCodes.ENTRY_BEFORE_SECTION.message(), this.currentSpan());
            } else if (this.ignoresRepeated) {
                this.report(XiniPathSyntaxCodes.IGNORED_LEADING_ENTRIES,
                        XiniPathSyntaxCodes.IGNORED_LEADING_ENTRIES.message(), this.currentSpan());
            }
        }
        while (!this.atEof() && !this.at(XiniKind.L_BRACKET)) {
            final int before = this.parser().position();
            this.item();
            this.parser().requireAdvanced(before);
        }
        if (this.parser().position() == rootStart) {
            root.abandon();
        } else {
            this.complete(root, XiniKind.ROOT_SECTION);
        }
        while (!this.atEof()) {
            final int before = this.parser().position();
            this.section();
            this.parser().requireAdvanced(before);
        }
    }

    /**
     * Parses one section header and all following entries before the next header.
     */
    private void section() {
        final Marker section = this.open();
        final Marker header = this.open();
        final Span opening = this.currentSpan();
        this.bump();
        boolean named = false;
        int nameIndex = -1;
        if (this.sameLine() && this.at(XiniKind.SECTION_TEXT)) {
            nameIndex = this.parser().currentIndex();
            this.checkSection(nameIndex);
            this.bump();
            named = true;
        }
        if (this.sameLine() && this.at(XiniKind.R_BRACKET)) {
            final Span closing = this.currentSpan();
            this.bump();
            if (!named) {
                this.checkUnnamed(Span.of(opening.unit(), opening.start(), closing.end()));
            }
            if (this.sameLine() && this.at(XiniKind.STRAY_TEXT)) {
                this.strayText();
            }
        } else if (!(this.sameLine() && this.at(XiniKind.ERROR_TOKEN))) {
            this.report(XiniSyntaxCodes.UNCLOSED_SECTION_HEADER,
                    XiniSyntaxCodes.UNCLOSED_SECTION_HEADER.message(), opening);
            if (!named && this.ignoresRepeated && this.firstUnnamed == null) {
                this.firstUnnamed = opening;
            }
        }
        this.restOfLine();
        this.complete(header, XiniKind.SECTION_HEADER);
        this.keysChecked = this.strict && named;
        this.sectionNameIndex = this.keysChecked ? nameIndex : -1;
        this.keys = null;
        while (!this.atEof() && !this.at(XiniKind.L_BRACKET)) {
            final int before = this.parser().position();
            this.item();
            this.parser().requireAdvanced(before);
        }
        this.complete(section, XiniKind.SECTION);
    }

    /**
     * Records one section identity before its name token is consumed.
     *
     * @param nameIndex raw index of the section-name token
     */
    private void checkSection(final int nameIndex) {
        final HashMap<String, Integer> knownSections = this.sections;
        if (knownSections == null) {
            return;
        }
        final String text = this.parser().tokens().text(nameIndex);
        final String identity = this.profile.sectionIdentity(text);
        final Integer first = knownSections.putIfAbsent(identity, nameIndex);
        final Span nameSpan = this.currentSpan();
        if (this.ignoresRepeated) {
            if (first != null) {
                this.reportDuplicate(XiniPathSyntaxCodes.REPEATED_SECTION,
                        XiniPathSyntaxCodes.REPEATED_SECTION.message(Arg.code("name", cut(text))),
                        nameSpan, first);
            }
            return;
        }
        if (first != null) {
            this.reportDuplicate(XiniPathSyntaxCodes.DUPLICATE_SECTION,
                    XiniPathSyntaxCodes.DUPLICATE_SECTION.message(Arg.code("name", cut(text))),
                    nameSpan, first);
        } else if (identity.equals("DEFAULT")) {
            this.report(XiniPathSyntaxCodes.DEFAULT_SECTION,
                    XiniPathSyntaxCodes.DEFAULT_SECTION.message(), nameSpan);
        }
    }

    /**
     * Checks a closed header without a name.
     *
     * <p>A repeated one is reported as such alone, because it no longer selects the root section. An unclosed header
     * counts as the first one too, but its missing bracket is the only thing reported about it.
     *
     * @param header span of the header with both brackets
     */
    private void checkUnnamed(@NotNull final Span header) {
        if (this.ignoresRepeated) {
            final Span first = this.firstUnnamed;
            if (first != null) {
                this.reportDuplicate(XiniPathSyntaxCodes.REPEATED_SECTION,
                        XiniPathSyntaxCodes.REPEATED_SECTION.message(Arg.code("name", "[]")), header, first);
                return;
            }
            this.firstUnnamed = header;
        }
        this.report(XiniPathSyntaxCodes.EMPTY_SECTION_NAME,
                XiniPathSyntaxCodes.EMPTY_SECTION_NAME.message(), header);
    }

    /**
     * Parses the text behind a closed header.
     *
     * <p>Ignored text is an ordinary part of the header. A null character in it is never ignored, because a reader that
     * ends its text there sees another line.
     */
    private void strayText() {
        final Span stray = this.currentSpan();
        if (this.ignoresRepeated && this.parser().tokens().text(this.parser().currentIndex()).indexOf('\0') < 0) {
            this.report(XiniPathSyntaxCodes.IGNORED_HEADER_TEXT,
                    XiniPathSyntaxCodes.IGNORED_HEADER_TEXT.message(), stray);
            this.bump();
            return;
        }
        final Marker error = this.open();
        this.report(XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER,
                XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER.message(), stray);
        this.bump();
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses one entry or one recovered line.
     */
    private void item() {
        if (this.at(XiniKind.KEY_TEXT)) {
            this.keyEntry();
        } else if (this.atDelimiter()) {
            this.emptyKeyEntry();
        } else {
            final Marker error = this.open();
            if (!this.at(XiniKind.ERROR_TOKEN)) {
                this.reportExpected("a section, an entry or a comment");
            }
            this.bump();
            while (this.sameLine()) {
                this.bump();
            }
            this.complete(error, XiniKind.ERROR);
        }
    }

    /**
     * Parses an entry that begins with a key token.
     */
    private void keyEntry() {
        final Marker entry = this.open();
        final int keyIndex = this.parser().currentIndex();
        final Span keySpan = this.currentSpan();
        final int indent = this.continuation ? this.indentOf(keyIndex) : 0;
        this.bump();
        if (this.sameLine() && this.atDelimiter()) {
            if (this.keysChecked) {
                this.checkKey(keyIndex, keySpan);
            }
            this.bump();
            this.value(indent, this.continuation);
            this.restOfLine();
            this.complete(entry, XiniKind.ENTRY);
            return;
        }
        switch (this.profile) {
            case INI_1 -> {
                if (!(this.sameLine() && this.at(XiniKind.ERROR_TOKEN))) {
                    final String key = excerpt(this.parser().tokens().text(keyIndex));
                    this.report(XiniSyntaxCodes.KEY_WITHOUT_VALUE,
                            XiniSyntaxCodes.KEY_WITHOUT_VALUE.message(Arg.code("key", key)), keySpan);
                }
                this.restOfLine();
                this.complete(entry, XiniKind.ENTRY);
            }
            case WINDOWS -> {
                this.restOfLine();
                this.complete(entry, XiniKind.ENTRY);
            }
            case CONFIGPARSER -> {
                if (!(this.sameLine() && this.at(XiniKind.ERROR_TOKEN))) {
                    final String key = excerpt(this.parser().tokens().text(keyIndex));
                    this.report(XiniSyntaxCodes.MISSING_DELIMITER,
                            XiniSyntaxCodes.MISSING_DELIMITER.message(Arg.code("key", key)), keySpan);
                }
                while (this.sameLine()) {
                    this.bump();
                }
                this.complete(entry, XiniKind.ERROR);
            }
        }
    }

    /**
     * Checks a delimited key against keys already seen in the current named section.
     *
     * @param keyIndex raw index of the key token
     * @param keySpan exact span of the key token
     */
    private void checkKey(final int keyIndex, @NotNull final Span keySpan) {
        final String identity = this.profile.keyIdentity(this.parser().tokens().text(keyIndex));
        if (this.keys == null) {
            this.keys = new HashMap<>();
        }
        final Integer first = this.keys.putIfAbsent(identity, keyIndex);
        if (first != null) {
            final String name = this.sectionNameIndex < 0 ? "" : this.parser().tokens().text(this.sectionNameIndex);
            this.reportDuplicate(XiniPathSyntaxCodes.DUPLICATE_KEY,
                    XiniPathSyntaxCodes.DUPLICATE_KEY.message(
                            Arg.code("key", cut(identity)), Arg.code("name", cut(name))),
                    keySpan, first);
        }
    }

    /**
     * Reports a duplicate with the first definition as a supporting label.
     *
     * @param code duplicate declaration code
     * @param message bound duplicate message
     * @param currentSpan span of the later declaration
     * @param firstIndex raw token index of the first declaration
     */
    private void reportDuplicate(@NotNull final XiniPathSyntaxCodes code,
                                 @NotNull final de.splatgames.aether.nodes.diagnostic.message.Message message,
                                 @NotNull final Span currentSpan,
                                 final int firstIndex) {
        final TokenInput tokens = this.parser().tokens();
        this.reportDuplicate(code, message, currentSpan, Span.of(
                currentSpan.unit(), tokens.start(firstIndex), tokens.end(firstIndex)));
    }

    /**
     * Reports a duplicate with the span of the first definition as a supporting label.
     *
     * @param code duplicate declaration code
     * @param message bound duplicate message
     * @param currentSpan span of the later declaration
     * @param firstSpan span of the first declaration
     */
    private void reportDuplicate(@NotNull final XiniPathSyntaxCodes code,
                                 @NotNull final de.splatgames.aether.nodes.diagnostic.message.Message message,
                                 @NotNull final Span currentSpan,
                                 @NotNull final Span firstSpan) {
        final Diagnostic diagnostic = Diagnostic.builder(code, message)
                .label(Label.primary(currentSpan))
                .label(Label.secondary(firstSpan, "first defined here"))
                .build();
        this.parser().report(diagnostic);
    }

    /**
     * Parses an entry whose delimiter is the first significant token on its line.
     */
    private void emptyKeyEntry() {
        final Marker entry = this.open();
        final Span delimiter = this.currentSpan();
        final String delimiterText = this.at(XiniKind.COLON) ? ":" : "=";
        this.report(XiniSyntaxCodes.EMPTY_KEY,
                XiniSyntaxCodes.EMPTY_KEY.message(Arg.code("delimiter", delimiterText)), delimiter);
        this.bump();
        this.value(0, false);
        this.restOfLine();
        this.complete(entry, XiniKind.ENTRY);
    }

    /**
     * Wraps an optional first-line value and every qualifying continuation line.
     *
     * @param indent indentation of the entry's key token in UTF-16 units
     * @param allowContinuation whether this entry shape accepts continuation lines
     */
    private void value(final int indent, final boolean allowContinuation) {
        Marker value = null;
        if (this.sameLine() && this.at(XiniKind.BARE_VALUE)) {
            value = this.open();
            this.bump();
        }
        if (allowContinuation) {
            while (!this.atEof() && this.lineStart()
                    && this.indentOf(this.parser().currentIndex()) > indent) {
                if (value == null) {
                    value = this.open();
                }
                final Marker line = this.open();
                do {
                    final XiniKind current = this.current();
                    if (current == XiniKind.ERROR_TOKEN) {
                        this.bump();
                    } else {
                        this.parser().bumpRemap(XiniKind.BARE_VALUE.kind());
                    }
                } while (this.sameLine());
                this.complete(line, XiniKind.VALUE_CONTINUATION);
            }
        }
        if (value != null) {
            this.complete(value, XiniKind.PLAIN_VALUE);
        }
    }

    /**
     * Returns the length of the whitespace token immediately before a line's first significant token.
     *
     * @param rawIndex raw index of the first significant token
     * @return indentation in UTF-16 units, or zero when no whitespace token precedes it
     */
    private int indentOf(final int rawIndex) {
        if (rawIndex <= 0) {
            return 0;
        }
        final TokenInput tokens = this.parser().tokens();
        final int whitespace = rawIndex - 1;
        return tokens.kind(whitespace).equals(XiniKind.WHITESPACE.kind())
                ? tokens.end(whitespace) - tokens.start(whitespace) : 0;
    }

    /**
     * Consumes malformed significant tokens through the end of the current line into one error node.
     */
    private void restOfLine() {
        if (!this.sameLine()) {
            return;
        }
        final Marker error = this.open();
        if (!this.at(XiniKind.ERROR_TOKEN)) {
            this.reportExpected("the end of the line");
        }
        do {
            this.bump();
        } while (this.sameLine());
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports the grammar-specific unexpected-token diagnostic without quoting source text.
     *
     * @param expected description of the expected construct
     */
    private void reportExpected(@NotNull final String expected) {
        final Span span = this.currentSpan();
        this.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                ExpectedTexts.expected(XiniSyntaxCodes.EXPECTED_TOKEN, expected,
                        this.parser().current().display()), span);
    }

    /**
     * Tests whether the cursor remains on the current physical line.
     *
     * @return {@code true} for a non-EOF token without the line-start flag
     */
    private boolean sameLine() {
        return !this.atEof() && !this.lineStart();
    }

    /**
     * Tests whether the current token begins a physical line.
     *
     * @return {@code true} when the lexer marked the token as a line start
     */
    private boolean lineStart() {
        return (this.parser().currentFlags() & TokenFlags.AT_LINE_START) != 0;
    }

    /**
     * Tests the two INI entry delimiters.
     *
     * @return {@code true} for equals or colon
     */
    private boolean atDelimiter() {
        return this.at(XiniKind.EQUALS) || this.at(XiniKind.COLON);
    }

    /**
     * Bounds arbitrary name text before it becomes a diagnostic message argument.
     *
     * @param name complete section or key name
     * @return at most 60 UTF-16 units with a surrogate-safe {@code ...} suffix when cut
     */
    @NotNull
    private static String cut(@NotNull final String name) {
        if (name.length() <= NAME_EXCERPT_LIMIT) {
            return name;
        }
        int end = NAME_EXCERPT_LIMIT;
        if (Character.isHighSurrogate(name.charAt(end - 1)) && Character.isLowSurrogate(name.charAt(end))) {
            end--;
        }
        return name.substring(0, end) + "...";
    }

    /**
     * Bounds the key-shaped prefix used by existing missing-delimiter diagnostics.
     *
     * @param key complete token text from an undelimited entry
     * @return the name before an active-profile blank or colon, capped by {@link #cut(String)}
     */
    @NotNull
    private String excerpt(@NotNull final String key) {
        int separator = key.length();
        for (int index = 0; index < key.length(); index++) {
            final char unit = key.charAt(index);
            if (unit == ':' || this.profile.lexicalRules().isBlank(unit)) {
                separator = index;
                break;
            }
        }
        return cut(key.substring(0, separator));
    }
}
