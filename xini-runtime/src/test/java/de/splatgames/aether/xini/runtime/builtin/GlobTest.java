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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Compares the glob matcher with one that tries every choice, and bounds what it reads by what a call charges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GlobTest {

    /**
     * Pieces of random patterns and the characters each of them accepts; the star accepts any text.
     */
    private static final String[][] PIECES = {
            {"a", "a"}, {"b", "b"}, {"😀", "😀"}, {"?", "ab😀"}, {"*", null},
            {"[a]", "a"}, {"[ab]", "ab"}, {"[a-b]", "ab"}, {"[b😀]", "b😀"},
            {"[b-😀]", "b😀"}};

    /**
     * Characters of random texts.
     */
    private static final String[] CHARACTERS = {"a", "b", "😀"};

    @ParameterizedTest(name = "{0} against {1} is {2}")
    @DisplayName("a pattern matches the whole text")
    @CsvSource({
            "'', '', true", "a, '', false", "'', *, true", "'', **, true", "'', ?, false", "abc, abc, true",
            "abc, ab, false", "abc, bc, false", "abc, a*, true", "abc, *c, true", "abc, *b*, true", "abc, *d*, false",
            "abc, a?c, true", "abc, ????, false", "abc, ???, true", "abab, *ab, true", "aab, *ab, true",
            "cat, [a-c]at, true", "dat, [a-c]at, false", "cat, [abc]at, true", "x-y, x[-]y, true", "x-y, x[a-]y, true",
            "x-y, x[-a]y, true", "xby, x[a-]y, false", "a!, a[a!], true", "a^, a[a^], true", "'a[', 'a[[]', true",
            "a], a], true", "a*b, a[*]b, true", "axb, a[*]b, false", "a?b, a[?]b, true", "a\\*, a\\*, true",
            "A, a, false", "x, [a-cx-z], true", "d, [a-cx-z], false"})
    void matchesWholeText(@NotNull final String text, @NotNull final String pattern, final boolean expected) {
        assertThat(Glob.matches(ExecutionContext.create(), text, pattern)).isEqualTo(expected);
    }

    @Test
    @DisplayName("a question mark and a class take one character, also above U+FFFF and for a combining mark")
    void countsCharacters() {
        final ExecutionContext context = ExecutionContext.create();
        assertThat(Glob.matches(context, "😀", "?")).isTrue();
        assertThat(Glob.matches(context, "😀", "??")).isFalse();
        assertThat(Glob.matches(context, "😀", "*?")).isTrue();
        assertThat(Glob.matches(context, "😀", "*??")).isFalse();
        assertThat(Glob.matches(context, "é", "??")).isTrue();
        assertThat(Glob.matches(context, "😅", "[😀-😐]")).isTrue();
        assertThat(Glob.matches(context, "😑", "[😀-😐]")).isFalse();
        assertThat(Glob.matches(context, "😁", "😀")).isFalse();
    }

    @ParameterizedTest(name = "{0} is refused at {1}")
    @DisplayName("a malformed pattern traps at the position of the mistake, whatever the text is")
    @CsvSource({
            "[, 0", "ab[, 2", "[a, 0", "[a-, 0", "[], 1", "[]a], 1", "[z-a], 1", "[!a], 1", "[^a], 1", "[!], 1",
            "*[b-a], 2", "[ab-a], 2", "😀[], 2", "zzz[], 4"})
    void refusesMalformedPatterns(@NotNull final String pattern, final int position) {
        for (final String text : new String[]{"", "a", "zzz"}) {
            assertThatExceptionOfType(XiniTrap.class)
                    .isThrownBy(() -> Glob.matches(ExecutionContext.create(), text, pattern))
                    .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3009"))
                    .satisfies(trap -> assertThat(trap.trapMessage().toPlainString())
                            .isEqualTo("the pattern is not valid at position " + position));
        }
    }

    @Test
    @DisplayName("random patterns over three characters agree with a matcher that tries every choice")
    void agreesWithNaiveMatcher() {
        final Random random = new Random(20_261_214L);
        int matches = 0;
        for (int round = 0; round < 60_000; round++) {
            final List<String> text = new ArrayList<>();
            for (int count = random.nextInt(9); count > 0; count--) {
                text.add(CHARACTERS[random.nextInt(CHARACTERS.length)]);
            }
            final StringBuilder pattern = new StringBuilder();
            final List<String> accepted = new ArrayList<>();
            for (int count = random.nextInt(7); count > 0; count--) {
                final String[] piece = PIECES[random.nextInt(3) == 0 ? 4 : random.nextInt(PIECES.length)];
                pattern.append(piece[0]);
                accepted.add(piece[1]);
            }
            final boolean expected = naive(text, 0, accepted, 0);
            matches += expected ? 1 : 0;
            assertThat(Glob.matches(ExecutionContext.create(), String.join("", text), pattern))
                    .as("%s against %s", text, pattern).isEqualTo(expected);
        }
        assertThat(matches).isBetween(5_000, 55_000);
    }

    @Test
    @DisplayName("the units read in the text stay within the charged product, those in the pattern one walk above")
    void staysWithinCharge() {
        final String many = "a".repeat(3_000);
        final String[] texts = {"", "a", many, many + 'b', "😀".repeat(1_500)};
        final String[] patterns = {"*a?a?b", "*" + "a".repeat(400) + 'b', "*a".repeat(200) + 'b',
                "*[b-ca]".repeat(100) + 'c',
                "*" + "?".repeat(400) + 'b', "*".repeat(400) + 'b', "*[" + "b".repeat(400) + "a]c", "*",
                "*" + "😀".repeat(200) + 'b', "*[b-😀]😀c"};
        for (final String content : texts) {
            for (final String mask : patterns) {
                final CountingText text = new CountingText(content);
                final CountingText pattern = new CountingText(mask);
                Glob.matches(ExecutionContext.create(), text, pattern);
                final long charged = (1L + content.length()) * (1L + mask.length());
                assertThat(text.reads()).as("text of %s", mask).isLessThanOrEqualTo(charged);
                assertThat(pattern.reads()).as("pattern %s", mask).isLessThanOrEqualTo(charged + mask.length());
            }
        }
    }

    @Test
    @DisplayName("a cancelled context stops a match before it has read two thousand units")
    void observesCancellation() {
        final ExecutionContext context = ExecutionContext.create();
        context.cancel();
        final CountingText text = new CountingText("a".repeat(100_000));
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> Glob.matches(context, text, "*a?a?b"));
        assertThat(text.reads()).isLessThan(2_000L);
        final CountingText pattern = new CountingText("a".repeat(100_000));
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> Glob.matches(context, "b", pattern));
        assertThat(pattern.reads()).isLessThan(2_000L);
    }

    /**
     * Matches by trying every length for a star.
     *
     * @param text characters of the text
     * @param at first character left
     * @param pattern characters each piece accepts, {@code null} for a star
     * @param piece first piece left
     * @return whether the rest matches the rest
     */
    private static boolean naive(@NotNull final List<String> text, final int at, @NotNull final List<String> pattern,
                                 final int piece) {
        if (piece == pattern.size()) {
            return at == text.size();
        }
        final String accepted = pattern.get(piece);
        if (accepted == null) {
            for (int next = at; next <= text.size(); next++) {
                if (naive(text, next, pattern, piece + 1)) {
                    return true;
                }
            }
            return false;
        }
        return at < text.size() && accepted.contains(text.get(at)) && naive(text, at + 1, pattern, piece + 1);
    }
}
