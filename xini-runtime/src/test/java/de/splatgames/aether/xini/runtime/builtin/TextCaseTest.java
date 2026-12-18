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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Compares the case mapping in pieces with the definition of Unicode and with the mapping of the JDK.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextCaseTest {

    /**
     * Letters that map to one letter, to several, to a longer character, and the sigma that looks at its neighbours.
     */
    private static final String[] LETTERS = {"a", "B", "ß", "İ", "ﬃ", "𐐀", "𐐨",
            "Σ", "Σ", "σ", " "};

    /**
     * Characters that stand between letters and are skipped or not skipped when a sigma looks for its neighbours.
     */
    private static final String[] BETWEEN = {"́", "'", ".", ":", "­", "1", "-", "中", "😀"};

    /**
     * Letters that have a case.
     */
    private static final String CASED = "aBßİﬃ𐐀𐐨Σσ";

    /**
     * Sigma at the end of a word, as Unicode defines it.
     */
    private static final Pattern FINAL_SIGMA = Pattern.compile("(?<=[" + CASED + "][́'.:­]{0,60})Σ"
            + "(?![́'.:­]{0,60}[" + CASED + "])");

    @Test
    @DisplayName("letters and spaces agree with the JDK, which misses a letter above U+FFFF in front of a sigma")
    void agreesWithJdk() {
        final Random random = new Random(20_261_214L);
        for (int round = 0; round < 3_000; round++) {
            final String text = text(random, random.nextInt(round % 10 == 0 ? 1_500 : 12), false);
            assertThat(TextCase.upper(ExecutionContext.create(), text, 10_000))
                    .isEqualTo(text.toUpperCase(Locale.ROOT));
            final String plain = text.replace("𐐀Σ", "aΣ").replace("𐐨Σ", "aΣ");
            assertThat(TextCase.lower(ExecutionContext.create(), plain, 10_000))
                    .isEqualTo(plain.toLowerCase(Locale.ROOT));
        }
    }

    @Test
    @DisplayName("a sigma ends a word as Unicode defines it, with marks, digits and signs between the letters")
    void followsDefinitionOfFinalSigma() {
        final Random random = new Random(7L);
        for (int round = 0; round < 20_000; round++) {
            final String text = text(random, random.nextInt(12), true);
            final String marked = FINAL_SIGMA.matcher(text).replaceAll("ς").replace('Σ', 'σ');
            assertThat(TextCase.lower(ExecutionContext.create(), text, 10_000)).as(text)
                    .isEqualTo(marked.toLowerCase(Locale.ROOT));
        }
    }

    @Test
    @DisplayName("a run of skipped characters does not hide the neighbours of a sigma")
    void looksAcrossLongRuns() {
        final String run = "́".repeat(3_000);
        assertThat(TextCase.lower(ExecutionContext.create(), "A" + run + "Σ" + run + "A", 10_000))
                .isEqualTo("a" + run + "σ" + run + "a");
        assertThat(TextCase.lower(ExecutionContext.create(), "A" + run + "Σ" + run, 10_000))
                .isEqualTo("a" + run + "ς" + run);
        assertThat(TextCase.lower(ExecutionContext.create(), run + "Σ", 10_000)).isEqualTo(run + "σ");
    }

    @Test
    @DisplayName("a growing text of half a million units allocates in proportion to its length")
    void mapsInLinearMemory() {
        final String sharp = "ß".repeat(500_000);
        final String sigma = "Σ".repeat(500_000);
        final ExecutionContext context = ExecutionContext.create();
        final long before = StringRowsTest.allocatedBytes();
        assertThat(TextCase.upper(context, sharp, 1_000_000).equals("S".repeat(1_000_000))).isTrue();
        assertThat(TextCase.lower(context, sigma, 1_000_000).equals("σ".repeat(499_999) + 'ς')).isTrue();
        assertThat(StringRowsTest.allocatedBytes() - before).isLessThan(200_000_000L);
    }

    @Test
    @DisplayName("a mapping above the length limit traps")
    void refusesLongResults() {
        assertThat(TextCase.upper(ExecutionContext.create(), "ßßßßß", 10)).isEqualTo("SSSSSSSSSS");
        assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> TextCase.upper(ExecutionContext.create(), "ßßßßßa", 10))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3013"));
        assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> TextCase.lower(ExecutionContext.create(), "A".repeat(11), 10))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3013"));
    }

    @Test
    @DisplayName("a cancelled context stops both directions")
    void observesCancellation() {
        final ExecutionContext context = ExecutionContext.create();
        context.cancel();
        final String text = "Σ".repeat(10_000);
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> TextCase.upper(context, text, 10_000));
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> TextCase.lower(context, text, 10_000));
    }

    /**
     * Creates a random text.
     *
     * @param random source of randomness
     * @param length number of characters
     * @param between whether other characters stand between the letters
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random, final int length, final boolean between) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            final String[] source = between && random.nextBoolean() ? BETWEEN : LETTERS;
            text.append(source[random.nextInt(source.length)]);
        }
        return text.toString();
    }
}
