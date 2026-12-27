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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapEntryView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.directive.MessageDirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierArgumentView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.directive.ModuleDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.RegionDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.ReservedDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.ScriptsDirectiveView;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.XiniDirectiveView;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the INI parser against totality, losslessness, shape and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("EnumOrdinal")
final class XiniLanguageFuzzTest {

    /**
     * Maximum atoms decoded from one fuzz input.
     */
    private static final int MAX_ATOMS = 128;

    /**
     * Atom alphabet covering syntax, profiles, controls and malformed Unicode.
     */
    private static final String[] ATOMS = {
            "[", "]", "=", ":", ";", "#", " ", "\t", "\n", "\r", "\r\n", "a", "b c", "\"", "'",
            "\u001A", Character.toString(0xFEFF), "😀", "\uD83D", "\\", "${", "x=1", "[s]", "\u0085", "#xini", "#xini 1",
            "#!", "(", "\u000B", ".", "key", "value", "{", "}", ",", "<", ">", "?", "::",
            "secret", "read-only", "deprecated", "open", "List", "int", "\"x\"", "'''\n x\n'''",
            "'''", "\"\"\"", "@", "-", "+", "/", Character.toString(0x202E), "\u0001", "[a]", "a.", "a..b",
            "#include", "#define", "#module", "#scripts", "#if", "#ifdef", "#elif", "#else", "#endif",
            "#region", "#pragma", "'p'", "allow", "A", ")", "==", "&&", "!", "defined", "true", "||"
    };

    /**
     * Version-one directive names, longest alternatives first where one name prefixes another.
     */
    private static final String[] DIRECTIVE_NAMES = {
            "include?", "endregion", "elifndef", "ifdef", "ifndef", "module", "include", "scripts", "define",
            "endif", "error", "warning", "region", "elifdef", "require", "schema", "strict", "xini", "undef",
            "elif", "else", "once", "open", "pragma", "if", "feature", "preview", "unsafe"
    };

    /**
     * Atom alphabet that gives the script-form target structural script fragments.
     */
    private static final String[] SCRIPT_ATOMS = {
            "fn ", "check ", "script {", "\\{", "//", "/*", "1", "let ", "if ", "else ", ";", "{", "}",
            "(", ")", "\"", "x", " ", "\n", "+", "[", "]"
    };

    @Test
    @DisplayName("parser fuzz seeds decode to their named profiles, text and tree fragments")
    void parserSeedsDecodeToNamedShapes() throws IOException {
        assertSeed("crlf-then-cr", XiniProfile.INI_1, "key\r\nvalue\r", "NEWLINE@3..5", "NEWLINE@10..11");
        assertSeed("empty", XiniProfile.INI_1, "", "EOF@0..0");
        assertSeed("empty-key", XiniProfile.INI_1, "=value", "EQUALS@0..1", "XINI0024@0..1");
        assertSeed("empty-section", XiniProfile.INI_1, "[]", "R_BRACKET@1..2", "XINI1218@0..2");
        assertSeed("entry", XiniProfile.INI_1, "key=value", "PLAIN_VALUE@4..9");
        assertSeed("keyless-configparser", XiniProfile.CONFIGPARSER, "key", "ERROR@0..3", "XINI0023@0..3");
        assertSeed("keyless-windows", XiniProfile.WINDOWS, "key", "ENTRY@0..3");
        assertSeed("mark-and-eof-character", XiniProfile.INI_1, Character.toString(0xFEFF) + "key=value\u001A",
                "BYTE_ORDER_MARK@0..1", "EOF_CHARACTER@10..11", "XINI0012@10..11");
        assertSeed("marker-comment", XiniProfile.INI_1, "#xini\n#xini", "HASH_COMMENT@6..11", "XINI0004@6..11");
        assertSeed("section-stray", XiniProfile.INI_1, "[s] a", "ERROR@4..5", "XINI0021@4..5");
        assertSeed("surrogates", XiniProfile.INI_1, "😀\uD83D", "KEY_TEXT@0..3");
        assertSeed("unterminated-header", XiniProfile.INI_1, "[a", "SECTION_HEADER@0..2", "XINI0020@0..1");
    }

    @Test
    @DisplayName("XINI parser fuzz seeds decode to their named text and parser fragments")
    void xiniParserSeedsDecodeToNamedShapes() throws IOException {
        assertXiniSeed("empty", "", "EOF@0..0");
        assertXiniSeed("typed-entry", "key: int = value", "TYPE_ANNOTATION@");
        assertXiniSeed("modifiers", "secret read-only key = value", "MODIFIER_LIST@");
        assertXiniSeed("unknown-modifier", "b c key = value", "XINI1300@0..1");
        assertXiniSeed("section-with-modifier", "secret [key]", "SECTION_PATH@");
        assertXiniSeed("dotted-key", "key.a = value", "KEY_PATH@");
        assertXiniSeed("empty-segment", "key..a = value", "XINI1200@3..4");
        assertXiniSeed("reserved-array", "[[key]]", "XINI1211@0..2");
        assertXiniSeed("list", "key = [value, \"x\"]", "LIST_VALUE@");
        assertXiniSeed("map", "key = { a = value }", "MAP_VALUE@");
        assertXiniSeed("open-list", "key = [value", "XINI1010@6..7");
        assertXiniSeed("wrong-closer", "key = [value}", "XINI1010@12..13");
        assertXiniSeed("text-after-string", "key = \"x\";", "STRING_VALUE@");
        assertXiniSeed("malformed-type", "key: int[ = value", "XINI1101@8..9");
        assertXiniSeed("annotation-line", "key:#xini(", "XINI1101@4..4");
        assertXiniSeed("late-then-first-token", "key.\n=value", "XINI1200@3..4");
        assertXiniSeed("surrogates", "key = \uD83D", "BARE_VALUE@6..7");
        assertXiniSeed("header", "#include 'p'\n", "HEADER@", "INCLUDE_DIRECTIVE@");
        assertXiniSeed("misplaced-include", "key=value\n#include 'p'\n", "XINI0210@10..18");
        assertXiniSeed("repeated-module", "#module A\n#module A\n", "XINI0212@10..17");
        assertXiniSeed("malformed-include", "#include key\n", "XINI0220@9..12");
        assertXiniSeed("reserved-pragma", "#pragma\n", "XINI0242@0..7");
        assertXiniSeed("scripts-unknown", "#scripts key\n", "XINI0240@9..12");
        assertXiniSeed("conditional-late-branch", "#if A\n#else\n#elif A\n#endif", "XINI1711@12..17");
        assertXiniSeed("conditional-nested", "#if A\n#if A\n[s]\n#endif\n", "CONDITIONAL_GROUP@", "XINI1712@0..3");
        assertXiniSeed("conditional-section", "[s]\n#if A\nkey=value\n[s]\n#endif\nkey=value", "XINI1715@");
        assertXiniSeed("conditional-unclosed", "#if A\n#if A\n#ifdef A\nkey=value\n#endif", "XINI1712@6..9");
        assertXiniSeed("condition-mixed-lines", "#if (\r\n#if&& ) true ||", "XINI1720@");
        assertXiniSeed("condition-paren", "#if (\n#endif", "PAREN_EXPR@", "XINI1720@");
        assertXiniSeed("condition-pratt-error", "#if > defined( <", "XINI1720@");
        assertXiniSeed("condition-script-comment", "#if A // a", "XINI1720@");
        assertXiniSeed("condition-text-block", "#if \"\"\"a\nkey=value", "XINI1720@");
        assertXiniSeed("condition-many-open-parens", "#if " + "(".repeat(16) + "a", "XINI1720@");
        assertXiniSeed("condition-many-open-parens-closed-group",
                "#if " + "(".repeat(16) + "a\n#endif\n", "XINI1720@");
        assertXiniSeed("condition-balanced-parens-error", "#if " + "(".repeat(7) + "a b c" + ")".repeat(7),
                "XINI1712@0..3", "XINI1720@13..14");
    }

    @FuzzTest
    @DisplayName("INI parser invariants hold for every prefix of bounded arbitrary input")
    void iniParserInvariants(@NotNull final byte[] data) throws Exception {
        final XiniProfile profile = XiniProfile.values()[data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]) % 3];
        final StringBuilder text = new StringBuilder();
        final int count = Math.min(MAX_ATOMS, Math.max(0, data.length - 1));
        for (int index = 0; index < count; index++) {
            text.append(ATOMS[Byte.toUnsignedInt(data[index + 1]) % ATOMS.length]);
        }
        final String input = text.toString();
        for (int end = 0; end <= input.length(); end++) {
            verify(profile, input.substring(0, end));
        }
    }

    @FuzzTest
    @DisplayName("XINI parser invariants hold for every prefix of bounded structured input")
    void xiniParserInvariants(@NotNull final byte[] data) throws Exception {
        final StringBuilder text = new StringBuilder();
        final int count = Math.min(96, data.length);
        for (int index = 0; index < count; index++) {
            text.append(ATOMS[Byte.toUnsignedInt(data[index]) % ATOMS.length]);
        }
        final String input = text.toString();
        for (int end = 0; end <= input.length(); end++) {
            verifyXini(input.substring(0, end));
        }
    }

    @FuzzTest
    @DisplayName("script form parser invariants hold for bounded arbitrary bodies")
    void scriptFormInvariants(@NotNull final byte[] data) throws Exception {
        final int length = Math.min(384, data.length);
        final StringBuilder bodyBuilder = new StringBuilder(new String(data, 0, length,
                java.nio.charset.StandardCharsets.UTF_8));
        for (int index = 0; index < length; index++) {
            bodyBuilder.append(SCRIPT_ATOMS[Byte.toUnsignedInt(data[index]) % SCRIPT_ATOMS.length]);
        }
        final String body = bodyBuilder.toString();
        verifyXini("key = ${ " + body + " }");
        verifyXini("fn generated() = " + body + "\n");
        verifyXini("fn generated() { " + body + " }");
        verifyXini("check generated = " + body + "\n");
        verifyXini("script { " + body + " }");
        verifyXini("items = [${ " + body + " }]");
    }

    @Test
    @DisplayName("a string-only reference oracle checks simple XINI entries")
    void simpleEntryReferenceOracleChecksMeaning() throws Exception {
        verifyXini("secret port = value\n");
        verifyXini("mistake port = value\n");
        verifyXini("secret port\n");
    }

    @Test
    @DisplayName("the simple-entry oracle locates an unknown modifier at its token boundary")
    void simpleEntryReferenceOracleLocatesUnknownModifierAtItsTokenBoundary() {
        final String text = "deprecated a key";

        verifySimpleEntryReference(text, ParserSupport.parseXini(text));
    }

    @Test
    @Timeout(60)
    @DisplayName("fixed-seed random XINI lines satisfy the fuzz oracles")
    void randomLinesHoldTheOracles() throws Exception {
        final Random random = new Random(0x58494E49L);
        for (int sample = 0; sample < 4_000; sample++) {
            final int count = random.nextInt(25);
            final StringBuilder text = new StringBuilder();
            for (int index = 0; index < count; index++) {
                text.append(ATOMS[random.nextInt(ATOMS.length)]);
            }
            verifyXini(text.toString());
        }
    }

    /**
     * Checks one XINI text prefix for totality, losslessness and deterministic bounded-fuel parsing.
     *
     * @param text complete prefix text
     */
    private static void verifyXini(@NotNull final String text) throws Exception {
        Invariants.lossless(input -> ParserSupport.parseXini(input).tree()).check(text);
        Invariants.rangeConsistency(input -> ParserSupport.parseXini(input).tree()).check(text);
        final SyntaxLimits defaults = SyntaxLimits.defaults();
        final SyntaxLimits boundedLimits = defaults.withMaxParserFuel(16).withMaxRepeatedErrors(2);
        verifyStrict(text, defaults);
        verifyStrict(text, boundedLimits);
        verifyStrict(text, defaults.withMaxModeDepth(1));
        verifyStrict(text, defaults.withMaxModeDepth(2));
        verifyStrict(text, defaults.withMaxNesting(1));
        verifyStrict(text, defaults.withMaxNesting(2));
        verifyStrict(text, defaults.withMaxTokens(7));
        final XiniParse first = ParserSupport.parseXini(text);
        final XiniParse second = ParserSupport.parseXini(text);
        final XiniParse bounded = ParserSupport.parseXini(text, boundedLimits);
        final XiniParse tokenLimited = ParserSupport.parseXini(text, defaults.withMaxTokens(7));
        assertThat(ParserSupport.dump(second)).isEqualTo(ParserSupport.dump(first));
        assertThat(ParserSupport.dump(bounded)).isEqualTo(ParserSupport.dump(first));
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(bounded.diagnostics()).isEqualTo(first.diagnostics());
        verifyPublicConditions(first);
        verifyPublicConditions(bounded);
        verifyPublicConditions(tokenLimited);
        verifyXiniShape(first.tree().root());
        verifySimpleEntryReference(text, first);
        verifyDirectiveReference(text, first);
    }

    /**
     * Checks the public code space, defect severity and limit-status contract of one parse.
     *
     * @param parse completed public parse
     */
    private static void verifyPublicConditions(@NotNull final XiniParse parse) {
        assertThat(parse.diagnostics()).allSatisfy(diagnostic -> {
            assertThat(diagnostic.code()).isNotNull();
            assertThat(diagnostic.code().id()).startsWith("XINI");
            assertThat(diagnostic.severity()).isNotEqualTo(Severity.BUG);
        });
        if (parse.diagnostics().codeIds().contains("XINI0040")) {
            assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        }
    }

    /**
     * Checks directive recognition, placement and diagnostic cardinality without parser implementation helpers.
     *
     * @param text complete source text
     * @param parse completed XINI parse
     */
    private static void verifyDirectiveReference(@NotNull final String text, @NotNull final XiniParse parse) {
        boolean body = false;
        int lineStart = 0;
        while (lineStart < text.length()) {
            int lineEnd = lineStart;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\n' && text.charAt(lineEnd) != '\r') {
                lineEnd++;
            }
            final int currentLineStart = lineStart;
            final int currentLineEnd = lineEnd;
            final String line = text.substring(currentLineStart, currentLineEnd);
            final int contentStart = lineStart == 0 && line.startsWith(Character.toString(0xFEFF)) ? 1 : 0;
            final int hash = firstNonBlank(line, contentStart);
            final boolean directive = hash >= 0 && line.charAt(hash) == '#' && isDirectiveLine(line, hash);
            if (!body && !directive && !isCommentOrBlank(line, hash)) {
                body = true;
            }
            if (hash >= 0 && line.charAt(hash) == '#') {
                assertThat(directiveNodesAt(parse.tree().root(), currentLineStart + hash))
                        .as("directive reference line %s", line).isEqualTo(directive ? 1 : 0);
            }
            if (directive && body && isHeaderOnly(line, hash)) {
                assertThat(parse.diagnostics().stream().filter(diagnostic -> diagnostic.code().id().equals("XINI0210")
                                && diagnostic.anchorSpan().start() == currentLineStart + hash))
                        .as("header-only directive %s in %s", line, text).hasSize(1);
            }
            final int parserReports = (int) parse.diagnostics().stream()
                    .filter(diagnostic -> isParserDirectiveCode(diagnostic.code().id())
                            && diagnostic.anchorSpan().start() >= currentLineStart
                            && diagnostic.anchorSpan().start() < currentLineEnd)
                    .count();
            assertThat(parserReports).isLessThanOrEqualTo(1);
            if (lineEnd == text.length()) {
                break;
            }
            lineStart = lineEnd + (text.charAt(lineEnd) == '\r' && lineEnd + 1 < text.length()
                    && text.charAt(lineEnd + 1) == '\n' ? 2 : 1);
        }
    }

    /**
     * Finds the first character that is neither a space nor a tab.
     *
     * @param line one physical line without its terminator
     * @param start first character that may hold content
     * @return the character index, or {@code -1} when the line is blank
     */
    private static int firstNonBlank(@NotNull final String line, final int start) {
        for (int index = start; index < line.length(); index++) {
            if (line.charAt(index) != ' ' && line.charAt(index) != '\t') {
                return index;
            }
        }
        return -1;
    }

    /**
     * Classifies one possible directive using only the language's fixed spellings and string operations.
     *
     * @param line one physical line without its terminator
     * @param hash index of the first non-blank character, which is {@code #}
     * @return whether the line is a directive line
     */
    private static boolean isDirectiveLine(@NotNull final String line, final int hash) {
        for (final String name : DIRECTIVE_NAMES) {
            final int end = hash + 1 + name.length();
            if (!line.startsWith(name, hash + 1) || (end < line.length() && line.charAt(end) != ' '
                    && line.charAt(end) != '\t' && line.charAt(end) != '(')) {
                continue;
            }
            int next = end;
            while (next < line.length() && (line.charAt(next) == ' ' || line.charAt(next) == '\t')) {
                next++;
            }
            if (next == line.length() || (line.charAt(next) != '=' && line.charAt(next) != ':')) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether a non-directive line remains header trivia.
     *
     * @param line one physical line without its terminator
     * @param first index of its first non-blank character, or {@code -1}
     * @return whether the line is blank or a comment
     */
    private static boolean isCommentOrBlank(@NotNull final String line, final int first) {
        return first < 0 || line.charAt(first) == '#' || line.charAt(first) == ';';
    }

    /**
     * Tests whether a reference directive is restricted to the header.
     *
     * @param line one physical line without its terminator
     * @param hash index of the first non-blank character
     * @return whether the directive is header-only
     */
    private static boolean isHeaderOnly(@NotNull final String line, final int hash) {
        return line.startsWith("#module", hash) || line.startsWith("#scripts", hash)
                || line.startsWith("#include", hash) || line.startsWith("#define", hash)
                || line.startsWith("#undef", hash);
    }

    /**
     * Counts directive roots that begin at one source offset.
     *
     * @param root file root
     * @param offset directive hash offset
     * @return number of matching directive or error roots
     */
    private static int directiveNodesAt(@NotNull final SyntaxNode root, final int offset) {
        int count = 0;
        final ArrayDeque<SyntaxNode> nodes = new ArrayDeque<>();
        nodes.add(root);
        while (!nodes.isEmpty()) {
            final SyntaxNode node = nodes.removeLast();
            final XiniKind kind = XiniKind.of(node.kind());
            final SyntaxNode parent = node.parent();
            final XiniKind parentKind = parent == null ? null : XiniKind.of(parent.kind());
            final boolean ordinary = (XiniKindSets.DIRECTIVES.contains(node.kind()) || kind == XiniKind.ERROR)
                    && (parentKind == XiniKind.HEADER || parentKind == XiniKind.ROOT_SECTION
                    || parentKind == XiniKind.SECTION);
            final boolean conditional = XiniKindSets.CONDITIONAL_DIRECTIVES.contains(node.kind())
                    && (parentKind == XiniKind.HEADER || parentKind == XiniKind.ROOT_SECTION
                    || parentKind == XiniKind.SECTION || parentKind == XiniKind.IF_BRANCH
                    || parentKind == XiniKind.ELIF_BRANCH || parentKind == XiniKind.ELSE_BRANCH
                    || parentKind == XiniKind.CONDITIONAL_GROUP);
            if ((ordinary || conditional) && node.span().start() == offset) {
                count++;
            }
            for (final SyntaxNode child : node.children()) {
                nodes.add(child);
            }
        }
        return count;
    }

    /**
     * Tests whether a diagnostic originates from the directive parser.
     *
     * @param code diagnostic identifier
     * @return whether the code is emitted by directive parser rules
     */
    private static boolean isParserDirectiveCode(@NotNull final String code) {
        return Set.of("XINI0003", "XINI0210", "XINI0211", "XINI0212", "XINI0220", "XINI0221", "XINI0240", "XINI0242",
                "XINI1710", "XINI1711", "XINI1713", "XINI1714", "XINI1720", "XINI1725").contains(code);
    }

    /**
     * Checks one simple entry using only string operations rather than parser structure.
     *
     * @param text complete source text
     * @param parse completed XINI parse
     */
    private static void verifySimpleEntryReference(@NotNull final String text, @NotNull final XiniParse parse) {
        final String line = text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
        if (line.isEmpty() || line.indexOf('\n') >= 0
                || !line.matches("[a-z][a-z-]*( [a-z][a-z-]*)*( = [a-z][a-z-]*)?")) {
            return;
        }
        final int delimiter = line.indexOf(" = ");
        final String beforeDelimiter = delimiter < 0 ? line : line.substring(0, delimiter);
        final String[] words = beforeDelimiter.split(" ");
        final EntryView entry = new FileView(parse.tree().root()).rootSection().entries().getFirst();
        final String key = words[words.length - 1];

        assertThat(entry.keyPath().segments()).extracting(SyntaxToken::text).containsExactly(key);
        assertThat(entry.modifiers()).hasSize(words.length - 1);
        assertThat(entry.hasDelimiter()).isEqualTo(delimiter >= 0);
        final String unknown = firstUnknownModifier(words);
        if (unknown != null) {
            int offset = 0;
            for (int index = 0; index < words.length - 1 && !words[index].equals(unknown); index++) {
                offset += words[index].length() + 1;
            }
            assertThat(ParserSupport.codes(parse)).contains("XINI1300@" + offset + ".." + (offset + unknown.length()));
        }
        if (delimiter < 0) {
            final int start = line.length() - key.length();
            assertThat(ParserSupport.codes(parse)).contains("XINI0023@" + start + ".." + line.length());
        }
    }

    /**
     * Finds the first non-keyword modifier candidate before the final key.
     *
     * @param words whitespace-separated words before an optional delimiter
     * @return unknown modifier word, or {@code null} when every candidate is a keyword
     */
    @org.jetbrains.annotations.Nullable
    private static String firstUnknownModifier(@NotNull final String[] words) {
        final List<String> known = List.of("read-only", "volatile", "secret", "final", "open", "override",
                "deprecated", "required", "local");
        for (int index = 0; index < words.length - 1; index++) {
            if (!known.contains(words[index])) {
                return words[index];
            }
        }
        return null;
    }

    /**
     * Runs one XINI parse under strict framework contracts and explicit limits.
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
     * Checks XINI node cardinality, direct modifier tokens and total view access iteratively.
     *
     * @param root parsed file node
     */
    private static void verifyXiniShape(@NotNull final SyntaxNode root) {
        final List<XiniKind> fileChildren = root.children().stream()
                .map(SyntaxNode::kind).map(XiniKind::of).toList();
        assertThat(fileChildren).allMatch(
                kind -> kind == XiniKind.HEADER || kind == XiniKind.ROOT_SECTION || kind == XiniKind.SECTION);
        assertThat(fileChildren.stream().filter(kind -> kind == XiniKind.HEADER).count()).isLessThanOrEqualTo(1L);
        assertThat(fileChildren.stream().filter(kind -> kind == XiniKind.ROOT_SECTION).count())
                .isLessThanOrEqualTo(1L);
        if (fileChildren.contains(XiniKind.HEADER)) {
            assertThat(fileChildren.getFirst()).isEqualTo(XiniKind.HEADER);
        }
        if (fileChildren.contains(XiniKind.ROOT_SECTION)) {
            final int expected = fileChildren.contains(XiniKind.HEADER) ? 1 : 0;
            assertThat(fileChildren.indexOf(XiniKind.ROOT_SECTION)).isEqualTo(expected);
        }
        final ArrayDeque<SyntaxNode> remaining = new ArrayDeque<>();
        remaining.add(root);
        while (!remaining.isEmpty()) {
            final SyntaxNode node = remaining.removeLast();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.ENTRY) {
                verifyXiniEntry(node);
            }
            if (kind == XiniKind.MAP_VALUE) {
                verifyMapValue(node);
            }
            if (kind == XiniKind.CONDITIONAL_GROUP) {
                verifyConditionalGroup(node);
            }
            if (XiniKindSets.CONDITIONAL_DIRECTIVES.contains(node.kind()) || kind == XiniKind.CONDITION) {
                assertThat(node.text()).doesNotContain("\n", "\r");
            }
            if (kind == XiniKind.ENTRY || kind == XiniKind.SECTION) {
                assertThat(hasAncestor(node, XiniKind.HEADER)).isFalse();
            }
            verifyModifierPlacement(node, kind);
            verifyDirectivePlacement(node, kind);
            verifyViewAccess(node, kind);
            for (final SyntaxNode child : node.children()) {
                remaining.add(child);
            }
        }
    }

    /**
     * Checks the direct child alphabet and branch cardinality of a conditional group.
     *
     * @param group conditional group node
     */
    private static void verifyConditionalGroup(@NotNull final SyntaxNode group) {
        final List<SyntaxNode> children = group.children();
        int branches = 0;
        int endif = 0;
        for (final SyntaxNode child : children) {
            final XiniKind kind = XiniKind.of(child.kind());
            assertThat(kind).isIn(XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH,
                    XiniKind.ENDIF_DIRECTIVE);
            branches += XiniKindSets.CONDITIONAL_BRANCHES.contains(child.kind()) ? 1 : 0;
            endif += kind == XiniKind.ENDIF_DIRECTIVE ? 1 : 0;
        }
        assertThat(branches).isPositive();
        assertThat(endif).isLessThanOrEqualTo(1);
        assertThat(XiniKind.of(children.getFirst().kind())).isEqualTo(XiniKind.IF_BRANCH);
        if (endif == 1) {
            assertThat(XiniKind.of(children.getLast().kind())).isEqualTo(XiniKind.ENDIF_DIRECTIVE);
        }
    }

    /**
     * Tests whether a node has an ancestor of one declaration kind.
     *
     * @param node node whose parents are inspected
     * @param expected ancestor kind
     * @return whether the ancestor is present
     */
    private static boolean hasAncestor(@NotNull final SyntaxNode node, @NotNull final XiniKind expected) {
        SyntaxNode parent = node.parent();
        while (parent != null) {
            if (XiniKind.of(parent.kind()) == expected) {
                return true;
            }
            parent = parent.parent();
        }
        return false;
    }

    /**
     * Checks cardinality of every optional direct entry part.
     *
     * @param entry entry node
     */
    private static void verifyXiniEntry(@NotNull final SyntaxNode entry) {
        int modifiers = 0;
        int paths = 0;
        int annotations = 0;
        int equals = 0;
        int values = 0;
        for (int index = 0; index < entry.elementCount(); index++) {
            final SyntaxElement element = entry.element(index);
            final XiniKind kind = XiniKind.of(element.kind());
            modifiers += kind == XiniKind.MODIFIER_LIST ? 1 : 0;
            paths += kind == XiniKind.KEY_PATH ? 1 : 0;
            annotations += kind == XiniKind.TYPE_ANNOTATION ? 1 : 0;
            equals += kind == XiniKind.EQUALS ? 1 : 0;
            values += kind == XiniKind.PLAIN_VALUE || kind == XiniKind.STRING_VALUE
                    || kind == XiniKind.LIST_VALUE || kind == XiniKind.MAP_VALUE ? 1 : 0;
        }
        assertThat(modifiers).isLessThanOrEqualTo(1);
        assertThat(paths).isLessThanOrEqualTo(1);
        assertThat(annotations).isLessThanOrEqualTo(1);
        assertThat(equals).isLessThanOrEqualTo(1);
        assertThat(values).isLessThanOrEqualTo(1);
    }

    /**
     * Checks that a map retains only map entries, punctuation and recovered material as direct children.
     *
     * @param map parsed map node
     */
    private static void verifyMapValue(@NotNull final SyntaxNode map) {
        for (int index = 0; index < map.elementCount(); index++) {
            final XiniKind kind = XiniKind.of(map.element(index).kind());
            assertThat(kind).isIn(XiniKind.L_BRACE, XiniKind.R_BRACE, XiniKind.R_BRACKET,
                    XiniKind.MAP_ENTRY, XiniKind.ERROR, XiniKind.COMMA);
        }
    }

    /**
     * Checks that contextual modifier tokens occur only as direct children of modifier nodes.
     *
     * @param node node whose direct tokens are checked
     * @param nodeKind declaration kind of {@code node}
     */
    private static void verifyModifierPlacement(@NotNull final SyntaxNode node, @NotNull final XiniKind nodeKind) {
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token && XiniKindSets.MODIFIERS.contains(token.kind())) {
                assertThat(nodeKind).isEqualTo(XiniKind.MODIFIER);
            }
        }
    }

    /**
     * Checks that every directive is a direct item of a header or section and starts with its keyword.
     *
     * @param node possible directive parent
     * @param nodeKind declaration kind of {@code node}
     */
    private static void verifyDirectivePlacement(@NotNull final SyntaxNode node,
                                                 @NotNull final XiniKind nodeKind) {
        for (final SyntaxNode child : node.children()) {
            final XiniKind childKind = Objects.requireNonNull(XiniKind.of(child.kind()), "childKind");
            if (XiniKindSets.DIRECTIVES.contains(child.kind())) {
                assertThat(nodeKind).isIn(XiniKind.HEADER, XiniKind.ROOT_SECTION, XiniKind.SECTION,
                        XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH);
                assertThat(child.elementCount()).isPositive();
                assertThat(child.element(0)).isInstanceOfSatisfying(SyntaxToken.class,
                        token -> assertThat(XiniKindSets.DIRECTIVE_KEYWORDS.contains(token.kind())).isTrue());
            }
            if (XiniKindSets.CONDITIONAL_DIRECTIVES.contains(child.kind())) {
                assertThat(nodeKind).isIn(XiniKind.HEADER, XiniKind.ROOT_SECTION, XiniKind.SECTION,
                        XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH,
                        XiniKind.CONDITIONAL_GROUP);
                assertThat(child.elementCount()).isPositive();
            }
            if (childKind == XiniKind.HEADER) {
                assertThat(nodeKind).isEqualTo(XiniKind.FILE);
            }
        }
    }

    /**
     * Invokes every accessor of each view introduced for XINI nodes.
     *
     * @param node syntax node to cast
     * @param kind declaration kind of {@code node}
     */
    @SuppressWarnings("DataFlowIssue")
    private static void verifyViewAccess(@NotNull final SyntaxNode node, @NotNull final XiniKind kind) {
        switch (kind) {
            case HEADER -> {
                final HeaderView view = HeaderView.TYPE.cast(node);
                assertThat(view.directives()).isNotNull();
                assertThat(view.conditionalGroups()).isNotNull();
            }
            case ROOT_SECTION, SECTION -> {
                final SectionView view = SectionView.TYPE.cast(node);
                assertThat(view.conditionalGroups()).isNotNull();
            }
            case CONDITIONAL_GROUP -> {
                final ConditionalGroupView view = ConditionalGroupView.TYPE.cast(node);
                assertThat(view.branches()).isNotNull();
                assertThat(view.isClosed()).isEqualTo(view.endif() != null);
                if (node.containsError()) {
                    assertThat(view.isWellFormed()).isFalse();
                }
            }
            case IF_BRANCH, ELIF_BRANCH, ELSE_BRANCH -> {
                final ConditionalBranchView view = ConditionalBranchView.TYPE.cast(node);
                assertThat(view.branchKind()).isNotNull();
                assertThat(view.directive()).isEqualTo(view.directive());
                assertThat(view.directives()).isNotNull();
                assertThat(view.entries()).isNotNull();
                assertThat(view.functions()).isNotNull();
                assertThat(view.checks()).isNotNull();
                assertThat(view.scriptBlocks()).isNotNull();
                assertThat(view.conditionalGroups()).isNotNull();
                assertThat(view.sections()).isNotNull();
            }
            case IF_DIRECTIVE, ELIF_DIRECTIVE, ELSE_DIRECTIVE, ENDIF_DIRECTIVE -> {
                final ConditionalDirectiveView view = ConditionalDirectiveView.TYPE.cast(node);
                if (view.keyword() == null) {
                    assertThat(view.form()).isNull();
                } else {
                    assertThat(view.form()).isNotNull();
                }
                assertThat(view.condition()).isEqualTo(view.condition());
                assertThat(view.symbol()).isEqualTo(view.symbol());
                if (node.containsError()) {
                    assertThat(view.isWellFormed()).isFalse();
                }
            }
            case CONDITION -> {
                final ConditionView view = ConditionView.TYPE.cast(node);
                assertThat(view.expression()).isEqualTo(view.expression());
                if (node.containsError()) {
                    assertThat(view.isWellFormed()).isFalse();
                }
            }
            case BINARY_EXPR, PREFIX_EXPR, PAREN_EXPR, LITERAL_EXPR, SYMBOL_REF, DEFINED_EXPR -> {
                final ConditionExpressionView view = ConditionExpressionView.TYPE.cast(node);
                assertThat(view.form()).isNotNull();
                assertThat(view.operator()).isEqualTo(view.operator());
                assertThat(view.operands()).isNotNull();
                assertThat(view.literal()).isEqualTo(view.literal());
                assertThat(view.symbolParts()).isNotNull();
                assertThat(view.symbolName()).isEqualTo(view.symbolName());
            }
            case XINI_DIRECTIVE -> {
                final XiniDirectiveView view = XiniDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.version()).isEqualTo(view.version());
            }
            case MODULE_DIRECTIVE -> {
                final ModuleDirectiveView view = ModuleDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.name()).isEqualTo(view.name());
            }
            case INCLUDE_DIRECTIVE -> {
                final IncludeDirectiveView view = IncludeDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.isOptional()).isEqualTo(view.isOptional());
                assertThat(view.path()).isEqualTo(view.path());
                assertThat(view.trailing()).isNotNull();
            }
            case SCRIPTS_DIRECTIVE -> {
                final ScriptsDirectiveView view = ScriptsDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.mode()).isEqualTo(view.mode());
            }
            case DEFINE_DIRECTIVE -> {
                final DefineDirectiveView view = DefineDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.name()).isEqualTo(view.name());
                assertThat(view.body()).isNotNull();
            }
            case UNDEF_DIRECTIVE -> {
                final UndefDirectiveView view = UndefDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.name()).isEqualTo(view.name());
            }
            case ERROR_DIRECTIVE, WARNING_DIRECTIVE -> {
                final MessageDirectiveView view = MessageDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.isError()).isEqualTo(view.isError());
                assertThat(view.message()).isEqualTo(view.message());
            }
            case REGION_DIRECTIVE, ENDREGION_DIRECTIVE -> {
                final RegionDirectiveView view = RegionDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.isEnd()).isEqualTo(view.isEnd());
                assertThat(view.label()).isEqualTo(view.label());
            }
            case RESERVED_DIRECTIVE -> {
                final ReservedDirectiveView view = ReservedDirectiveView.TYPE.cast(node);
                verifyDirectiveView(view);
                assertThat(view.isWellFormed()).isFalse();
            }
            case MODIFIER -> {
                final ModifierView view = ModifierView.TYPE.cast(node);
                assertThat(view.nameToken()).isEqualTo(view.nameToken());
                assertThat(view.name()).isEqualTo(view.name());
                assertThat(view.keyword()).isEqualTo(view.keyword());
                assertThat(view.hasArguments()).isEqualTo(view.hasArguments());
                assertThat(view.arguments()).isNotNull();
                assertThat(view.isWellFormed()).isEqualTo(view.isWellFormed());
            }
            case MODIFIER_ARGUMENT -> {
                final ModifierArgumentView view = ModifierArgumentView.TYPE.cast(node);
                assertThat(view.isQuoted()).isEqualTo(view.isQuoted());
                assertThat(view.quotedToken()).isEqualTo(view.quotedToken());
                assertThat(view.nameTokens()).isNotNull();
            }
            case KEY_PATH -> {
                final KeyPathView view = KeyPathView.TYPE.cast(node);
                assertThat(view.segments()).isNotNull();
                assertThat(view.isWellFormed()).isEqualTo(view.isWellFormed());
            }
            case SECTION_PATH -> {
                final SectionPathView view = SectionPathView.TYPE.cast(node);
                assertThat(view.segments()).isNotNull();
                assertThat(view.isWellFormed()).isEqualTo(view.isWellFormed());
            }
            case TYPE_ANNOTATION -> {
                final TypeAnnotationView view = TypeAnnotationView.TYPE.cast(node);
                assertThat(view.type()).isEqualTo(view.type());
                assertThat(view.isWellFormed()).isEqualTo(view.isWellFormed());
            }
            case TYPE_REFERENCE -> {
                final TypeReferenceView view = TypeReferenceView.TYPE.cast(node);
                assertThat(view.qualifier()).isNotNull();
                assertThat(view.nameToken()).isEqualTo(view.nameToken());
                assertThat(view.name()).isEqualTo(view.name());
                assertThat(view.hasArguments()).isEqualTo(view.hasArguments());
                assertThat(view.arguments()).isNotNull();
                assertThat(view.optionalMarks()).isGreaterThanOrEqualTo(0);
            }
            case STRING_VALUE -> {
                final StringValueView view = StringValueView.TYPE.cast(node);
                assertThat(view.token()).isEqualTo(view.token());
                assertThat(view.form()).isEqualTo(view.form());
                assertThat(view.rawText()).isNotNull();
            }
            case LIST_VALUE -> {
                final ListValueView view = ListValueView.TYPE.cast(node);
                assertThat(view.elements()).isNotNull();
                assertThat(view.isClosed()).isEqualTo(view.isClosed());
            }
            case MAP_VALUE -> {
                final MapValueView view = MapValueView.TYPE.cast(node);
                assertThat(view.entries()).isNotNull();
                assertThat(view.isClosed()).isEqualTo(view.isClosed());
            }
            case MAP_ENTRY -> {
                final MapEntryView view = MapEntryView.TYPE.cast(node);
                assertThat(view.keyToken()).isEqualTo(view.keyToken());
                assertThat(view.isQuotedKey()).isEqualTo(view.isQuotedKey());
                assertThat(view.hasDelimiter()).isEqualTo(view.hasDelimiter());
                assertThat(view.value()).isEqualTo(view.value());
            }
            default -> {
                // No XINI-specific view belongs to this node kind.
            }
        }
    }

    /**
     * Invokes the total common directive accessors.
     *
     * @param view directive view to inspect
     */
    private static void verifyDirectiveView(@NotNull final DirectiveView view) {
        assertThat(view.keyword()).isEqualTo(view.keyword());
        assertThat(view.arguments()).isNotNull();
        assertThat(view.isWellFormed()).isEqualTo(view.isWellFormed());
        assertThat(view.toString()).doesNotContain("\n");
    }

    /**
     * Checks one bounded text prefix without sharing parser implementation logic.
     *
     * @param profile selected loader profile
     * @param text complete prefix text
     */
    private static void verify(@NotNull final XiniProfile profile, @NotNull final String text) throws Exception {
        Invariants.lossless(input -> ParserSupport.parse(profile, input).tree()).check(text);
        Invariants.rangeConsistency(input -> ParserSupport.parse(profile, input).tree()).check(text);
        final Diagnostics strictDiagnostics = Diagnostics.create();
        assertThat(ParserSupport.strict(profile, SyntaxLimits.defaults()).parse(
                ParserSupport.unit(text), strictDiagnostics, Cancellation.NONE).text()).isEqualTo(text);

        final XiniParse first = ParserSupport.parse(profile, text);
        final XiniParse second = ParserSupport.parse(profile, text);
        final SyntaxLimits boundedLimits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final XiniParse bounded = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(profile)
                .withLimits(boundedLimits)).parse(ParserSupport.unit(text));
        final Diagnostics shallowDiagnostics = Diagnostics.create();
        assertThat(ParserSupport.strict(profile, boundedLimits.withMaxModeDepth(1)).parse(
                ParserSupport.unit(text), shallowDiagnostics, Cancellation.NONE).text()).isEqualTo(text);
        assertThat(first.tree().text()).isEqualTo(text);
        assertThat(ParserSupport.dump(first)).isEqualTo(ParserSupport.dump(second));
        assertThat(ParserSupport.dump(bounded)).isEqualTo(ParserSupport.dump(first));
        assertThat(first.diagnostics()).isEqualTo(second.diagnostics());
        assertThat(first.diagnostics()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));

        final SyntaxNode file = first.tree().root();
        final List<XiniKind> children = file.children().stream().map(SyntaxNode::kind).map(XiniKind::of).toList();
        assertThat(children).allMatch(
                kind -> kind == XiniKind.ROOT_SECTION || kind == XiniKind.SECTION);
        assertThat(children.stream().filter(kind -> kind == XiniKind.ROOT_SECTION).count()).isLessThanOrEqualTo(1L);
        if (children.contains(XiniKind.ROOT_SECTION)) {
            assertThat(children.getFirst()).isEqualTo(XiniKind.ROOT_SECTION);
        }
        verifyEntryParts(file);
    }

    /**
     * Decodes one committed XINI-level Jazzer input and checks its named parser shape.
     *
     * @param name resource name below the XINI fuzz target input directory
     * @param text expected decoded source text
     * @param expectedFragments literal tree or diagnostic fragments reached by the seed
     * @throws IOException if the committed resource cannot be read
     */
    private static void assertXiniSeed(@NotNull final String name, @NotNull final String text,
                                       @NotNull final String... expectedFragments) throws IOException {
        final byte[] data = xiniSeed(name);
        final StringBuilder decodedText = new StringBuilder();
        for (final byte datum : data) {
            decodedText.append(ATOMS[Byte.toUnsignedInt(datum) % ATOMS.length]);
        }
        final XiniParse parse = ParserSupport.parseXini(decodedText.toString());

        assertThat(decodedText).hasToString(text);
        final String description = ParserSupport.dump(parse) + '\n' + String.join("\n", ParserSupport.codes(parse));
        assertThat(description).contains(expectedFragments);
    }

    /**
     * Decodes one committed Jazzer input and checks its deliberately named parser shape.
     *
     * @param name resource name below the fuzz target input directory
     * @param profile expected loader profile
     * @param text expected decoded source text
     * @param expectedFragments literal tree or diagnostic fragments reached by the seed
     * @throws IOException if the committed resource cannot be read
     */
    private static void assertSeed(@NotNull final String name, @NotNull final XiniProfile profile,
                                   @NotNull final String text,
                                   @NotNull final String... expectedFragments) throws IOException {
        final byte[] data = seed(name);
        final XiniProfile decodedProfile = XiniProfile.values()[Byte.toUnsignedInt(data[0]) % 3];
        final StringBuilder decodedText = new StringBuilder();
        for (int index = 1; index < data.length; index++) {
            decodedText.append(ATOMS[Byte.toUnsignedInt(data[index]) % ATOMS.length]);
        }
        final XiniParse parse = ParserSupport.parse(decodedProfile, decodedText.toString());

        assertThat(decodedProfile).isEqualTo(profile);
        assertThat(decodedText).hasToString(text);
        final String description = ParserSupport.dump(parse) + '\n' + String.join("\n", ParserSupport.codes(parse));
        assertThat(description).contains(expectedFragments);
    }

    /**
     * Reads one committed fuzz resource without loading the Jazzer driver.
     *
     * @param name resource name below the fuzz target input directory
     * @return exact fuzz input bytes
     * @throws IOException if the committed resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "XiniLanguageFuzzTestInputs/iniParserInvariants/" + name;
        final InputStream stream = XiniLanguageFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(stream, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Reads one committed XINI fuzz resource without loading the Jazzer driver.
     *
     * @param name resource name below the XINI fuzz target input directory
     * @return exact fuzz input bytes
     * @throws IOException if the committed resource cannot be read
     */
    @NotNull
    private static byte[] xiniSeed(@NotNull final String name) throws IOException {
        final String resource = "XiniLanguageFuzzTestInputs/xiniParserInvariants/" + name;
        final InputStream stream = XiniLanguageFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(stream, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Verifies that recovery cannot duplicate one of the three optional entry parts.
     *
     * @param root parsed file node to traverse iteratively
     */
    private static void verifyEntryParts(@NotNull final SyntaxNode root) {
        final ArrayDeque<SyntaxNode> remaining = new ArrayDeque<>();
        remaining.add(root);
        while (!remaining.isEmpty()) {
            final SyntaxNode node = remaining.removeLast();
            final List<SyntaxNode> nodeChildren = node.children();
            if (XiniKind.of(node.kind()) == XiniKind.ENTRY) {
                final List<XiniKind> parts = nodeChildren.stream().map(SyntaxNode::kind).map(XiniKind::of).toList();
                assertThat(parts.stream().filter(kind -> kind == XiniKind.KEY_TEXT).count()).isLessThanOrEqualTo(1L);
                assertThat(parts.stream().filter(kind -> kind == XiniKind.EQUALS || kind == XiniKind.COLON).count())
                        .isLessThanOrEqualTo(1L);
                assertThat(parts.stream().filter(kind -> kind == XiniKind.PLAIN_VALUE).count()).isLessThanOrEqualTo(1L);
            }
            for (final SyntaxNode child : nodeChildren) {
                remaining.add(child);
            }
        }
    }
}
