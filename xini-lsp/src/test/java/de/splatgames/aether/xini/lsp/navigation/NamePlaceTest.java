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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that references and colours take the place of a name from the syntax tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NamePlaceTest {

    /**
     * The open document.
     */
    private static final String ROOT = "file:///w/place.xini";

    /**
     * The included file.
     */
    private static final String LIB = "file:///w/lib.xini";

    /**
     * The head of a document that includes the file.
     */
    private static final String USES = "#xini 1\n#include \"lib.xini\"\n#scripts allow\n";

    /**
     * Verifies that a key and the same key of another file have references of their own.
     */
    @Test
    @DisplayName("references of a key leave out the reads of another file's own value")
    void definingFile() {
        final String text = USES + "[s]\nk: int = 1\nown: int = ${ self.k }\nfar: int = ${ app.base::root.s.k }\n";
        try (XiniAnalysis open = open(text, "#xini 1\n#module app.base\n[s]\nk: int = 5\n")) {
            assertThat(references(open, text, "k: int", false)).containsExactly("here:self.k");
            assertThat(references(open, text, "k }\nfar", false)).containsExactly("here:self.k");
            assertThat(references(open, text, "k }\n", true, text.lastIndexOf("k }")))
                    .containsExactlyInAnyOrder("here:app.base::root.s.k", "lib:k");
        }
    }

    /**
     * Verifies that a plain read finds the reads qualified with the file whose value wins.
     */
    @Test
    @DisplayName("references of a key include the reads qualified with the file that defines it")
    void winningFile() {
        final String text = USES + "a: int = ${ root.s.k }\nb: int = ${ app.base::root.s.k }\n";
        try (XiniAnalysis open = open(text, "#xini 1\n#module app.base\n[s]\nk: int = 5\n")) {
            for (final int caret : List.of(text.indexOf("k }"), text.lastIndexOf("k }"))) {
                assertThat(references(open, text, "", true, caret)).containsExactlyInAnyOrder("here:root.s.k",
                        "here:app.base::root.s.k", "lib:k");
            }
        }
    }

    /**
     * Verifies that an alias has references of its own.
     */
    @Test
    @DisplayName("references of an alias are the places that write the alias")
    void alias() {
        final String text = USES + "script {\n    use app.base::Mode as M;\n    fn f(a: M) -> M { M::Fast }\n"
                + "    fn g(a: app.base::Mode) -> int { 1 }\n}\n";
        try (XiniAnalysis open = open(text, "#xini 1\n#module app.base\n#scripts allow\nscript {\n"
                + "    pub enum Mode { Fast, Slow }\n}\n")) {
            assertThat(references(open, text, "M;", false)).containsExactly("here:M", "here:M", "here:M");
            assertThat(references(open, text, "M)", true)).containsExactly("here:M", "here:M", "here:M",
                    "here:M");
            assertThat(references(open, text, "Mode as", false)).containsExactly("here:Mode", "here:Mode");
        }
    }

    /**
     * Verifies the references of a function that is an entry of a section.
     */
    @Test
    @DisplayName("references of a section function include its calls, and its declaration when asked")
    void sectionFunction() {
        final String text = "#xini 1\n#scripts allow\n[s]\nfn fun(n: int) -> int { n }\n"
                + "a: int = ${ self.fun(1) + root.s.fun(2) }\n";
        try (XiniAnalysis open = open(text, "")) {
            for (final String caret : List.of("fun(n", "fun(1", "fun(2")) {
                assertThat(references(open, text, caret, false)).as(caret)
                        .containsExactly("here:self.fun", "here:root.s.fun");
                assertThat(references(open, text, caret, true)).as(caret)
                        .containsExactly("here:fun", "here:self.fun", "here:root.s.fun");
            }
        }
    }

    /**
     * Verifies that a struct written through a type alias is a reference of the alias, also from another file.
     */
    @Test
    @DisplayName("references and definition of a struct written through a type alias are those of the alias")
    void structAlias() {
        final String text = USES + "script {\n    use app.base::Q;\n    fn f() -> int { let Q { x } = Q { x: 1 }; x }\n"
                + "    fn g() -> app.base::P { app.base::P { x: 1 } }\n}\n";
        final String library = "#xini 1\n#module app.base\n#scripts allow\nscript {\n    pub struct P { x: int }\n"
                + "    pub type Q = P;\n}\n";
        try (XiniAnalysis open = open(text, library)) {
            for (final String caret : List.of("Q;", "Q { x }", "Q { x: 1 }")) {
                assertThat(references(open, text, caret, false)).as(caret)
                        .containsExactly("here:Q", "here:Q", "here:Q");
                assertThat(open.analysis().definition(new FilePosition(open.file(), text.indexOf(caret)),
                        Cancellation.none())).as(caret).singleElement().satisfies(target ->
                                assertThat(target.focusRange().start()).isEqualTo(library.indexOf("Q = P")));
            }
            assertThat(references(open, text, "P { app", false)).containsExactly("lib:k", "here:P", "here:P");
        }
    }

    /**
     * Verifies the colours of names that a search in the text places wrongly.
     */
    @Test
    @DisplayName("module parts, aliases and names beyond the basic letters are coloured as what they are")
    void colours() {
        final String text = USES + "[s]\nx\u0301y: int = 1\n\uD835\uDCB3y: int = 2\n\"a\\\"b\": int = 3\n"
                + "a: int = ${ app.net::net(2) }\nb: int = ${ self.x\u0301y + root.s.\uD835\uDCB3y }\n"
                + "c: int = ${ self.\"a\\\"b\" }\nscript {\n    use app.net::Mode as M;\n"
                + "    fn f() -> M { M::Fast }\n}\n";
        try (XiniAnalysis open = open(text, "#xini 1\n#module app.net\n#scripts allow\nscript {\n"
                + "    pub fn net(n: int) -> int { n }\n    pub enum Mode { Fast, Slow }\n}\n")) {
            final List<HighlightToken> tokens = open.analysis().highlights(open.file(), null, Cancellation.none());
            assertThat(kinds(tokens, text, "net::net", 3)).containsExactly("module");
            assertThat(kinds(tokens, text, "net(2)", 3)).containsExactly("function");
            assertThat(kinds(tokens, text, "x\u0301y +", 3)).containsExactly("property");
            assertThat(kinds(tokens, text, "s.\uD835", 1)).containsExactly("namespace");
            assertThat(kinds(tokens, text, "\uD835\uDCB3y }", 3)).containsExactly("property");
            assertThat(kinds(tokens, text, "\"a\\\"b\" }", 6)).containsExactly("property");
            assertThat(kinds(tokens, text, "M::Fast", 1)).containsExactly("enum");
            assertThat(kinds(tokens, text, "Fast }", 4)).containsExactly("enumMember");
        }
    }

    /**
     * Verifies the colour of a parameter of a function that is an entry of a section.
     */
    @Test
    @DisplayName("a parameter of a section function has the colour of a parameter wherever it is used")
    void sectionParameter() {
        final String text = "#xini 1\n#scripts allow\n[s]\nfn f(size: int) -> int { let size2 = size * 2; size2 }\n";
        try (XiniAnalysis open = open(text, "")) {
            final List<HighlightToken> tokens = open.analysis().highlights(open.file(), null, Cancellation.none());
            assertThat(kinds(tokens, text, "size: int", 4)).containsExactly("parameter");
            assertThat(kinds(tokens, text, "size * 2", 4)).containsExactly("parameter");
            assertThat(kinds(tokens, text, "size2 }", 5)).containsExactly("variable");
        }
    }

    /**
     * Verifies the colour of the sign of an amount.
     */
    @Test
    @DisplayName("the minus of an amount with a unit has the colour of its number")
    void signedAmount() {
        final String text = "#xini 1\nunit Ticks { t = 1 }\na: Ticks = -4t\nb: List<Ticks> = [-5t, 6t]\n"
                + "c: Map<string, duration> = {x = -7s}\n";
        try (XiniAnalysis open = open(text, "")) {
            final List<HighlightToken> tokens = open.analysis().highlights(open.file(), null, Cancellation.none());
            for (final String amount : List.of("-4t", "-5t", "-7s")) {
                assertThat(tokens).as(amount).filteredOn(token -> token.start() <= text.indexOf(amount)
                                && token.end() > text.indexOf(amount))
                        .extracting(token -> token.kind().name()).containsExactly("number");
            }
        }
    }

    /**
     * Opens a document beside an included file.
     *
     * @param text the document
     * @param library the included file
     * @return the open document
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text, @NotNull final String library) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), new MapFileLoader().put(LIB, library));
    }

    /**
     * Returns the kinds of the tokens that cover exactly one name.
     *
     * @param tokens the tokens of the document
     * @param text the document
     * @param name the text whose first occurrence starts with the name
     * @param length the length of the name
     * @return the names of the kinds
     */
    @NotNull
    private static List<String> kinds(@NotNull final List<HighlightToken> tokens, @NotNull final String text,
                                      @NotNull final String name, final int length) {
        final int start = text.indexOf(name);
        final List<String> kinds = new ArrayList<>();
        for (final HighlightToken token : tokens) {
            if (token.start() == start && token.end() == start + length) {
                kinds.add(token.kind().name());
            }
        }
        return kinds;
    }

    /**
     * Requests the references at the first occurrence of a text.
     *
     * @param open the open document
     * @param text its text
     * @param caret the text that holds the caret
     * @param declaration whether declarations are listed
     * @return the references as {@code here:text} or {@code lib:text}
     */
    @NotNull
    private static List<String> references(@NotNull final XiniAnalysis open, @NotNull final String text,
                                           @NotNull final String caret, final boolean declaration) {
        return references(open, text, caret, declaration, text.indexOf(caret));
    }

    /**
     * Requests the references at an offset.
     *
     * @param open the open document
     * @param text its text
     * @param name describes the caret
     * @param declaration whether declarations are listed
     * @param offset the caret
     * @return the references as {@code here:text}, or {@code lib:k} for the one key of the included file
     */
    @NotNull
    private static List<String> references(@NotNull final XiniAnalysis open, @NotNull final String text,
                                           @NotNull final String name, final boolean declaration, final int offset) {
        final List<String> found = new ArrayList<>();
        for (final FileRange range : open.analysis().references(new FilePosition(open.file(), offset), declaration,
                Cancellation.none())) {
            found.add(range.file().equals(open.file())
                    ? "here:" + text.substring(range.range().start(), range.range().end()) : "lib:k");
        }
        return found;
    }
}
