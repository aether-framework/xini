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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes the INI lexer against losslessness, mode, restart and independent classification oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLexerFuzzTest {

    /**
     * Maximum atoms decoded from one fuzz input.
     */
    private static final int MAX_ATOMS = 128;

    /**
     * Atom alphabet covering syntax, profiles, controls, surrogates and non-ASCII text.
     */
    private static final String[] ATOMS = {
            "a", "b", " ", "\t", "=", ":", "[", "]", ";", "#", "\"", "'", "\r", "\n",
            "\u001A", "\uFEFF", "\u000B", "\u000C", "\u00A0", "😀", "\uD800", "\uDC00",
            "\\", ".", "\u0000", "\u2028", "$", "{", "}", "\u0085", "%", "é"
    };

    /**
     * Token declarations that an unbounded INI-level run may return.
     */
    private static final Set<XiniKind> INI_KINDS = Set.copyOf(EnumSet.of(
            XiniKind.EOF, XiniKind.WHITESPACE, XiniKind.NEWLINE, XiniKind.BYTE_ORDER_MARK,
            XiniKind.EOF_CHARACTER, XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT, XiniKind.L_BRACKET,
            XiniKind.R_BRACKET, XiniKind.EQUALS, XiniKind.COLON, XiniKind.KEY_TEXT, XiniKind.SECTION_TEXT,
            XiniKind.BARE_VALUE, XiniKind.STRAY_TEXT));

    /**
     * Classpath directory holding committed replay seeds.
     */
    private static final String SEED_DIRECTORY = "XiniLexerFuzzTestInputs/iniLexerInvariants/";

    /**
     * Literal recipes for every committed replay seed.
     */
    private static final List<SeedCase> SEEDS = List.of(
            new SeedCase("empty", XiniProfile.INI_1, "", ""),
            new SeedCase("entry", XiniProfile.INI_1, "a = b\n",
                    "KEY_TEXT<a> WS< > EQUALS<=> WS< > BARE_VALUE<b> NL<\\u000A>"),
            new SeedCase("section-stray", XiniProfile.INI_1, "[a] ;b\n",
                    "L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> WS< > STRAY_TEXT<;b> NL<\\u000A>"),
            new SeedCase("unterminated-header", XiniProfile.INI_1, "[a",
                    "L_BRACKET<[> SECTION_TEXT<a>"),
            new SeedCase("crlf-then-cr", XiniProfile.INI_1, "a\r\nb\r",
                    "KEY_TEXT<a> NL<\\u000D\\u000A> KEY_TEXT<b> NL<\\u000D>"),
            new SeedCase("mark-and-eof-character", XiniProfile.INI_1, "\uFEFFa=b\u001A",
                    "BYTE_ORDER_MARK<\\uFEFF> KEY_TEXT<a> EQUALS<=> BARE_VALUE<b> EOF_CHARACTER<\\u001A>"),
            new SeedCase("surrogates", XiniProfile.INI_1, "😀=\uD800\n\uDC00",
                    "KEY_TEXT<\\uD83D\\uDE00> EQUALS<=> BARE_VALUE<\\uD800> NL<\\u000A> "
                            + "KEY_TEXT<\\uDC00>"),
            new SeedCase("brackets", XiniProfile.INI_1, "[]] ]a",
                    "L_BRACKET<[> SECTION_TEXT<]]> WS< > R_BRACKET<]> STRAY_TEXT<a>"),
            new SeedCase("windows-hash-key", XiniProfile.WINDOWS, "#a=b\u001A",
                    "KEY_TEXT<#a> EQUALS<=> BARE_VALUE<b> WS<\\u001A>"),
            new SeedCase("configparser-colon", XiniProfile.CONFIGPARSER, "a: b=a",
                    "KEY_TEXT<a> COLON<:> WS< > BARE_VALUE<b=a>"));

    @FuzzTest
    @DisplayName("the INI lexer invariants hold for every prefix of bounded arbitrary input")
    void iniLexerInvariants(@NotNull final byte[] data) {
        verifyDecoded(decode(data));
    }

    @Test
    @DisplayName("committed fuzz seeds decode to their named profiles and lexical shapes")
    void seedsDecodeToTheirShapes() {
        for (final SeedCase expected : SEEDS) {
            final Decoded decoded = decode(readSeed(expected.name()));
            final TokenBuffer tokens = LexerSupport.tokens(decoded.profile(), decoded.text());
            assertAll(expected.name(),
                    () -> assertThat(decoded.profile()).isSameAs(expected.profile()),
                    () -> assertThat(decoded.text()).isEqualTo(expected.text()),
                    () -> assertThat(LexerSupport.compact(tokens)).isEqualTo(expected.compact()));
            verifyDecoded(decoded);
        }
    }

    @Test
    @DisplayName("the unterminated-header seed retains its open header frame through end of input")
    void unterminatedHeaderSeedRetainsItsMode() {
        final Decoded decoded = decode(readSeed("unterminated-header"));
        final XiniLexer lexer = XiniLexer.ini(decoded.profile());
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(decoded.text()), XiniKind.VOCABULARY,
                lexer.lexer(), LexerSupport.options(decoded.profile()));

        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(XiniKind.L_BRACKET.kind()),
                () -> assertThat(stream.modes()).isEqualTo(ModeStack.of(new XiniMode.Line(false))));
        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(XiniKind.SECTION_TEXT.kind()),
                () -> assertThat(stream.modes()).isEqualTo(
                        ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.SectionHeader(false))));
        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(XiniKind.EOF.kind()),
                () -> assertThat(stream.modes()).isEqualTo(
                        ModeStack.of(new XiniMode.Line(false)).push(new XiniMode.SectionHeader(false))));
    }

    @Test
    @DisplayName("fixed random lines exercise every oracle without requiring the fuzzing engine")
    void randomLinesHoldTheOracles() {
        final Random random = new Random(20_261_012L);
        for (final XiniProfile profile : XiniProfile.values()) {
            for (int sample = 0; sample < 2_000; sample++) {
                final int atoms = random.nextInt(25);
                final byte[] data = new byte[atoms + 1];
                data[0] = profileSelector(profile);
                for (int index = 1; index < data.length; index++) {
                    data[index] = (byte) random.nextInt(ATOMS.length);
                }
                verifyDecoded(decode(data));
            }
        }
    }

    /**
     * Checks every UTF-16 prefix and the full-input restart and determinism properties.
     *
     * @param decoded bounded profile and text pair
     */
    private static void verifyDecoded(@NotNull final Decoded decoded) {
        final String text = decoded.text();
        for (int end = 0; end <= text.length(); end++) {
            verifyPrefix(decoded.profile(), text.substring(0, end), end == text.length());
        }
    }

    /**
     * Checks losslessness, boundaries, modes, diagnostics and optional full-input properties.
     *
     * @param profile selected loader profile
     * @param text complete prefix text
     * @param full whether this prefix is the complete decoded fuzz text
     */
    private static void verifyPrefix(@NotNull final XiniProfile profile,
                                     @NotNull final String text,
                                     final boolean full) {
        final XiniLexer lexer = XiniLexer.ini(profile);
        final TokenBuffer tokens = LexerSupport.tokens(profile, text);
        final StringBuilder rebuilt = new StringBuilder(text.length());
        int previousStart = -1;
        for (int index = 0; index < tokens.size(); index++) {
            final int start = tokens.start(index);
            assertThat(start).as(failure(profile, text, "strict starts")).isGreaterThan(previousStart);
            assertThat(isBetweenSurrogatePair(text, start))
                    .as(failure(profile, text, "surrogate boundary at " + start)).isFalse();
            rebuilt.append(tokens.text(index));
            previousStart = start;
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            assertThat(kind).as(failure(profile, text, "foreign kind")).isIn(INI_KINDS);
            assertThat(kind).as(failure(profile, text, "error token")).isNotSameAs(XiniKind.ERROR_TOKEN);
        }
        assertAll(
                () -> assertThat(tokens.start(0)).isZero(),
                () -> assertThat(tokens.start(tokens.size() - 1)).isEqualTo(text.length()),
                () -> assertThat(tokens.kind(tokens.size() - 1)).isSameAs(XiniKind.EOF.kind()),
                () -> assertThat(rebuilt.toString()).isEqualTo(text));

        verifyModes(profile, text, lexer);
        verifyDiagnostics(profile, text, tokens);
        if (profile == XiniProfile.INI_1) {
            verifyReferenceClassifier(text, tokens);
        }
        if (full) {
            verifyRestarts(profile, text, lexer, tokens);
            assertThat(LexerSupport.tokens(profile, text).dump())
                    .as(failure(profile, text, "determinism"))
                    .isEqualTo(tokens.dump());
        }
    }

    /**
     * Checks that the stream carries only the three INI frames with a depth of at most two.
     *
     * @param profile selected loader profile
     * @param text complete source text
     * @param lexer lexer under test
     */
    private static void verifyModes(@NotNull final XiniProfile profile,
                                    @NotNull final String text,
                                    @NotNull final XiniLexer lexer) {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY,
                lexer.lexer(), LexerSupport.options(profile));
        while (stream.advance()) {
            assertThat(stream.modes().depth()).as(failure(profile, text, "mode depth")).isLessThanOrEqualTo(2);
            assertThat(stream.modes().frames().getFirst())
                    .as(failure(profile, text, "base mode"))
                    .isEqualTo(new XiniMode.Line(false));
            if (stream.modes().depth() == 2) {
                assertThat(stream.modes().top()).as(failure(profile, text, "nested mode"))
                        .isIn(new XiniMode.SectionHeader(false), new XiniMode.SectionHeader(true),
                                new XiniMode.Value());
            }
        }
    }

    /**
     * Checks the exact final-U+001A warning condition and its stable code.
     *
     * @param profile selected loader profile
     * @param text complete source text
     * @param tokens completed token buffer
     */
    private static void verifyDiagnostics(@NotNull final XiniProfile profile,
                                          @NotNull final String text,
                                          @NotNull final TokenBuffer tokens) {
        final boolean expected = !profile.lexicalRules().isBlank(0x1A) && text.endsWith("\u001A");
        if (expected) {
            assertAll(
                    () -> assertThat(tokens.diagnostics()).hasSize(1),
                    () -> assertThat(tokens.diagnostics().getFirst().code())
                            .isSameAs(XiniSyntaxCodes.EOF_CHARACTER),
                    () -> assertThat(tokens.diagnostics().getFirst().anchorSpan().start())
                            .isEqualTo(text.length() - 1),
                    () -> assertThat(tokens.diagnostics().getFirst().anchorSpan().end())
                            .isEqualTo(text.length()));
        } else {
            assertThat(tokens.diagnostics()).as(failure(profile, text, "unexpected diagnostic")).isEmpty();
        }
    }

    /**
     * Checks each accepted restart stack against the corresponding suffix of the full run.
     *
     * @param profile selected loader profile
     * @param text complete source text
     * @param lexer lexer under test
     * @param full completed full token buffer
     */
    private static void verifyRestarts(@NotNull final XiniProfile profile,
                                       @NotNull final String text,
                                       @NotNull final XiniLexer lexer,
                                       @NotNull final TokenBuffer full) {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY,
                lexer.lexer(), LexerSupport.options(profile));
        int index = 0;
        while (stream.advance()) {
            if (!stream.kind().isEof() && stream.isRestartable()) {
                final TokenBuffer suffix = LexerSupport.tokens(profile, text, LexerSupport.options(profile)
                        .withRange(stream.start(), text.length())
                        .withInitialModes(stream.modes()));
                assertThat(suffix.size()).as(failure(profile, text, "restart size")).isEqualTo(full.size() - index);
                final int fullStart = index;
                for (int suffixIndex = 0; suffixIndex < suffix.size(); suffixIndex++) {
                    final int current = suffixIndex;
                    assertAll(
                            () -> assertThat(suffix.kind(current)).isSameAs(full.kind(fullStart + current)),
                            () -> assertThat(suffix.start(current)).isEqualTo(full.start(fullStart + current)));
                }
            }
            index++;
        }
    }

    /**
     * Compares every reference-profile physical line with an independent string classifier.
     *
     * @param text complete source text
     * @param tokens completed token buffer
     */
    private static void verifyReferenceClassifier(@NotNull final String text, @NotNull final TokenBuffer tokens) {
        int effectiveStart = text.startsWith("\uFEFF") ? 1 : 0;
        final int effectiveEnd = text.endsWith("\u001A") ? text.length() - 1 : text.length();
        if (effectiveStart > effectiveEnd) {
            effectiveStart = effectiveEnd;
        }
        int lineStart = effectiveStart;
        while (true) {
            int lineEnd = lineStart;
            while (lineEnd < effectiveEnd && text.charAt(lineEnd) != '\r' && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            final String line = text.substring(lineStart, lineEnd);
            final LineShape expected = classify(line);
            final LineShape actual = shape(tokens, lineStart, lineEnd);
            assertThat(actual).as(failure(XiniProfile.INI_1, text, "line " + lineStart)).isEqualTo(expected);
            if (lineEnd == effectiveEnd) {
                break;
            }
            final int terminator = text.charAt(lineEnd) == '\r' && lineEnd + 1 < effectiveEnd
                    && text.charAt(lineEnd + 1) == '\n' ? 2 : 1;
            lineStart = lineEnd + terminator;
        }
    }

    /**
     * Classifies one physical line with only string indexing and profile-blank trimming.
     *
     * @param line physical line without its terminator
     * @return independent expected shape
     */
    @NotNull
    private static LineShape classify(@NotNull final String line) {
        final String stripped = strip(line);
        if (stripped.isEmpty()) {
            return LineShape.EMPTY;
        }
        final char first = stripped.charAt(0);
        if (first == '#' || first == ';') {
            return new LineShape("", false, "", "", false, "", true);
        }
        if (first == '[') {
            final int last = stripped.lastIndexOf(']');
            if (last < 0) {
                return new LineShape("", false, "", strip(stripped.substring(1)), false, "", false);
            }
            return new LineShape("", false, "", strip(stripped.substring(1, last)), true,
                    strip(stripped.substring(last + 1)), false);
        }
        final int delimiter = stripped.indexOf('=');
        if (delimiter < 0) {
            return new LineShape(strip(stripped), false, "", "", false, "", false);
        }
        return new LineShape(strip(stripped.substring(0, delimiter)), true,
                strip(stripped.substring(delimiter + 1)), "", false, "", false);
    }

    /**
     * Extracts one physical line's semantic token shape while ignoring blanks and retained file marks.
     *
     * @param tokens complete token buffer
     * @param start inclusive physical-line content start
     * @param end exclusive physical-line content end
     * @return token-derived shape
     */
    @NotNull
    private static LineShape shape(@NotNull final TokenBuffer tokens, final int start, final int end) {
        String key = "";
        boolean delimiter = false;
        String value = "";
        String section = "";
        boolean closing = false;
        String stray = "";
        boolean comment = false;
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) < start || tokens.start(index) >= end) {
                continue;
            }
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            if (kind == XiniKind.KEY_TEXT) {
                key = tokens.text(index);
            } else if (kind == XiniKind.EQUALS) {
                delimiter = true;
            } else if (kind == XiniKind.BARE_VALUE) {
                value = tokens.text(index);
            } else if (kind == XiniKind.SECTION_TEXT) {
                section = tokens.text(index);
            } else if (kind == XiniKind.R_BRACKET) {
                closing = true;
            } else if (kind == XiniKind.STRAY_TEXT) {
                stray = tokens.text(index);
            } else if (kind == XiniKind.HASH_COMMENT || kind == XiniKind.SEMI_COMMENT) {
                comment = true;
            }
        }
        return new LineShape(key, delimiter, value, section, closing, stray, comment);
    }

    /**
     * Removes only U+0020 and U+0009 from both ends of one string.
     *
     * @param value value to trim
     * @return the selected middle substring
     */
    @NotNull
    private static String strip(@NotNull final String value) {
        int start = 0;
        while (start < value.length() && (value.charAt(start) == ' ' || value.charAt(start) == '\t')) {
            start++;
        }
        int end = value.length();
        while (end > start && (value.charAt(end - 1) == ' ' || value.charAt(end - 1) == '\t')) {
            end--;
        }
        return value.substring(start, end);
    }

    /**
     * Reports whether an offset would split a well-formed surrogate pair.
     *
     * @param text complete source text
     * @param offset token boundary candidate
     * @return {@code true} when a high surrogate immediately precedes a low surrogate at the offset
     */
    private static boolean isBetweenSurrogatePair(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && Character.isHighSurrogate(text.charAt(offset - 1))
                && Character.isLowSurrogate(text.charAt(offset));
    }

    /**
     * Encodes a profile with the selector byte understood by {@link #decode(byte[])}.
     *
     * @param profile profile to encode
     * @return zero for the reference profile, one for Windows or two for configparser
     */
    private static byte profileSelector(@NotNull final XiniProfile profile) {
        return switch (profile) {
            case INI_1 -> 0;
            case WINDOWS -> 1;
            case CONFIGPARSER -> 2;
        };
    }

    /**
     * Decodes one profile selector and at most 128 text atoms.
     *
     * @param data fuzzer-controlled bytes
     * @return bounded profile and text pair
     */
    @NotNull
    private static Decoded decode(@NotNull final byte[] data) {
        final XiniProfile profile = data.length == 0 ? XiniProfile.INI_1 : switch (Byte.toUnsignedInt(data[0]) % 3) {
            case 0 -> XiniProfile.INI_1;
            case 1 -> XiniProfile.WINDOWS;
            default -> XiniProfile.CONFIGPARSER;
        };
        final StringBuilder text = new StringBuilder();
        final int end = Math.min(data.length, MAX_ATOMS + 1);
        for (int index = 1; index < end; index++) {
            text.append(ATOMS[Byte.toUnsignedInt(data[index]) & 0x1F]);
        }
        return new Decoded(profile, text.toString());
    }

    /**
     * Reads one exact committed replay seed.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws AssertionError if the resource is absent or cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) {
        final String path = SEED_DIRECTORY + Objects.requireNonNull(name, "name");
        final InputStream resource = XiniLexerFuzzTest.class.getResourceAsStream(path);
        if (resource == null) {
            throw new AssertionError("missing fuzz seed: " + path);
        }
        try (resource) {
            return resource.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed: " + path, exception);
        }
    }

    /**
     * Escapes source text for a deterministic assertion description.
     *
     * @param profile selected profile
     * @param text complete source text
     * @param oracle oracle label
     * @return bounded failure description
     */
    @NotNull
    private static String failure(@NotNull final XiniProfile profile,
                                  @NotNull final String text,
                                  @NotNull final String oracle) {
        final StringBuilder escaped = new StringBuilder();
        final int end = Math.min(text.length(), 80);
        for (int index = 0; index < end; index++) {
            final char unit = text.charAt(index);
            if (unit >= 0x20 && unit <= 0x7E) {
                escaped.append(unit);
            } else {
                escaped.append(String.format(java.util.Locale.ROOT, "\\u%04X", (int) unit));
            }
        }
        if (end < text.length()) {
            escaped.append("...");
        }
        return oracle + " [" + profile.id() + ", " + escaped + "]";
    }

    /**
     * Holds a decoded bounded fuzz input.
     *
     * @param profile selected loader profile
     * @param text decoded source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decoded(@NotNull XiniProfile profile, @NotNull String text) {
    }

    /**
     * Holds one committed seed's literal decode and token expectation.
     *
     * @param name resource file name
     * @param profile expected loader profile
     * @param text expected decoded source text
     * @param compact expected compact token sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SeedCase(@NotNull String name,
                            @NotNull XiniProfile profile,
                            @NotNull String text,
                            @NotNull String compact) {
    }

    /**
     * Holds the independent classifier's observable shape for one physical line.
     *
     * @param key key text or empty
     * @param delimiter whether an equals delimiter exists
     * @param value value text or empty
     * @param section section text or empty
     * @param closing whether a closing bracket exists
     * @param stray stray text or empty
     * @param comment whether the line is a comment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LineShape(@NotNull String key,
                             boolean delimiter,
                             @NotNull String value,
                             @NotNull String section,
                             boolean closing,
                             @NotNull String stray,
                             boolean comment) {

        /**
         * Canonical shape of a blank physical line.
         */
        private static final LineShape EMPTY = new LineShape("", false, "", "", false, "", false);
    }
}
