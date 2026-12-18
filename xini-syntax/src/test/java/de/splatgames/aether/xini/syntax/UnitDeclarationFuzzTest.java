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
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes unit declarations against lexical, parser and typed-view invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitDeclarationFuzzTest {

    /**
     * Maximum atoms decoded from one fuzz input.
     */
    private static final int MAX_ATOMS = 96;

    /**
     * Independent declaration-focused fuzz alphabet.
     */
    private static final String[] ATOMS = {
            "unit", "unit ", "pub ", "pub", "T", " ", "\t", "{", "}", ":", "=", ",", "\n", "\r\n",
            "t", "1", "20t", "[", "]", ";", "#", "\"", "'", "${", "fn ", "(", ")", "secret ",
            "long", "<", ">", "?", "::", ".", "x", "-", "é", "\uD800", "\u0001", Character.toString(0x202E), "check ",
            "script ", "#if", "#include", "'''", "\"\"\"", "%", "2", "unit T {", "unit T: long {",
            "pub unit T {", " t = 1,", "}\n", "[a]\n", "k = 1\n", "\\{", "//", "/*"
    };

    /**
     * Classpath directory holding committed replay seeds.
     */
    private static final String SEED_DIRECTORY =
            "de/splatgames/aether/xini/syntax/UnitDeclarationFuzzTestInputs/";

    /**
     * Literal decoded text of every committed replay seed.
     */
    private static final List<SeedCase> SEEDS = List.of(
            new SeedCase("empty", ""),
            new SeedCase("one-line", "unit T {t = 1}"),
            new SeedCase("pub-with-base-type", "pub unit T: long {t = 1}"),
            new SeedCase("multi-line", "unit T {\n t = 1,\nt = 20t\n}"),
            new SeedCase("unclosed", "unit T { t = 1,"),
            new SeedCase("equals-in-head", "unit T: long = 1"),
            new SeedCase("stray-before-brace", "unit T: %{}"),
            new SeedCase("bad-unit-name", "unit 2x {t = 1}"),
            new SeedCase("unit-entry-name-with-digit", "unit T { t2 = 1}"),
            new SeedCase("misplaced", "[a]\nunit T {t = 1}"),
            new SeedCase("script-opener-in-body", "unit T {t = ${1}}"),
            new SeedCase("modifier-before", "secret unit T {t = 1}"),
            new SeedCase("name-only", "unit T"));

    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("unit declaration lexer invariants hold for every bounded prefix")
    void unitLexerInvariants(@NotNull final byte[] data) {
        final String input = decode(data);
        for (int end = 0; end <= input.length(); end++) {
            if (!splitsSurrogatePair(input, end)) {
                verifyLexed(input.substring(0, end));
            }
        }
    }

    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("unit declaration parser and view invariants hold for bounded input")
    void unitParserInvariants(@NotNull final byte[] data) throws Exception {
        verifyParsed(decode(data));
    }

    @Test
    @Timeout(60)
    @DisplayName("committed unit fuzz seeds decode to their literal shapes")
    void seedsDecodeToTheirShapes() throws Exception {
        for (final SeedCase seed : SEEDS) {
            final byte[] lexerData = readSeed("unitLexerInvariants", seed.name());
            final byte[] parserData = readSeed("unitParserInvariants", seed.name());
            assertThat(decode(lexerData)).as(seed.name()).isEqualTo(seed.text());
            assertThat(decode(parserData)).as(seed.name()).isEqualTo(seed.text());
            verifyLexed(seed.text());
            verifyParsed(seed.text());
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("fixed random unit inputs satisfy both invariant sets")
    void randomInputsHoldTheOracles() throws Exception {
        final Random random = new Random(0x5913L);
        for (int sample = 0; sample < 3_000; sample++) {
            final byte[] data = new byte[random.nextInt(48)];
            random.nextBytes(data);
            final String text = decode(data);
            verifyLexed(text);
            verifyParsed(text);
        }
    }

    /**
     * Checks losslessness, boundaries, diagnostics and determinism for one text prefix.
     *
     * @param text complete prefix text
     */
    private static void verifyLexed(@NotNull final String text) {
        final TokenBuffer tokens = tokenize(text);
        final StringBuilder rebuilt = new StringBuilder(text.length());
        int previous = -1;
        for (int index = 0; index < tokens.size(); index++) {
            assertThat(tokens.start(index)).isGreaterThan(previous);
            assertThat(XiniKind.of(tokens.kind(index))).isNotNull();
            rebuilt.append(tokens.text(index));
            previous = tokens.start(index);
        }
        assertThat(tokens.kind(tokens.size() - 1)).isSameAs(XiniKind.EOF.kind());
        assertThat(tokens.start(tokens.size() - 1)).isEqualTo(text.length());
        assertThat(rebuilt.toString()).isEqualTo(text);
        assertThat(tokens.diagnostics()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
        assertThat(tokenize(text).dump()).isEqualTo(tokens.dump());
        verifyLexicalDeclarationFrames(text, tokens);
        verifyRestarts(text, tokens);
    }

    /**
     * Checks every reported restart point against suffix lexing with the original and a replaced prefix.
     *
     * @param text complete source text
     * @param full completed whole-file token buffer
     */
    private static void verifyRestarts(@NotNull final String text, @NotNull final TokenBuffer full) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(SourceUnit.standalone(SourceText.of("fuzz.xini", text)),
                XiniKind.VOCABULARY, lexer.lexer(), LexOptions.defaults().withInitialModes(lexer.initialModes())
                        .withContractPolicy(GrammarBugPolicy.THROW));
        int index = 0;
        while (stream.advance()) {
            if (!stream.kind().isEof() && stream.isRestartable()) {
                final int start = stream.start();
                final ModeStack modes = stream.modes();
                assertRestartSuffix(text, text, start, modes, full, index);
                assertRestartSuffix("x".repeat(start) + text.substring(start), text, start, modes, full, index);
            }
            index++;
        }
    }

    /**
     * Compares a relexed suffix with the matching whole-file suffix.
     *
     * @param candidate source whose prefix may differ
     * @param label original source used in assertion labels
     * @param start restart offset
     * @param modes lexer frames at the restart point
     * @param full completed whole-file tokens
     * @param fullIndex index of the restart token in {@code full}
     */
    private static void assertRestartSuffix(@NotNull final String candidate,
                                            @NotNull final String label,
                                            final int start,
                                            @NotNull final ModeStack modes,
                                            @NotNull final TokenBuffer full,
                                            final int fullIndex) {
        final LexOptions options = LexOptions.defaults().withRange(start, candidate.length())
                .withInitialModes(modes).withContractPolicy(GrammarBugPolicy.THROW);
        final TokenBuffer suffix = Tokenizer.tokenize(SourceUnit.standalone(SourceText.of("fuzz.xini", candidate)),
                XiniKind.VOCABULARY, XiniLexer.xini().lexer(), options);
        assertThat(suffix.size()).as("restart size for %s", label).isEqualTo(full.size() - fullIndex);
        for (int index = 0; index < suffix.size(); index++) {
            final int expectedIndex = fullIndex + index;
            assertThat(suffix.kind(index)).as("restart kind for %s", label).isSameAs(full.kind(expectedIndex));
            assertThat(suffix.text(index)).as("restart text for %s", label).isEqualTo(full.text(expectedIndex));
            assertThat(suffix.start(index)).as("restart start for %s", label).isEqualTo(full.start(expectedIndex));
            assertThat(suffix.flags(index) & TokenFlags.LEXER_SETTABLE).as("restart flags for %s", label)
                    .isEqualTo(full.flags(expectedIndex) & TokenFlags.LEXER_SETTABLE);
        }
    }

    /**
     * Checks unit-keyword adjacency and mode-frame invariants without using lexer implementation helpers.
     *
     * @param text complete source text
     * @param tokens completed token buffer
     */
    private static void verifyLexicalDeclarationFrames(@NotNull final String text, @NotNull final TokenBuffer tokens) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(SourceUnit.standalone(SourceText.of("fuzz.xini", text)),
                XiniKind.VOCABULARY, lexer.lexer(), LexOptions.defaults().withInitialModes(lexer.initialModes())
                        .withContractPolicy(GrammarBugPolicy.THROW));
        boolean publicKeyword = false;
        boolean unitKeyword = false;
        boolean afterNewline = false;
        final Set<Integer> baseStarts = new HashSet<>();
        while (stream.advance()) {
            final XiniKind kind = XiniKind.of(stream.kind());
            assertThat(stream.modes().frames().getFirst()).isInstanceOf(XiniMode.Line.class);
            if (afterNewline) {
                assertThat(stream.modes().frames()).noneMatch(frame -> frame instanceof XiniMode.Type type
                        && type.form() == XiniMode.Type.Form.UNIT_HEAD);
                afterNewline = false;
            }
            if (stream.modes().depth() == 1) {
                baseStarts.add(stream.start());
            }
            final boolean script = stream.modes().frames().stream().anyMatch(XiniMode.Script.class::isInstance);
            if (!script) {
                assertThat(stream.modes().depth()).isLessThanOrEqualTo(3);
            }
            if (publicKeyword && !kind.kind().isTrivia()) {
                assertThat(kind).isSameAs(XiniKind.KW_UNIT);
                publicKeyword = false;
            }
            if (unitKeyword && !kind.kind().isTrivia()) {
                assertThat(stream.modes().top()).isEqualTo(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD));
                assertThat(stream.modes().depth()).isEqualTo(2);
                unitKeyword = false;
            }
            afterNewline = kind == XiniKind.NEWLINE;
            publicKeyword = kind == XiniKind.KW_PUB;
            unitKeyword = kind == XiniKind.KW_UNIT;
        }
        verifyDeclarationClassifier(text, tokens, baseStarts);
    }

    /**
     * Compares ASCII declaration-shaped physical lines with a string-only reference classifier.
     *
     * @param text complete source text
     * @param tokens completed lexer output
     * @param baseStarts starts whose mode stack contains only the base line frame
     */
    private static void verifyDeclarationClassifier(@NotNull final String text, @NotNull final TokenBuffer tokens,
                                                    @NotNull final Set<Integer> baseStarts) {
        int lineStart = 0;
        while (lineStart < text.length()) {
            int lineEnd = lineStart;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\r' && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            final String line = text.substring(lineStart, lineEnd);
            if (line.chars().allMatch(unit -> unit == '\t' || (unit >= 0x20 && unit <= 0x7E))
                    && baseStarts.contains(lineStart + Math.max(firstNonBlank(line), 0))) {
                verifyDeclarationLine(line, lineStart, tokens);
            }
            lineStart = lineEnd + (lineEnd < text.length() && text.charAt(lineEnd) == '\r'
                    && lineEnd + 1 < text.length() && text.charAt(lineEnd + 1) == '\n' ? 2 : 1);
        }
    }

    /**
     * Checks one eligible physical line against declaration keyword expectations.
     *
     * @param line ASCII source line without its terminator
     * @param lineStart absolute start offset of the line
     * @param tokens completed lexer output
     */
    private static void verifyDeclarationLine(@NotNull final String line, final int lineStart,
                                              @NotNull final TokenBuffer tokens) {
        final int first = firstNonBlank(line);
        if (first < 0) {
            return;
        }
        final boolean publicForm = line.startsWith("pub", first) && afterWord(line, first + 3)
                && first + 3 < line.length() && isBlank(line.charAt(first + 3));
        final int unit = publicForm ? skipBlanks(line, first + 3) : first;
        final boolean declaration = unit + 4 <= line.length() && line.startsWith("unit", unit)
                && afterWord(line, unit + 4) && unit + 4 < line.length() && isBlank(line.charAt(unit + 4)
                ) && hasDeclarationHead(line, skipBlanks(line, unit + 4));
        if (declaration) {
            assertThat(kindAt(tokens, lineStart + unit)).isSameAs(XiniKind.KW_UNIT);
            if (publicForm) {
                assertThat(kindAt(tokens, lineStart + first)).isSameAs(XiniKind.KW_PUB);
            }
        } else if (startsUnitOrPub(line, first)) {
            assertThat(kindAt(tokens, lineStart + first)).isSameAs(XiniKind.KEY_TEXT);
        }
    }

    /**
     * Finds the first non-blank source unit of one physical line.
     *
     * @param line source line without its terminator
     * @return first non-blank index, or {@code -1} when the line is blank
     */
    private static int firstNonBlank(@NotNull final String line) {
        return skipBlanks(line, 0) == line.length() ? -1 : skipBlanks(line, 0);
    }

    /**
     * Skips spaces and tabs from one source index.
     *
     * @param line source line without its terminator
     * @param start inclusive starting index
     * @return first non-blank index, or the line length
     */
    private static int skipBlanks(@NotNull final String line, final int start) {
        int index = start;
        while (index < line.length() && isBlank(line.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Tests whether a word ends before a declaration-name character.
     *
     * @param line source line without its terminator
     * @param index exclusive word end
     * @return whether the word ends at a name boundary
     */
    private static boolean afterWord(@NotNull final String line, final int index) {
        return index == line.length() || !isNamePart(line.charAt(index));
    }

    /**
     * Tests whether a source line has a declaration-compatible name and head punctuation.
     *
     * @param line source line without its terminator
     * @param start first unit of the candidate name
     * @return whether the name is followed by blanks and a colon or brace
     */
    private static boolean hasDeclarationHead(@NotNull final String line, final int start) {
        if (start >= line.length()) {
            return false;
        }
        final char initial = line.charAt(start);
        if (!((initial >= 'A' && initial <= 'Z') || (initial >= 'a' && initial <= 'z')
                || (initial >= '0' && initial <= '9') || initial == '_')) {
            return false;
        }
        int index = start + 1;
        while (index < line.length() && isNamePart(line.charAt(index))) {
            index++;
        }
        index = skipBlanks(line, index);
        return index < line.length() && (line.charAt(index) == ':' || line.charAt(index) == '{');
    }

    /**
     * Tests whether a line begins with the spelling {@code unit} or {@code pub} at a word boundary.
     *
     * @param line source line without its terminator
     * @param first first non-blank index
     * @return whether the ordinary-name classifier applies
     */
    private static boolean startsUnitOrPub(@NotNull final String line, final int first) {
        return (line.startsWith("unit", first) && afterWord(line, first + 4))
                || (line.startsWith("pub", first) && afterWord(line, first + 3));
    }

    /**
     * Tests whether one character continues a key-name run.
     *
     * @param unit source character
     * @return whether the character is a letter, digit, underscore or hyphen
     */
    private static boolean isNamePart(final char unit) {
        return (unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z')
                || (unit >= '0' && unit <= '9') || unit == '_' || unit == '-';
    }

    /**
     * Tests whether one character is a horizontal blank.
     *
     * @param unit source character
     * @return whether the character is a space or tab
     */
    private static boolean isBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }

    /**
     * Resolves the token beginning at a source offset.
     *
     * @param tokens completed lexer output
     * @param offset token start offset
     * @return the XINI kind at the offset
     */
    @NotNull
    private static XiniKind kindAt(@NotNull final TokenBuffer tokens, final int offset) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) == offset) {
                return XiniKind.of(tokens.kind(index));
            }
        }
        throw new AssertionError("missing token at " + offset);
    }

    /**
     * Checks parser losslessness, ranges, determinism, diagnostics and typed views.
     *
     * @param text complete source text
     */
    private static void verifyParsed(@NotNull final String text) throws Exception {
        Invariants.lossless(input -> parse(input).tree()).check(text);
        Invariants.rangeConsistency(input -> parse(input).tree()).check(text);
        final SyntaxLimits defaults = SyntaxLimits.defaults();
        final SyntaxLimits bounded = defaults.withMaxParserFuel(16).withMaxRepeatedErrors(2);
        verifyStrict(text, defaults);
        verifyStrict(text, bounded);
        verifyStrict(text, defaults.withMaxModeDepth(1));
        verifyStrict(text, defaults.withMaxModeDepth(2));
        verifyStrict(text, defaults.withMaxNesting(1));
        verifyStrict(text, defaults.withMaxNesting(2));
        verifyStrict(text, defaults.withMaxTokens(7));
        final XiniParse first = parse(text);
        final XiniParse second = parse(text);
        final XiniParse boundedParse = ParserSupport.parseXini(text, bounded);

        assertThat(SyntaxDump.indented(second.tree().root()))
                .isEqualTo(SyntaxDump.indented(first.tree().root()));
        assertThat(SyntaxDump.indented(boundedParse.tree().root()))
                .isEqualTo(SyntaxDump.indented(first.tree().root()));
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(boundedParse.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(first.diagnostics()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
        verifyShape(first);
        final FileView file = new FileView(first.tree().root());
        final SectionView root = file.rootSection();
        if (root != null) {
            verifySection(root);
        }
        for (final SectionView section : file.sections()) {
            verifySection(section);
        }
    }

    /**
     * Checks direct unit-node shapes and placement diagnostic cardinality iteratively.
     *
     * @param parse completed parse
     */
    private static void verifyShape(@NotNull final XiniParse parse) {
        int sectionDeclarations = 0;
        final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
        pending.add(parse.tree().root());
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.removeLast();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.UNIT_DECLARATION) {
                verifyDeclarationShape(node);
                final SyntaxNode parent = node.parent();
                if (parent != null && XiniKind.of(parent.kind()) == XiniKind.SECTION) {
                    sectionDeclarations++;
                }
                final long malformed = parse.diagnostics().stream()
                        .filter(diagnostic -> diagnostic.code().id().equals("XINI1120"))
                        .filter(diagnostic -> diagnostic.anchorSpan().start() >= node.span().start()
                                && diagnostic.anchorSpan().start() <= node.span().end())
                        .count();
                assertThat(malformed).isLessThanOrEqualTo(3L);
            } else if (kind == XiniKind.UNIT_LIST) {
                verifyListShape(node);
            } else if (kind == XiniKind.UNIT_ENTRY) {
                verifyEntryShape(node);
            }
            for (final SyntaxNode child : node.children()) {
                pending.add(child);
            }
        }
        final long misplaced = parse.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1131"))
                .count();
        assertThat(misplaced).isEqualTo(sectionDeclarations);
    }

    /**
     * Checks the direct children of one unit declaration.
     *
     * @param node declaration node
     */
    private static void verifyDeclarationShape(@NotNull final SyntaxNode node) {
        assertThat(count(node, XiniKind.KW_UNIT)).isEqualTo(1);
        assertThat(count(node, XiniKind.KW_PUB)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.IDENT)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.MODIFIER_LIST)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.TYPE_ANNOTATION)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.UNIT_LIST)).isLessThanOrEqualTo(1);
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            final XiniKind kind = XiniKind.of(element.kind());
            assertThat(element.kind().isTrivia() || kind == XiniKind.KW_UNIT || kind == XiniKind.KW_PUB
                    || kind == XiniKind.IDENT || kind == XiniKind.MODIFIER_LIST
                    || kind == XiniKind.TYPE_ANNOTATION || kind == XiniKind.UNIT_LIST || kind == XiniKind.ERROR)
                    .isTrue();
        }
        final UnitDeclarationView view = new UnitDeclarationView(node);
        if (view.isWellFormed()) {
            assertThat(node.containsError()).isFalse();
        }
    }

    /**
     * Checks the direct children of one unit list.
     *
     * @param node unit-list node
     */
    private static void verifyListShape(@NotNull final SyntaxNode node) {
        assertThat(count(node, XiniKind.L_BRACE)).isEqualTo(1);
        assertThat(count(node, XiniKind.R_BRACE) + count(node, XiniKind.R_BRACKET)).isLessThanOrEqualTo(1);
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            final XiniKind kind = XiniKind.of(element.kind());
            assertThat(element.kind().isTrivia() || kind == XiniKind.L_BRACE || kind == XiniKind.R_BRACE
                    || kind == XiniKind.R_BRACKET || kind == XiniKind.UNIT_ENTRY || kind == XiniKind.COMMA
                    || kind == XiniKind.ERROR).isTrue();
        }
    }

    /**
     * Checks the direct children of one unit entry.
     *
     * @param node unit-entry node
     */
    private static void verifyEntryShape(@NotNull final SyntaxNode node) {
        assertThat(count(node, XiniKind.IDENT)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.EQUALS)).isLessThanOrEqualTo(1);
        assertThat(count(node, XiniKind.BARE_VALUE)).isLessThanOrEqualTo(1);
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            final XiniKind kind = XiniKind.of(element.kind());
            assertThat(element.kind().isTrivia() || kind == XiniKind.IDENT || kind == XiniKind.EQUALS
                    || kind == XiniKind.BARE_VALUE || kind == XiniKind.ERROR).isTrue();
        }
        final UnitEntryView view = new UnitEntryView(node);
        if (view.name() != null) {
            assertThat(view.name()).matches("[A-Za-z]+");
        }
        if (view.isWellFormed()) {
            assertThat(node.containsError()).isFalse();
        }
    }

    /**
     * Counts direct elements of one declaration kind.
     *
     * @param node parent node
     * @param expected kind to count
     * @return number of direct matching elements
     */
    private static int count(@NotNull final SyntaxNode node, @NotNull final XiniKind expected) {
        int result = 0;
        for (int index = 0; index < node.elementCount(); index++) {
            if (node.element(index).kind().equals(expected.kind())) {
                result++;
            }
        }
        return result;
    }

    /**
     * Invokes every unit view accessor so malformed trees must remain total.
     *
     * @param section section whose direct declarations are checked
     */
    private static void verifySection(@NotNull final SectionView section) {
        for (final UnitDeclarationView unit : section.unitDeclarations()) {
            unit.modifiers();
            unit.isPublic();
            unit.nameToken();
            unit.name();
            unit.baseType();
            unit.isClosed();
            unit.isWellFormed();
            assertThat(unit.toString()).contains("UNIT_DECLARATION");
            for (final UnitEntryView entry : unit.entries()) {
                entry.nameToken();
                entry.name();
                entry.factorToken();
                entry.factor();
                entry.isWellFormed();
                assertThat(entry.toString()).contains("UNIT_ENTRY");
            }
        }
    }

    /**
     * Decodes bounded bytes through the target's private positional alphabet.
     *
     * @param data arbitrary fuzz input
     * @return bounded source text
     */
    @NotNull
    private static String decode(@NotNull final byte[] data) {
        final int count = Math.min(MAX_ATOMS, data.length);
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append(ATOMS[Byte.toUnsignedInt(data[index]) % ATOMS.length]);
        }
        return text.toString();
    }

    /**
     * Reports whether one UTF-16 prefix boundary separates a surrogate pair.
     *
     * @param text complete decoded text
     * @param end exclusive prefix boundary
     * @return whether the boundary splits a valid pair
     */
    private static boolean splitsSurrogatePair(@NotNull final String text, final int end) {
        return end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end));
    }

    /**
     * Reads one committed replay seed from the class path.
     *
     * @param method fuzz target method name
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException when the seed cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String method, @NotNull final String name) throws IOException {
        final String resource = SEED_DIRECTORY + method + '/' + name;
        try (InputStream input = Objects.requireNonNull(
                UnitDeclarationFuzzTest.class.getClassLoader().getResourceAsStream(resource), resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Parses one source under throwing grammar contracts and explicit limits.
     *
     * @param text complete source text
     * @param limits frontend limits
     */
    private static void verifyStrict(@NotNull final String text, @NotNull final SyntaxLimits limits) {
        final Diagnostics diagnostics = Diagnostics.create();
        assertThat(ParserSupport.strictXini(limits).parse(
                ParserSupport.unit(text), diagnostics, Cancellation.NONE).text()).isEqualTo(text);
    }

    /**
     * Tokenizes one standalone XINI source with throwing grammar-contract checks.
     *
     * @param text complete source text
     * @return immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text) {
        final XiniLexer lexer = XiniLexer.xini();
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(lexer.initialModes())
                .withContractPolicy(GrammarBugPolicy.THROW);
        return Tokenizer.tokenize(SourceUnit.standalone(SourceText.of("fuzz.xini", text)),
                XiniKind.VOCABULARY, lexer.lexer(), options);
    }

    /**
     * Parses one standalone XINI source.
     *
     * @param text complete source text
     * @return completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("fuzz.xini", text)));
    }

    /**
     * Names one committed seed and its literal decoded source.
     *
     * @param name seed file name
     * @param text expected decoded source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SeedCase(@NotNull String name, @NotNull String text) {
    }
}
