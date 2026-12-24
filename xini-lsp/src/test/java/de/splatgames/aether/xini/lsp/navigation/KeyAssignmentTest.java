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
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a key a script assigns answers like a key a script reads: in references, colours, hover and
 * definition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class KeyAssignmentTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * A key at 27 that a function assigns through {@code self}, through {@code root} and by a compound assignment,
     * and a secret key that the function assigns too.
     */
    private static final String TEXT = "#xini 1\n#scripts allow\n[s]\nk: int = 1\nsecret p = \"MARKERq7\"\n"
            + "mut fn f() {\n  self.k = 2;\n  root.s.k = 3;\n  self.k += 4;\n  self.p = \"x\";\n}\n";

    /**
     * Verifies that find usages lists every assignment once, from the key and from each assignment.
     */
    @Test
    @DisplayName("references of a key contain its plain, root and compound assignments, each once")
    void references() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, TEXT)) {
            for (final String caret : List.of("k: int", "k = 2", "k = 3", "k += 4")) {
                final FilePosition position = new FilePosition(fixture.file(), TEXT.indexOf(caret));
                assertThat(fixture.analysis().references(position, false, Cancellation.none())).as(caret)
                        .extracting(found -> TEXT.substring(found.range().start(), found.range().end()))
                        .containsExactly("self.k", "root.s.k", "self.k");
                assertThat(fixture.analysis().references(position, true, Cancellation.none())).as(caret).hasSize(4);
            }
        }
    }

    /**
     * Verifies that an assigned key has the colour of a key, and one token where it is also read.
     */
    @Test
    @DisplayName("an assigned key has exactly one property token")
    void colour() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, TEXT)) {
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), null,
                    Cancellation.none());
            for (final String name : List.of("k = 2", "k = 3", "k += 4", "p = \"x")) {
                assertThat(tokens).as(name).filteredOn(token -> token.start() == TEXT.indexOf(name))
                        .extracting(token -> token.kind().name()).containsExactly("property");
            }
        }
    }

    /**
     * Verifies that a caret on an assignment finds the declaration of the key.
     */
    @Test
    @DisplayName("go to definition on an assignment finds the key")
    void definition() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, TEXT)) {
            for (final String caret : List.of("k = 2", "k = 3", "k += 4")) {
                assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), TEXT.indexOf(caret)),
                        Cancellation.none())).as(caret).singleElement()
                        .satisfies(target -> assertThat(target.focusRange()).isEqualTo(TextRange.of(27, 28)));
            }
        }
    }

    /**
     * Verifies that the hover on an assignment is the one of the key, a secret key included.
     */
    @Test
    @DisplayName("hover on an assignment shows the key, a secret one too")
    void hover() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, TEXT)) {
            for (final String caret : List.of("k = 2", "k = 3", "k += 4")) {
                assertThat(hover(fixture, caret)).as(caret).startsWith("\\[s\\]\n\n```xini\nk: int\n```\n\n---\n\n"
                        + "**Value:** `1`\n");
            }
            assertThat(hover(fixture, "p = \"x")).startsWith("\\[s\\]\n\n```xini\nsecret p\n```\n\n---\n\n"
                    + "**Value:** `\"MARKERq7\"`\n\n**Type:** `string`\n");
        }
    }

    /**
     * Verifies that an assignment to a part of a value counts as an assignment of its key.
     */
    @Test
    @DisplayName("an assignment to a field of a key's value is a reference of the key")
    void field() {
        final String text = "#xini 1\n#scripts allow\nscript {\n  struct P { x: int }\n}\no: P = P { x: 1 }\n"
                + "mut fn f() { self.o.x = 2; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), text.indexOf("o: P")), false,
                    Cancellation.none())).extracting(found -> text.substring(found.range().start(),
                    found.range().end())).containsExactly("self.o");
        }
    }

    /**
     * Verifies that the hover names the amount that a secret key is given.
     */
    @Test
    @DisplayName("an amount assigned to a secret key has a hover")
    void secretAmount() {
        final String text = "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\n"
                + "secret p: Ticks = 1t\nq: Ticks = 1t\n"
                + "mut fn f(b: boolean) {\n  self.p = 40sec;\n  self.p += if b { 41sec } else { Ticks::sec(42) };\n"
                + "  self.q = 43sec;\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(amount(fixture, text.indexOf("sec;\n  self.p +=") + 1)).startsWith("Ticks\n\n```xini\n")
                    .contains("**Value:** `40sec = 800 t`");
            assertThat(amount(fixture, text.indexOf("sec }") + 1)).contains("**Value:** `41sec = 820 t`");
            assertThat(amount(fixture, text.indexOf("sec;\n}") + 1)).contains("**Value:** `43sec = 860 t`");
        }
    }

    /**
     * Requests the hover text at an offset.
     *
     * @param fixture the open fixture
     * @param offset the UTF-16 offset of the caret
     * @return the text
     */
    @NotNull
    private static String amount(@NotNull final XiniAnalysis fixture, final int offset) {
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
        assertThat(hover).isNotNull();
        return hover.contents().value();
    }

    /**
     * Requests the hover text at a caret in {@link #TEXT}.
     *
     * @param fixture the open fixture
     * @param caret the text whose first occurrence holds the caret
     * @return the hover text
     */
    @NotNull
    private static String hover(@NotNull final XiniAnalysis fixture, @NotNull final String caret) {
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), TEXT.indexOf(caret)),
                Cancellation.none());
        assertThat(hover).as(caret).isNotNull();
        return hover.contents().value();
    }
}
