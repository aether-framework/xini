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
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the edges of the names of a script: very large files, repeated declarations, the form of a parameter and
 * the hovers of variants and of preprocessor names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ScriptReviewFindingsTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    @Test
    @DisplayName("a file of thousands of functions loses no declaration and no type")
    void largeFile() {
        final int count = 4_000;
        final StringBuilder text = new StringBuilder("#xini 1.1\n#scripts allow\nscript {\n"
                + "    struct P { x: int, y: int }\n    impl P { fn sum(self) -> int { self.x + self.y } }\n");
        for (int i = 0; i < count; i++) {
            text.append("    fn f").append(i).append("(p: P) -> int { let a = p.x + p.y; let q = P { x: a, y: p.y }; "
                    + "let b = q.x * q.y + q.sum(); a + b + q.x }\n");
        }
        text.append("}\n");
        final String document = text.toString();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, document)) {
            final String last = "fn f" + (count - 1) + "(^p: P)";
            final int at = document.indexOf("fn f" + (count - 1) + "(p: P)") + ("fn f" + (count - 1) + "(").length();
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), at), Cancellation.none());
            assertThat(hover).as(last).isNotNull();
            assertThat(hover.contents().value()).isEqualTo("```xini\np: P\n```");
            final int type = at + 3;
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), type), true,
                    Cancellation.none()).stream().map(FileRange::range).mapToInt(TextRange::start).count())
                    .isGreaterThan(count);
        }
    }

    @Test
    @DisplayName("a repeated field name answers for itself or not at all")
    void repeatedField() {
        final String text = "#xini 1.1\n#scripts allow\nscript {\n    struct P { x: int, x: string }\n}\n";
        assertThat(hover(text, "{ ^x: int")).isEqualTo(
                "a.xini › P\n\n```xini\nx: int\n```\n\n*a.xini, line 4*");
        assertThat(hover(text, "x: int, ^x: string")).doesNotContain("int");
    }

    @Test
    @DisplayName("a parameter shows the same type at its declaration and at its use")
    void parameterType() {
        final String text = "#xini 1.1\n#scripts allow\nscript {\n    struct P { x: int }\n"
                + "    fn f(p: P, l: List<int>) -> int { p.x + l.len() }\n}\n";
        assertThat(hover(text, "(^p: P")).isEqualTo(hover(text, "{ ^p.x"));
        assertThat(hover(text, "^l: List")).isEqualTo(hover(text, "+ ^l.len"));
    }

    @Test
    @DisplayName("an enum variant shows its payload, its documentation and its enum")
    void variantHover() {
        final String text = "#xini 1.1\n#scripts allow\nscript {\n    enum E {\n        /// Nothing.\n        A,\n"
                + "        /// Hearts.\n        B { hearts: int },\n        C(string, int),\n    }\n"
                + "    fn f(e: E) -> E { match e { E::A => E::C(\"a\", 1), _ => E::B { hearts: 1 } } }\n}\n";
        assertThat(hover(text, "/// Nothing.\n        ^A")).isEqualTo("a.xini › E\n\n```xini\nA\n```\n\n---\n\n"
                + "Nothing.\n\n*a.xini, line 6*");
        assertThat(hover(text, "E::^B {"))
                .isEqualTo("a.xini › E\n\n```xini\nB { hearts: int }\n```\n\n---\n\nHearts.\n\n*a.xini, line 8*");
        assertThat(hover(text, "E::^C(\"a")).isEqualTo("a.xini › E\n\n```xini\nC(string, int)\n```\n\n"
                + "*a.xini, line 9*");
    }

    @Test
    @DisplayName("a preprocessor name in a script and an open script answer nothing of the key")
    void keyHoverOutsideScript() {
        final String text = "#xini 1.1\n#scripts allow\n#define PORT 80\nv: int = ${ PORT }\n";
        assertThat(hover(text, "${ ^PORT }")).doesNotContain("v");
        final String open = "#xini 1.1\n#scripts allow\n#define PORT 80\nv: int = ${ PORT \n";
        assertThat(hover(open, "${ ^PORT")).doesNotContain("v");
    }

    @Test
    @DisplayName("the references of a local key include its declaration")
    void localKeyReferences() {
        for (final String modifier : new String[] {"local ", ""}) {
            localKeyReferences(modifier);
        }
    }

    /**
     * Asks for the references of a key that a script reads.
     *
     * @param modifier the modifier written in front of the key
     */
    private static void localKeyReferences(@NotNull final String modifier) {
        final String text = "#xini 1.1\n#scripts allow\n" + modifier
                + "base: int = 4\nout: int = ${ root.base + 1 }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int[] found = fixture.analysis().references(new FilePosition(fixture.file(), at(text, "root.^base")),
                    true, Cancellation.none()).stream().map(FileRange::range).mapToInt(TextRange::start).sorted()
                    .toArray();
            assertThat(found).as(modifier).containsExactly(at(text, "^base: int"), at(text, "${ ^root.base"));
        }
    }

    /**
     * Returns the hover text at a marked place.
     *
     * @param text the document
     * @param place the marked place
     * @return the text, empty without a hover
     */
    @NotNull
    private static String hover(@NotNull final String text, @NotNull final String place) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), at(text, place)),
                    Cancellation.none());
            return hover == null ? "" : hover.contents().value();
        }
    }

    /**
     * Returns the offset of the caret mark in a piece of the text.
     *
     * @param text the document
     * @param place the piece with a {@code ^} in front of the name
     * @return the offset of the name
     */
    private static int at(@NotNull final String text, @NotNull final String place) {
        final int caret = place.indexOf('^');
        final int found = text.indexOf(place.substring(0, caret) + place.substring(caret + 1));
        assertThat(found).as(place).isNotNegative();
        return found + caret;
    }
}
