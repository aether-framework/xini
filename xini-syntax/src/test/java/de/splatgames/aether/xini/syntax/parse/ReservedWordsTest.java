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

import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the complete reserved-word inventory and all syntax-only exemptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReservedWordsTest {

    /**
     * Pins the later-version and guiding spelling sets in their specified order.
     */
    @Test
    @DisplayName("reserved spelling inventories are complete and disjoint")
    void inventoriesAreComplete() {
        assertThat(ReservedWords.SPELLINGS_LATER).containsExactly(
                "trait", "where", "dyn", "mod", "static", "macro", "hook", "on", "action", "priv", "crate");
        assertThat(ReservedWords.SPELLINGS_GUIDING).containsExactly(
                "null", "nil", "var", "val", "new", "class", "interface", "void", "ref", "move",
                "unsafe", "byte", "short", "async", "await", "yield", "try", "catch", "throw");
        assertThat(ReservedWords.SPELLINGS_LATER)
                .doesNotContainAnyElementsOf(ReservedWords.SPELLINGS_GUIDING);
    }

    /**
     * Classifies every canonical spelling from its raw token range and remains case-sensitive.
     */
    @Test
    @DisplayName("classification uses exact case-sensitive token spellings")
    void classifiesRawTokens() {
        for (final String spelling : ReservedWords.SPELLINGS_LATER) {
            final TokenBuffer tokens = tokens(spelling);
            final int index = wordIndex(tokens, spelling);
            assertThat(ReservedWords.classify(tokens, index)).as(spelling).isEqualTo(ReservedWords.LATER);
            assertThat(ReservedWords.spelling(tokens, index)).isEqualTo(spelling);
        }
        for (final String spelling : ReservedWords.SPELLINGS_GUIDING) {
            final TokenBuffer tokens = tokens(spelling);
            final int index = wordIndex(tokens, spelling);
            assertThat(ReservedWords.classify(tokens, index)).as(spelling).isEqualTo(ReservedWords.GUIDING);
            assertThat(ReservedWords.spelling(tokens, index)).isEqualTo(spelling);
        }
        for (final String spelling : List.of("Null", "NULL", "nullable", "classy", "traits")) {
            final TokenBuffer tokens = tokens(spelling);
            final int index = wordIndex(tokens, spelling);
            assertThat(ReservedWords.classify(tokens, index)).as(spelling).isEqualTo(ReservedWords.NONE);
            assertThat(ReservedWords.spelling(tokens, index)).isEmpty();
        }
    }

    /**
     * Turns the three scoping words into guiding words at language version 1.1 and leaves every other word alone.
     */
    @Test
    @DisplayName("version 1.1 reports priv, crate and static with guidance")
    void versionOneOneGuidesScopingWords() {
        assertThat(ReservedWords.SPELLINGS_GUIDING_FROM_1_1).containsExactly("priv", "crate", "static");
        for (final String spelling : List.of("priv", "crate", "static")) {
            final TokenBuffer tokens = tokens(spelling);
            final int index = wordIndex(tokens, spelling);
            assertThat(ReservedWords.classify(tokens, index, false)).as(spelling).isEqualTo(ReservedWords.LATER);
            assertThat(ReservedWords.classify(tokens, index, true)).as(spelling).isEqualTo(ReservedWords.GUIDING);
        }
        for (final String spelling : List.of("trait", "action", "on")) {
            final TokenBuffer tokens = tokens(spelling);
            assertThat(ReservedWords.classify(tokens, wordIndex(tokens, spelling), true)).as(spelling)
                    .isEqualTo(ReservedWords.LATER);
        }
        final TokenBuffer guiding = tokens("null");
        assertThat(ReservedWords.classify(guiding, wordIndex(guiding, "null"), true)).isEqualTo(ReservedWords.GUIDING);
        final TokenBuffer plain = tokens("plain");
        assertThat(ReservedWords.classify(plain, wordIndex(plain, "plain"), true)).isEqualTo(ReservedWords.NONE);
        assertThat(ReservedWords.help("priv")).isEqualTo("items are private unless marked `pub`; remove `priv`");
        assertThat(ReservedWords.help("crate"))
                .isEqualTo("XINI has no crates; a named file is the unit: write `app.base::Name`");
        assertThat(ReservedWords.help("static"))
                .isEqualTo("write `const` for a constant; XINI has no mutable global state");
    }

    /**
     * Verifies every near miss remains an ordinary identifier rather than a case-insensitive or prefix match.
     */
    @Test
    @DisplayName("every one-letter, case and suffix mutation remains ordinary")
    void rejectsEveryNearMiss() {
        for (final String spelling : ReservedWords.SPELLINGS_LATER) {
            assertNearMisses(spelling);
        }
        for (final String spelling : ReservedWords.SPELLINGS_GUIDING) {
            assertNearMisses(spelling);
        }
    }

    /**
     * Pins fixed repair guidance without incorporating source-derived text.
     */
    @Test
    @DisplayName("guiding spellings map to fixed repair guidance")
    void suppliesGuidance() {
        assertThat(ReservedWords.help("null")).isEqualTo("there is no null; use `T?` with `None`");
        assertThat(ReservedWords.help("nil")).isEqualTo("there is no null; use `T?` with `None`");
        assertThat(ReservedWords.help("var")).isEqualTo("write `let` or `let mut`");
        assertThat(ReservedWords.help("val")).isEqualTo("write `let` or `let mut`");
        assertThat(ReservedWords.help("new"))
                .isEqualTo("construct with `Type { field: value }` or `Type::name(...)`");
        assertThat(ReservedWords.help("class")).isEqualTo("use `struct`, `enum` and `impl`");
        assertThat(ReservedWords.help("interface")).isEqualTo("use `struct`, `enum` and `impl`");
        assertThat(ReservedWords.help("void")).isEqualTo("omit `-> T`; the unit type is `()`");
        for (final String spelling : List.of("ref", "move", "&", "*")) {
            assertThat(ReservedWords.help(spelling)).as(spelling)
                    .isEqualTo("XINI has value semantics; no reference is needed here");
        }
        assertThat(ReservedWords.help("unsafe")).isEqualTo("scripts have no unsafe code; remove `unsafe`");
        assertThat(ReservedWords.help("byte")).isEqualTo("write `i8` / `i16` (or `u8` for raw bytes)");
        assertThat(ReservedWords.help("short")).isEqualTo("write `i8` / `i16` (or `u8` for raw bytes)");
    }

    /**
     * Reports reserved names in an expression while exempting an exact symbol-shaped body and preserving anchors.
     */
    @Test
    @DisplayName("symbol-shaped reserved bodies are data while anchor words retain anchor syntax")
    void exemptsSymbolShapedBodies() {
        for (final String body : List.of("null", "match", "let", "os.null", "match.x.impl", "xini.impl")) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(parsed.diagnostics()).as(body).isEmpty();
            assertThat(parsed.dump()).as(body).contains("NAME_EXPR@");
        }
        for (final String body : List.of("self", "super", "root")) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(parsed.diagnostics()).as(body).isEmpty();
            assertThat(parsed.dump()).as(body).contains("ANCHOR_EXPR@");
        }

        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "x = ${ null + var + trait + x as T + nil + void + class + mod }\n");
        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2106", "XINI2106", "XINI2105", "XINI2107",
                "XINI2106", "XINI2106", "XINI2106", "XINI2105");
    }

    /**
     * Distinguishes symbol-shaped fields from anchors and larger expressions.
     */
    @Test
    @DisplayName("reserved field spellings are exempt only in symbol-shaped chains")
    void classifiesFieldContexts() {
        final List<String> accepted = List.of("a.null.b + 1", "Null + NULL + nullable + classy");
        for (final String body : accepted) {
            assertThat(ScriptParseSupport.parse("x = ${ " + body + " }\n").diagnostics()).as(body).isEmpty();
        }

        final List<String> rejected = List.of("self.trait", "null.a + 1", "os . null");
        for (final String body : rejected) {
            assertThat(ScriptParseSupport.parse("x = ${ " + body + " }\n").diagnostics()).as(body)
                    .singleElement().satisfies(diagnostic -> assertThat(diagnostic).matches("XINI210[56]@.*"));
        }
    }

    /**
     * Reports guiding and later words in every structured name position.
     */
    @Test
    @DisplayName("reserved words are checked in expressions, declarations, patterns and types")
    void reportsEveryNameContext() {
        final String text = "script { fn trait(short: short) -> int = short; "
                + "struct S { class: int } enum E { byte } type null = mod; "
                + "use app.where::unsafe as crate; }\n"
                + "x = ${ let byte = 1; match value { Point { class: var } => var, mod => 0 } }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2105", "XINI2106", "XINI2106", "XINI2106", "XINI2106", "XINI2106",
                "XINI2106", "XINI2105", "XINI2105", "XINI2106", "XINI2105", "XINI2106",
                "XINI2106", "XINI2106", "XINI2106", "XINI2105");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports foreign unary and cast syntax once at each operator.
     */
    @Test
    @DisplayName("reserved unary and cast forms have one diagnostic per operator")
    void reportsForeignOperators() {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "x = ${ &a + *b + &&c + value as List<u8> }\n");

        assertThat(parsed.diagnostics()).extracting(value -> value.substring(0, 8)).containsExactly(
                "XINI2106", "XINI2106", "XINI2106", "XINI2107");
    }

    /**
     * Gives the general help wherever the text before the dot is not a plain dotted path, so that no help names a
     * path that the file does not have.
     */
    @Test
    @DisplayName("a receiver that is not a plain dotted path gets the general help")
    void generalHelpForOtherReceivers() {
        for (final String body : List.of("1.type", "1e3.on", "1.class", "a::b.type", "a::b.on", "a::b.c.type",
                "true.on", "x .b.on", "f().type", "a[0].b?.on")) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(helps(parsed)).as(body)
                    .isNotEmpty()
                    .noneMatch(help -> help.matches("write \\S*\\.\".*"));
        }
        for (final String body : List.of("self.on", "root.relay.type", "self.a.class")) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(helps(parsed)).as(body)
                    .anyMatch(help -> help.startsWith("write " + body.substring(0, body.lastIndexOf('.')) + ".\""));
        }
    }

    /**
     * Pins one general help for a core word and for a reserved word.
     */
    @Test
    @DisplayName("core and reserved words share one general help")
    void oneGeneralHelp() {
        for (final String body : List.of("1.type", "1.on")) {
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
            assertThat(helps(parsed)).as(body).contains("write a different name, or a quoted segment for a key");
        }
    }

    /**
     * Returns the text of every help that a parse reported, in report order.
     *
     * @param parsed completed fixture
     * @return help texts
     */
    @NotNull
    private static List<String> helps(@NotNull final ScriptParseSupport.Parsed parsed) {
        return parsed.reported().stream()
                .flatMap(diagnostic -> diagnostic.notes().stream())
                .filter(note -> note.kind() == NoteKind.HELP)
                .map(note -> note.message().toPlainString())
                .toList();
    }

    /**
     * Asserts the three required mutation families for one canonical spelling.
     *
     * @param spelling canonical reserved spelling
     */
    private static void assertNearMisses(@NotNull final String spelling) {
        final char replacement = spelling.charAt(0) == 'z' ? 'y' : 'z';
        assertOrdinary(replacement + spelling.substring(1));
        assertOrdinary(spelling.toUpperCase(Locale.ROOT));
        assertOrdinary(spelling + 'x');
    }

    /**
     * Asserts one spelling is classified as an ordinary identifier.
     *
     * @param spelling candidate ordinary spelling
     */
    private static void assertOrdinary(@NotNull final String spelling) {
        final TokenBuffer tokens = tokens(spelling);
        final int index = wordIndex(tokens, spelling);
        assertThat(ReservedWords.classify(tokens, index)).as(spelling).isEqualTo(ReservedWords.NONE);
        assertThat(ReservedWords.spelling(tokens, index)).as(spelling).isEmpty();
    }

    /**
     * Tokenizes one spelling inside a computed body so it remains a single script word.
     *
     * @param spelling word spelling
     * @return complete token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String spelling) {
        final XiniLexer lexer = XiniLexer.xini();
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(lexer.initialModes())
                .withContractPolicy(GrammarBugPolicy.THROW);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("reserved.xini", "x = ${ " + spelling + " }\n"));
        return Tokenizer.tokenize(unit, XiniKind.VOCABULARY, lexer.lexer(), options);
    }

    /**
     * Finds one exact word token in a reserved-word fixture.
     *
     * @param tokens token buffer
     * @param spelling expected spelling
     * @return raw token index
     * @throws AssertionError if the spelling is absent
     */
    private static int wordIndex(@NotNull final TokenBuffer tokens, @NotNull final String spelling) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.textEquals(index, spelling)) {
                return index;
            }
        }
        throw new AssertionError("fixture has no requested word token");
    }
    @Test
    @DisplayName("the reserved words of the kinds are the script keywords and the words the parser reports")
    void oneSourceForReservedSpellings() {
        final Set<String> expected = new HashSet<>(ReservedWords.SPELLINGS_LATER);
        expected.addAll(ReservedWords.SPELLINGS_GUIDING);
        for (final XiniKind kind : XiniKind.values()) {
            final String text = kind.spec().fixedText();
            if (text != null && XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind())) {
                expected.add(text);
            }
        }
        assertThat(XiniKindSets.SCRIPT_RESERVED_WORDS).containsExactlyInAnyOrderElementsOf(expected);
    }

}
