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

package de.splatgames.aether.xini.syntax;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes each opt-in INI loader profile against structural and line-reader oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniProfileFuzzTest {

    /**
     * Bounded vocabulary used by committed seeds and fuzz bytes.
     */
    private static final List<String> ATOMS = List.of(
            "a", "b", "K", "k", " ", "\t", "=", ":", "\n", "\r", "\r\n", "#", ";", "[", "]",
            "[s]", "[S]", " ", "\u000B", "\u000C", "\u001A", "﻿", "é", "é",
            "\uD83D", "😀", "\"", "DEFAULT");

    /**
     * Blanks of the Windows profile, spelled out independently of the profile table.
     */
    private static final String WINDOWS_BLANKS = "\u0001\u0002\u0003\u0004\u0005\u0006\u0007\b\t\u000B\f\u000E"
            + "\u000F\u0010\u0011\u0012\u0013\u0014\u0015\u0016\u0017\u0018"
            + "\u0019\u001A\u001B\u001C\u001D\u001E\u001F ";

    /**
     * Maximum number of atoms materialized from one fuzz input.
     */
    private static final int MAX_ATOMS = 128;

    @FuzzTest
    @DisplayName("configparser profile parsing is total deterministic and agrees with a line reader")
    void configparserProfileIsTotalAndDeterministic(@NotNull final byte[] data) throws Exception {
        verify(XiniProfile.CONFIGPARSER, decode(data));
    }

    @FuzzTest
    @DisplayName("Windows profile parsing is total deterministic and agrees with a line reader")
    void windowsProfileIsTotalAndDeterministic(@NotNull final byte[] data) throws Exception {
        verify(XiniProfile.WINDOWS, decode(data));
    }

    @Test
    @DisplayName("configparser fuzz seeds decode to their named parser shapes")
    void configparserSeedsReachTheirShapes() throws IOException {
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "empty", "", "EOF");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "continuation",
                "k=a\n b", "VALUE_CONTINUATION");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "blank-and-comment",
                "k=a\n\n#a\n b", "HASH_COMMENT", "VALUE_CONTINUATION");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "empty-first-line",
                "k=\n a", "PLAIN_VALUE");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic",
                "header-like-continuation", "k=a\n [s]", "VALUE_CONTINUATION");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "duplicate-key-case",
                "[s]\nK=a\nk=b", "XINI1216");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "duplicate-section",
                "[s]\n[s]", "XINI1215");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "root-entry",
                "a=b", "XINI1217");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "default-section",
                "[DEFAULT]", "XINI1219");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "keyless-then-deeper",
                "[s]\nk\n a=b", "XINI0023");
        assertSeed(XiniProfile.CONFIGPARSER, "configparserProfileIsTotalAndDeterministic", "unicode-blank",
                "a= b", "WHITESPACE", "XINI1217");
    }

    @Test
    @DisplayName("Windows fuzz seeds decode to their named parser shapes")
    void windowsSeedsReachTheirShapes() throws IOException {
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "empty", "", "EOF");
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "hash-key",
                "#a=b", "KEY_TEXT@0..2 \"#a\"");
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "final-eof-character",
                "a=b\u001A", "WHITESPACE@3..4");
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "keyless",
                "[s]\nk", "ENTRY");
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "unclosed-header",
                "[a", "XINI0020");
        assertSeed(XiniProfile.WINDOWS, "windowsProfileIsTotalAndDeterministic", "no-continuation",
                "[s]\nk=a\n b", "ENTRY@8..10");
    }

    @Test
    @DisplayName("fixed random profile inputs hold every oracle outside the fuzzing engine")
    void randomLinesHoldTheOracles() throws Exception {
        final Random random = new Random(20_261_013L);
        for (final XiniProfile profile : List.of(XiniProfile.CONFIGPARSER, XiniProfile.WINDOWS)) {
            for (int sample = 0; sample < 2_000; sample++) {
                final byte[] data = new byte[random.nextInt(25)];
                random.nextBytes(data);
                verify(profile, decode(data));
            }
        }
    }

    /**
     * Runs every oracle on a generated text and every UTF-16 prefix of that text.
     *
     * <p>Prefixes deliberately include the unit between a surrogate pair and a final standalone carriage return, where
     * a parser must remain total and lossless while it has only partial input.
     *
     * @param profile selected loader profile
     * @param text bounded generated text
     */
    private static void verify(@NotNull final XiniProfile profile, @NotNull final String text) throws Exception {
        for (int prefixLength = 0; prefixLength <= text.length(); prefixLength++) {
            verifyPrefix(profile, text.substring(0, prefixLength));
        }
    }

    /**
     * Runs strict, lossless, deterministic, structural and independent reader checks on one complete prefix.
     *
     * @param profile selected loader profile
     * @param text generated text or one of its UTF-16 prefixes
     */
    private static void verifyPrefix(@NotNull final XiniProfile profile, @NotNull final String text) throws Exception {
        Invariants.lossless(input -> ParserSupport.parse(profile, input).tree()).check(text);
        Invariants.rangeConsistency(input -> ParserSupport.parse(profile, input).tree()).check(text);
        final XiniParse first = ParserSupport.parse(profile, text);
        final XiniParse second = ParserSupport.parse(profile, text);
        assertThat(ParserSupport.dump(first)).isEqualTo(ParserSupport.dump(second));
        assertThat(first.diagnostics()).isEqualTo(second.diagnostics());
        assertThat(first.diagnostics()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));

        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final Diagnostics diagnostics = Diagnostics.create();
        assertThat(ParserSupport.strict(profile, limits).parse(
                ParserSupport.unit(text), diagnostics, Cancellation.NONE).text()).isEqualTo(text);
        final Diagnostics shallowDiagnostics = Diagnostics.create();
        assertThat(ParserSupport.strict(profile, limits.withMaxModeDepth(1)).parse(
                ParserSupport.unit(text), shallowDiagnostics, Cancellation.NONE).text()).isEqualTo(text);

        verifyTree(first.tree().root(), profile);
        if (text.indexOf('\u001A') < 0 && text.indexOf('﻿') < 0) {
            assertThat(entries(first)).containsExactlyElementsOf(referenceEntries(profile, text));
            final String rootCode = profile == XiniProfile.CONFIGPARSER ? "XINI1217" : "XINI1222";
            final long rootReports = first.diagnostics().stream()
                    .filter(diagnostic -> diagnostic.code().id().equals(rootCode)).count();
            assertThat(rootReports).isEqualTo(referenceHasRootEntry(profile, text) ? 1L : 0L);
        }
        if (profile == XiniProfile.WINDOWS) {
            assertThat(first.diagnostics()).noneMatch(diagnostic -> {
                final String id = diagnostic.code().id();
                return id.equals("XINI0012") || id.equals("XINI0022") || id.equals("XINI0023")
                        || id.equals("XINI1215") || id.equals("XINI1216") || id.equals("XINI1217")
                        || id.equals("XINI1219");
            });
        }
    }

    /**
     * Verifies entry cardinality and continuation placement with an iterative walk.
     *
     * @param root file root
     * @param profile selected profile
     */
    private static void verifyTree(@NotNull final SyntaxNode root, @NotNull final XiniProfile profile) {
        final ArrayDeque<SyntaxNode> work = new ArrayDeque<>();
        work.add(root);
        while (!work.isEmpty()) {
            final SyntaxNode node = work.removeLast();
            int keys = 0;
            int delimiters = 0;
            int values = 0;
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    work.add(child);
                    if (child.kind().equals(XiniKind.PLAIN_VALUE.kind())) {
                        values++;
                    }
                    if (child.kind().equals(XiniKind.VALUE_CONTINUATION.kind())) {
                        assertThat(profile).isEqualTo(XiniProfile.CONFIGPARSER);
                        assertThat(node.kind()).isEqualTo(XiniKind.PLAIN_VALUE.kind());
                        assertThat(child.tokens()).allSatisfy(token -> assertThat(XiniKind.of(token.kind()))
                                .isIn(XiniKind.BARE_VALUE, XiniKind.ERROR_TOKEN));
                    }
                } else if (element instanceof SyntaxToken token) {
                    final XiniKind kind = XiniKind.of(token.kind());
                    if (kind == XiniKind.KEY_TEXT) {
                        keys++;
                    } else if (kind == XiniKind.EQUALS || kind == XiniKind.COLON) {
                        delimiters++;
                    }
                }
            }
            if (node.kind().equals(XiniKind.ENTRY.kind())) {
                assertThat(keys).isLessThanOrEqualTo(1);
                assertThat(delimiters).isLessThanOrEqualTo(1);
                assertThat(values).isLessThanOrEqualTo(1);
            }
        }
    }

    /**
     * Collects delimited tree entries in document order.
     *
     * @param parse completed parse
     * @return literal key/value rows
     */
    @NotNull
    private static List<EntryRow> entries(@NotNull final XiniParse parse) {
        final List<EntryRow> result = new ArrayList<>();
        final FileView file = new FileView(parse.tree().root());
        final SectionView root = file.rootSection();
        if (root != null) {
            appendEntries(root, result);
        }
        for (final SectionView section : file.sections()) {
            appendEntries(section, result);
        }
        return List.copyOf(result);
    }

    /**
     * Appends delimited entries from one section.
     *
     * @param section section view
     * @param result destination list
     */
    private static void appendEntries(@NotNull final SectionView section, @NotNull final List<EntryRow> result) {
        for (final EntryView entry : section.entries()) {
            if (entry.key() != null && entry.hasDelimiter()) {
                final PlainValueView value = entry.value() instanceof PlainValueView plain ? plain : null;
                result.add(new EntryRow(entry.key(), value == null ? "" : value.rawText()));
            }
        }
    }

    /**
     * Reads entries independently using only physical lines and literal profile tables.
     *
     * @param profile selected loader profile
     * @param text generated text
     * @return literal key/value rows
     */
    @NotNull
    private static List<EntryRow> referenceEntries(@NotNull final XiniProfile profile, @NotNull final String text) {
        final String blanks = profile == XiniProfile.CONFIGPARSER
                ? "\t\u000B\f\u001C\u001D\u001E\u001F \u0085        "
                        + "         　"
                : WINDOWS_BLANKS;
        final List<EntryRow> result = new ArrayList<>();
        int current = -1;
        int currentIndent = 0;
        int blankLines = 0;
        for (final String line : lines(text)) {
            final String stripped = trim(line, blanks);
            if (stripped.isEmpty()) {
                if (current >= 0) {
                    blankLines++;
                }
                continue;
            }
            if (stripped.charAt(0) == ';'
                    || (profile == XiniProfile.CONFIGPARSER && stripped.charAt(0) == '#')) {
                continue;
            }
            final int indent = firstNonBlank(line, blanks);
            if (profile == XiniProfile.CONFIGPARSER && current >= 0 && indent > currentIndent) {
                final EntryRow previous = result.get(current);
                result.set(current, new EntryRow(previous.key(), previous.value()
                        + "\n".repeat(1 + blankLines) + stripped));
                blankLines = 0;
                continue;
            }
            current = -1;
            blankLines = 0;
            if (stripped.charAt(0) == '[') {
                continue;
            }
            final int delimiter = delimiter(stripped, profile);
            if (delimiter <= 0) {
                continue;
            }
            final String key = trim(stripped.substring(0, delimiter), blanks);
            final String value = trim(stripped.substring(delimiter + 1), blanks);
            result.add(new EntryRow(key, value));
            current = result.size() - 1;
            currentIndent = indent;
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether the first meaningful line is not a section line.
     *
     * @param profile selected loader profile
     * @param text complete input
     * @return expected root-entry diagnostic state
     */
    private static boolean referenceHasRootEntry(@NotNull final XiniProfile profile, @NotNull final String text) {
        final boolean strict = profile == XiniProfile.CONFIGPARSER;
        final String blanks = !strict ? WINDOWS_BLANKS : "\t\u000B\f\u001C\u001D\u001E\u001F \u0085       "
                + "          　";
        for (final String line : lines(text)) {
            final String stripped = trim(line, blanks);
            if (!stripped.isEmpty() && stripped.charAt(0) != ';'
                    && !(strict && stripped.charAt(0) == '#')) {
                return stripped.charAt(0) != '[';
            }
        }
        return false;
    }

    /**
     * Returns the first configured delimiter.
     *
     * @param line trimmed line
     * @param profile selected profile
     * @return delimiter index, or {@code -1}
     */
    private static int delimiter(@NotNull final String line, @NotNull final XiniProfile profile) {
        final int equals = line.indexOf('=');
        if (profile == XiniProfile.WINDOWS) {
            return equals;
        }
        final int colon = line.indexOf(':');
        if (equals < 0) {
            return colon;
        }
        if (colon < 0) {
            return equals;
        }
        return Math.min(equals, colon);
    }

    /**
     * Splits LF, CRLF and lone CR without treating other Unicode characters as terminators.
     *
     * @param text complete input
     * @return physical lines without terminators
     */
    @NotNull
    private static List<String> lines(@NotNull final String text) {
        final List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit == '\n' || unit == '\r') {
                result.add(text.substring(start, index));
                if (unit == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
        }
        if (start < text.length()) {
            result.add(text.substring(start));
        }
        return result;
    }

    /**
     * Trims only the supplied profile blanks.
     *
     * @param text line or line fragment
     * @param blanks literal blank set
     * @return trimmed text
     */
    @NotNull
    private static String trim(@NotNull final String text, @NotNull final String blanks) {
        int start = 0;
        int end = text.length();
        while (start < end && blanks.indexOf(text.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && blanks.indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * Finds the indentation width in UTF-16 units.
     *
     * @param line physical line
     * @param blanks literal blank set
     * @return index of the first non-blank unit
     */
    private static int firstNonBlank(@NotNull final String line, @NotNull final String blanks) {
        int index = 0;
        while (index < line.length() && blanks.indexOf(line.charAt(index)) >= 0) {
            index++;
        }
        return index;
    }

    /**
     * Decodes at most 128 atom selectors without interpreting bytes as text.
     *
     * @param data arbitrary fuzz bytes
     * @return bounded generated input
     */
    @NotNull
    private static String decode(@NotNull final byte[] data) {
        final StringBuilder result = new StringBuilder();
        final int count = Math.min(data.length, MAX_ATOMS);
        for (int index = 0; index < count; index++) {
            result.append(ATOMS.get(Byte.toUnsignedInt(data[index]) % ATOMS.size()));
        }
        return result.toString();
    }

    /**
     * Decodes one committed seed and checks the parser shape its name promises.
     *
     * @param profile profile used to parse the decoded text
     * @param method fuzz target resource directory
     * @param name seed file name
     * @param expectedText literal decoded text
     * @param expectedFragments literal dump or diagnostic fragments
     * @throws IOException if the seed resource cannot be read
     */
    private static void assertSeed(@NotNull final XiniProfile profile,
                                   @NotNull final String method,
                                   @NotNull final String name,
                                   @NotNull final String expectedText,
                                   @NotNull final String... expectedFragments) throws IOException {
        final String resource = "XiniProfileFuzzTestInputs/" + method + "/" + name;
        final InputStream stream = XiniProfileFuzzTest.class.getResourceAsStream(resource);
        final byte[] data;
        try (InputStream input = Objects.requireNonNull(stream, resource)) {
            data = input.readAllBytes();
        }
        final String text = decode(data);
        final XiniParse parse = ParserSupport.parse(profile, text);
        final String description = ParserSupport.dump(parse) + '\n' + String.join("\n", ParserSupport.codes(parse));

        assertThat(text).isEqualTo(expectedText);
        assertThat(description).contains(expectedFragments);
    }

    /**
     * Holds one independently read entry.
     *
     * @param key trimmed key
     * @param value joined value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EntryRow(@NotNull String key, @NotNull String value) {
    }
}
