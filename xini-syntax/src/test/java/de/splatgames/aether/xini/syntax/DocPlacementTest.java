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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies where documentation comments of the data level may stand.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class DocPlacementTest {

    @Test
    @DisplayName("a doc comment directly above a declaration is accepted")
    void acceptsDeclarations() {
        assertAll(
                () -> assertProblems("/// d\na = 1\n"),
                () -> assertProblems("/// d\n\"a b\".c = 1\n"),
                () -> assertProblems("/// d\nsecret read-only a = 1\n"),
                () -> assertProblems("/// d\n[s]\n"),
                () -> assertProblems("/// d\nsecret [s]\n"),
                () -> assertProblems("/// d\nfn f() = 1\n"),
                () -> assertProblems("/// d\ncheck c = true\n"),
                () -> assertProblems("/// d\nunit T: long {\n  /// d\n  t = 1,\n  /// d\n  s = 2t\n}\n"),
                () -> assertProblems("/// d\npub unit T: long { t = 1, s = 2t }\n"),
                () -> assertProblems("/// d\n#define A 1\n"),
                () -> assertProblems("/// d\n; note\n/// e\n# note\na = 1\n"),
                () -> assertProblems("//! f\n/// d\na = 1\n"),
                () -> assertProblems("//! f\n#module m\n//! g\n[s]\n"));
    }

    @Test
    @DisplayName("a doc comment above nothing documentable is an error that says what to do")
    void reportsDanglingRuns() {
        assertAll(
                () -> assertProblems("/// d\n", "XINI0100@0..5 a doc comment stands before a declaration"),
                () -> assertProblems("/// d\n/// e\n\na = 1\n",
                        "XINI0100@0..5 remove the blank line between the doc comment and its declaration"),
                () -> assertProblems("/// d\n \t\n/// e\na = 1\n",
                        "XINI0100@0..5 remove the blank line between the doc comment and its declaration"),
                () -> assertProblems("/// d\n#include \"x.ini\"\n",
                        "XINI0100@0..5 a directive takes no doc comment"),
                () -> assertProblems("#if A\na = 1\n/// d\n#endif\n",
                        "XINI0100@12..17 a directive takes no doc comment"),
                () -> assertProblems("/// d\n#module m\n",
                        "XINI0100@0..5 document the file with `//!` in the header"),
                () -> assertProblems("/// d\nscript {\n}\n",
                        "XINI0100@0..5 a doc comment stands before a declaration"),
                () -> assertProblems("unit T: long {\n  t = 1\n  /// d\n}\n",
                        "XINI0100@25..30 a doc comment stands before a declaration"),
                () -> assertProblems("unit T: long {\n  t = 1\n  /// d\n  , s = 2t\n}\n",
                        "XINI0100@25..30 a doc comment stands before a declaration"));
    }

    @Test
    @DisplayName("a doc comment inside a list or a map points to the key")
    void reportsElements() {
        final String help = " an element of a value takes no doc comment; document the key that holds it";
        assertAll(
                () -> assertProblems("a = [\n/// d\n1]\n", "XINI0100@6..11" + help),
                () -> assertProblems("a = [\n1\n/// d\n]\n", "XINI0100@8..13" + help),
                () -> assertProblems("a = {\n/// d\nk = 1\n}\n", "XINI0100@6..11" + help),
                () -> assertProblems("a = [[\n/// d\n\n/// e\n1]]\n", "XINI0100@7..12" + help,
                        "XINI0100@14..19" + help));
    }

    @Test
    @DisplayName("an open list, map or unit list keeps its one diagnostic")
    void staysQuietInOpenValues() {
        assertAll(
                () -> assertCodes("a = [\n/// d\n1\n", "XINI1010"),
                () -> assertCodes("a = [\n/// d\n", "XINI1010"),
                () -> assertCodes("a = [1\n/// d\nb = [2]\n//! f\n", "XINI1010"),
                () -> assertCodes("a = {\n//! d\n", "XINI1010"),
                () -> assertCodes("unit T: long {\n  t = 1\n/// d\na = 1\n", "XINI1120"));
    }

    @Test
    @DisplayName("a file doc behind the header is one error for each stretch")
    void reportsFileDocs() {
        final String help = " move the `//!` lines above the first section or declaration";
        assertAll(
                () -> assertProblems("a = 1\n//! f\n//! g\nb = 2\n//! h\n", "XINI0101@6..11" + help,
                        "XINI0101@24..29" + help),
                () -> assertProblems("a = [\n//! f\n1]\n", "XINI0101@6..11" + help),
                () -> assertProblems("[s]\n//! f\n/// d\na = 1\n", "XINI0101@4..9" + help));
    }

    @Test
    @DisplayName("the file doc stands before every other documentation and outside every condition")
    void reportsFileDocsAfterOtherDocs() {
        final String top = " move the `//!` lines to the top of the file, before any `///` line";
        final String branch = " move the `//!` lines out of the condition to the top of the file";
        assertAll(
                () -> assertProblems("/// d\n//! f\nk = 1\n", "XINI0101@6..11" + top),
                () -> assertProblems("/// d\n//! f\n[s]\nz = 1\n", "XINI0101@6..11" + top),
                () -> assertProblems("//! a\n/// d\n//! b\nk = 1\n", "XINI0101@12..17" + top),
                () -> assertProblems("/// d\n\n//! f\nk = 1\n",
                        "XINI0100@0..5 remove the blank line between the doc comment and its declaration",
                        "XINI0101@7..12" + top),
                () -> assertProblems("#if true\n//! f\nk = 1\n#endif\n", "XINI0101@9..14" + branch),
                () -> assertProblems("#ifdef A\n#else\n//! f\nk = 1\n#endif\n", "XINI0101@15..20" + branch),
                () -> assertProblems("/// d\n#define A 1\n//! f\nk = 1\n", "XINI0101@18..23" + top),
                () -> assertProblems("#if true\n#endif\n//! f\nk = 1\n"));
    }

    @Test
    @DisplayName("a documented unit stands alone on its line")
    void reportsSharedLines() {
        assertAll(
                () -> assertProblems("unit T: long {\n/// d\nt = 1, s = 2t, m = 3s\n}\n",
                        "XINI0102@28..29 put `s` on its own line after the doc comment"),
                () -> assertProblems("unit T: long {\n/// d\nt = 1, ; note\ns = 2t, m = 3s\n}\n"),
                () -> assertProblems("/// d\nunit T: long { t = 1, s = 2t }\n"));
    }

    @Test
    @DisplayName("a doc comment above a broken line keeps the line's one diagnostic")
    void keepsBrokenLines() {
        assertCodes("/// d\n= 1\n", "XINI0024");
    }

    @Test
    @DisplayName("every diagnostic has the message of its code")
    void messages() {
        assertThat(ParserSupport.messages(parse("/// d\n\na = 1\n//! f\nunit T: long {\n/// d\nt = 1, s = 2t\n}\n")))
                .containsExactly("XINI0100@0..5 this doc comment documents nothing",
                        "XINI0101@13..18 a file doc stands in the header",
                        "XINI0102@47..48 a doc comment documents one member, and `s` shares its line");
    }

    @Test
    @DisplayName("without documentation comments a doc line names the version that has them")
    void namesTheVersion() {
        final String old = " comments outside scripts start with `#` or `;`";
        final String version = " documentation comments need `#xini 1.1`";
        assertAll(
                () -> assertThat(helps(ParserSupport.parseXini("/// d\na = 1\n")))
                        .containsExactly("XINI0029@0..3" + old + version, "XINI0023@4..5"),
                () -> assertThat(helps(ParserSupport.parseXini("  //! d\na = 1\n")))
                        .containsExactly("XINI0029@2..5" + old + version, "XINI0023@6..7"),
                () -> assertThat(helps(ParserSupport.parseXini("//// d\n")))
                        .containsExactly("XINI0029@0..4" + old, "XINI0023@5..6"),
                () -> assertThat(helps(ParserSupport.parseXini("// d\n")))
                        .containsExactly("XINI0029@0..2" + old, "XINI0023@3..4"),
                () -> assertThat(helps(parse("//// d\n")))
                        .containsExactly("XINI0029@0..4" + old, "XINI0023@5..6"),
                () -> assertThat(helps(XiniLanguage.library().parse(ParserSupport.unit("a = 1\n/// d\n"))))
                        .noneMatch(help -> help.contains("1.1")));
    }

    @Test
    @Timeout(60)
    @DisplayName("a hundred thousand doc lines take linear time in every place")
    void scalesWithTheFile() {
        assertThat(parse("/// d\n".repeat(100_000) + "a = 1\n").diagnostics()).isEmpty();
        assertThat(parse("/// d\n\n".repeat(100_000) + "a = 1\n").diagnostics()).hasSize(100_000);
        assertThat(parse("a = [\n" + "/// d\n1,\n".repeat(100_000) + "]\n").diagnostics()).hasSize(100_000);
        assertThat(parse("a = [\n" + "/// d\n1,\n".repeat(100_000)).diagnostics()).hasSize(1);
        assertThat(parse("unit T: long {\n" + "/// d\nt = 1,\n".repeat(50_000) + "}\n").diagnostics())
                .noneMatch(diagnostic -> diagnostic.code().id().startsWith("XINI010"));
    }

    @Test
    @DisplayName("a doc comment in nested lists up to the limit stays bounded")
    void handlesNesting() {
        final String text = "a = " + "[".repeat(300) + "\n/// d\n1" + "]".repeat(300) + "\n";
        final XiniParse parse = parse(text);

        assertThat(parse.tree().text()).isEqualTo(text);
        assertThat(parse.hasErrors()).isTrue();
    }

    @Test
    @DisplayName("the check observes cancellation")
    void observesCancellation() {
        final String text = "/// d\n".repeat(20_000) + "a = 1\n";
        final int last = polls(XiniParseOptions.defaults().withDocComments(true), text);
        assertThat(last).isGreaterThan(polls(XiniParseOptions.defaults(), text.replace('/', ';')));
        for (int poll = last - 5; poll < last; poll++) {
            final int stop = poll;
            final AtomicInteger polls = new AtomicInteger();
            assertThatThrownBy(() -> XiniLanguage.xini(XiniParseOptions.defaults().withDocComments(true))
                    .parse(ParserSupport.unit(text), () -> polls.incrementAndGet() > stop))
                    .isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Counts how often one parse asks for cancellation.
     *
     * @param options parse options
     * @param text complete source text
     * @return the number of polls
     */
    private static int polls(@NotNull final XiniParseOptions options, @NotNull final String text) {
        final AtomicInteger polls = new AtomicInteger();
        final XiniParse parse = XiniLanguage.xini(options).parse(ParserSupport.unit(text), () -> {
            polls.incrementAndGet();
            return false;
        });
        assertThat(parse.diagnostics()).isEmpty();
        return polls.get();
    }

    /**
     * Verifies codes, positions and help texts of one text.
     *
     * @param text complete source text
     * @param expected one row for each diagnostic
     */
    private static void assertProblems(@NotNull final String text, @NotNull final String... expected) {
        final XiniParse parse = parse(text);
        assertThat(helps(parse)).as(text).containsExactly(expected);
        assertThat(parse.tree().text()).isEqualTo(text);
    }

    /**
     * Verifies the codes of one text.
     *
     * @param text complete source text
     * @param expected expected codes in source order
     */
    private static void assertCodes(@NotNull final String text, @NotNull final String... expected) {
        assertThat(parse(text).diagnostics()).as(text).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly(expected);
    }

    /**
     * Renders every diagnostic with its code, range and help texts.
     *
     * @param parse completed parse
     * @return one row for each diagnostic
     */
    @NotNull
    private static List<String> helps(@NotNull final XiniParse parse) {
        return parse.diagnostics().stream().map(DocPlacementTest::row).toList();
    }

    /**
     * Renders one diagnostic with its help texts.
     *
     * @param diagnostic diagnostic to render
     * @return code, range and help texts
     */
    @NotNull
    private static String row(@NotNull final Diagnostic diagnostic) {
        final StringBuilder result = new StringBuilder(diagnostic.code().id()).append('@')
                .append(diagnostic.anchorSpan().start()).append("..").append(diagnostic.anchorSpan().end());
        diagnostic.notes().forEach(help -> result.append(" ").append(help.message().toPlainString()));
        return result.toString();
    }

    /**
     * Parses a text with documentation comments.
     *
     * @param text complete source text
     * @return the completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini(XiniParseOptions.defaults().withDocComments(true)).parse(ParserSupport.unit(text));
    }
}
