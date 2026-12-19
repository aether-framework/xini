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
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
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
 * Pins the semantic tokens of script locals, parameters, enum members and built-in types where a name can be read in
 * two ways: pattern names that are constants, assignments, destructured closure parameters, inactive branches and
 * secret annotations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class TypeTokenFindingsTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Verifies that a constant or a word with a meaning in a pattern is no local variable, while a real binding is.
     */
    @Test
    @DisplayName("a constant, None and NaN in a pattern are no local variables")
    void patternWordsAreNoLocals() {
        final String text = "#xini 1\n#scripts allow\nscript { const KK: int = 1; "
                + "fn f(n: int) -> int { match n { KK => 1, zz => 3 } } "
                + "fn h(v: int?) -> int { match v { None => 2, Some(yy) => yy } } "
                + "fn g(w: float) -> int { match w { NaN => 1, Infinity => 2, _ => 3 } } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "KK", 1)).isEqualTo("variable+readonly");
            assertThat(on(tokens, text, "None", 0)).isEqualTo("enumMember+defaultLibrary");
            assertThat(on(tokens, text, "NaN", 0)).isEmpty();
            assertThat(on(tokens, text, "Infinity", 0)).isEmpty();
            assertThat(on(tokens, text, "yy", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "zz", 0)).isEqualTo("variable+declaration");
        }
    }

    /**
     * Verifies that nothing of the script's semantic layer is emitted inside an inactive branch.
     */
    @Test
    @DisplayName("no semantic token lies in an inactive branch")
    void noTokenInInactiveBranch() {
        final String text = "#xini 1\n#scripts allow\n#if false\nscript { enum Mode { Fast } "
                + "fn f(aa: int) -> bool { let xx = aa; true } }\nk: int = 1\n#endif\nc = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int from = text.indexOf("#if false");
            final int to = text.indexOf("#endif");
            assertThat(highlights(fixture)).filteredOn(token -> token.start() > from && token.start() < to
                    && List.of("parameter", "variable", "enumMember", "enum", "function", "struct", "type")
                    .contains(token.kind().name()) && token.start() < text.indexOf("k: int"))
                    .as("semantic tokens in the inactive branch").isEmpty();
        }
    }

    /**
     * Verifies that a destructured closure parameter binds parameters, in the pattern and where read.
     */
    @Test
    @DisplayName("destructured closure parameters are parameters")
    void destructuredClosureParameters() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f(t: (int, int)) -> int { "
                + "let add = |(aa, bb): (int, int)| aa + bb; add(t) } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "aa", 0)).isEqualTo("parameter+declaration");
            assertThat(on(tokens, text, "bb", 0)).isEqualTo("parameter+declaration");
            assertThat(on(tokens, text, "aa", 1)).isEqualTo("parameter");
            assertThat(on(tokens, text, "bb", 1)).isEqualTo("parameter");
            assertThat(on(tokens, text, "add", 0)).isEqualTo("variable+declaration");
        }
    }

    /**
     * Verifies that the target of an assignment is a token.
     */
    @Test
    @DisplayName("the target of an assignment is a local or parameter token")
    void assignmentTarget() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f() -> int { let mut xx = 1; "
                + "xx = 2; xx += 3; xx } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "xx", 1)).isEqualTo("variable");
            assertThat(on(tokens, text, "xx", 2)).isEqualTo("variable");
        }
    }

    /**
     * Verifies that the enum lookup of the declarations is linear: doubling the enums does not quadruple the time.
     */
    @Test
    @DisplayName("variant declarations resolve their enum in linear time")
    void variantDeclarationsScaleLinearly() {
        final long small = timeOf(1_500);
        final long large = timeOf(6_000);
        assertThat(large).as("small %d ns, large %d ns", small, large).isLessThan(small * 10);
    }

    /**
     * Verifies that a secret entry's annotation without a value is masked, which is the safe direction.
     */
    @Test
    @DisplayName("the type annotation of a secret entry without a value is masked")
    void secretAnnotationWithoutValueIsMasked() {
        final String text = "#xini 1\n#scripts allow\nunit Ticks { t = 1 }\nsecret p: Ticks\nq: int = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int start = text.indexOf("Ticks\nq");
            for (final HighlightToken token : highlights(fixture)) {
                assertThat(token.start() >= start && token.start() < start + 5)
                        .as("token %s at %d", token.kind().name(), token.start()).isFalse();
            }
        }
    }

    /**
     * Measures the semantic tokens of a file with many enums.
     *
     * @param count the number of enums
     * @return the best of three runs in nanoseconds
     */
    private static long timeOf(final int count) {
        final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\nscript {\n");
        for (int index = 0; index < count; index++) {
            text.append("enum E").append(index).append(" { A, B, C }\n");
        }
        text.append("}\n");
        long best = Long.MAX_VALUE;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.toString())) {
            for (int run = 0; run < 4; run++) {
                final long begin = System.nanoTime();
                final List<HighlightToken> tokens = highlights(fixture);
                final long used = System.nanoTime() - begin;
                assertThat(tokens).isNotEmpty();
                if (run > 0) {
                    best = Math.min(best, used);
                }
            }
        }
        return best;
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
     * Describes the token on the n-th occurrence of a word as {@code kind} plus {@code +modifier} names.
     *
     * @param tokens the tokens
     * @param text the document text
     * @param word the word
     * @param occurrence the zero-based occurrence
     * @return the description, empty when no token starts there
     */
    @NotNull
    private static String on(@NotNull final List<HighlightToken> tokens, @NotNull final String text,
                             @NotNull final String word, final int occurrence) {
        int at = -1;
        for (int seen = 0; seen <= occurrence; seen++) {
            at = text.indexOf(word, at + 1);
        }
        final int start = at;
        assertThat(start).as("occurrence %d of %s", occurrence, word).isNotNegative();
        final List<String> found = new ArrayList<>();
        for (final HighlightToken token : tokens) {
            if (token.start() == start) {
                final StringBuilder one = new StringBuilder(token.kind().name());
                for (final HighlightModifier modifier : HighlightModifier.standard()) {
                    if (token.has(modifier)) {
                        one.append('+').append(modifier.name());
                    }
                }
                found.add(one.toString());
            }
        }
        return String.join(",", found);
    }
}
