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
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the tokens of script attributes: the {@code @} and the attribute's name are one {@code decorator}, while the
 * parentheses keep no token and the argument keeps its string token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class AnnotationTokenTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Verifies the owner's line: a deprecated function with its message.
     */
    @Test
    @DisplayName("@deprecated with a message is a decorator, its message a string")
    void deprecatedWithMessage() {
        final String text = "#xini 1\n#scripts allow\nscript {\n"
                + "    @deprecated(\"call difficulty.respawn_percent()\")\n"
                + "    fn respawn_percent(p: int) -> int = p;\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "@deprecated")).isEqualTo("decorator@0..1");
            assertThat(on(tokens, text, "deprecated(")).isEqualTo("decorator@0..10");
            assertThat(on(tokens, text, "(\"call")).isEmpty();
            assertThat(on(tokens, text, "\"call")).isEqualTo("string@0..35");
            assertThat(on(tokens, text, ")\n    fn")).isEmpty();
        }
    }

    /**
     * Verifies an attribute without arguments in front of an extern function.
     */
    @Test
    @DisplayName("@volatile without arguments is a decorator")
    void volatileWithoutArguments() {
        final String text = "#xini 1\n#scripts allow\nscript { @volatile extern fn now() -> long; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "@volatile")).isEqualTo("decorator@0..1");
            assertThat(on(tokens, text, "volatile")).isEqualTo("decorator@0..8");
        }
    }

    /**
     * Verifies that a built-in type behind a key has one token, although it is a place that navigation answers at.
     */
    @Test
    @DisplayName("a built-in type in a key annotation has exactly one token")
    void keyAnnotation() {
        final String text = "#xini 1\nports: List<u16> = [80]\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "List")).isEqualTo("type@0..4");
            assertThat(on(tokens, text, "u16")).isEqualTo("type@0..3");
        }
    }

    /**
     * Verifies consecutive attributes on one item, an allow list with two arguments among them.
     */
    @Test
    @DisplayName("consecutive attributes are each a decorator")
    void consecutiveAttributes() {
        final String text = "#xini 1\n#scripts allow\nscript { @allow(\"unused\", \"shadow\") @deprecated "
                + "const LIMIT: int = 3; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "@allow")).isEqualTo("decorator@0..1");
            assertThat(on(tokens, text, "allow(")).isEqualTo("decorator@0..5");
            assertThat(on(tokens, text, "\"unused\"")).isEqualTo("string@0..8");
            assertThat(on(tokens, text, "\"shadow\"")).isEqualTo("string@0..8");
            assertThat(on(tokens, text, "@deprecated")).isEqualTo("decorator@0..1");
            assertThat(on(tokens, text, "deprecated ")).isEqualTo("decorator@0..10");
        }
    }

    /**
     * Verifies that an unknown attribute, which the parser reports, still reads as an attribute.
     */
    @Test
    @DisplayName("an unknown attribute is a decorator as well")
    void unknownAttribute() {
        final String text = "#xini 1\n#scripts allow\nscript { @inline fn f() -> int = 1; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "@inline")).isEqualTo("decorator@0..1");
            assertThat(on(tokens, text, "inline")).isEqualTo("decorator@0..6");
        }
    }

    /**
     * Verifies that the {@code @} of a binding pattern is an operator and no attribute.
     */
    @Test
    @DisplayName("the @ of a binding pattern is an operator")
    void bindingPatternAt() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f(v: int) -> int { match v { n @ 1..=5 => n, "
                + "_ => 0 } } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "@ 1")).isEqualTo("operator@0..1");
        }
    }

    /**
     * Verifies that no attribute in an inactive branch gets a token.
     */
    @Test
    @DisplayName("no attribute token lies in an inactive branch")
    void noTokenInInactiveBranch() {
        final String text = "#xini 1\n#scripts allow\n#if false\nscript { @deprecated(\"old\") fn g() -> int = 1; "
                + "@volatile extern fn now() -> long; }\n#endif\nc = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int from = text.indexOf("#if false");
            final int to = text.indexOf("#endif");
            assertThat(highlights(fixture)).filteredOn(token -> token.start() > from && token.start() < to)
                    .extracting(token -> token.kind().name())
                    .as("tokens in the inactive branch").doesNotContain("decorator");
        }
    }

    /**
     * Requests the semantic tokens of the whole document.
     *
     * @param fixture the open fixture
     * @return the tokens
     */
    @NotNull
    private static List<HighlightToken> highlights(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().highlights(fixture.file(), null, Cancellation.none());
    }

    /**
     * Describes the tokens that start at the first occurrence of a text, as {@code kind@start..end} relative to it.
     *
     * @param tokens the tokens
     * @param text the document text
     * @param word the text whose start is looked up
     * @return the descriptions joined by commas, empty when no token starts there
     */
    @NotNull
    private static String on(@NotNull final List<HighlightToken> tokens, @NotNull final String text,
                             @NotNull final String word) {
        final int start = text.indexOf(word);
        assertThat(start).as("occurrence of %s", word).isNotNegative();
        final List<String> found = new ArrayList<>();
        for (final HighlightToken token : tokens) {
            if (token.start() == start) {
                found.add(token.kind().name() + "@0.." + (token.end() - start));
            }
        }
        return String.join(",", found);
    }
}
