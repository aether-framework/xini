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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Holds the help for a word before a key or section that is no modifier.
 *
 * <p>The parser puts the help on the diagnostic, and the summary of a shortened report repeats it. Every text is one of
 * a fixed list: the shape of a line, or the question for one modifier. None repeats the word it is shown for.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class ModifierHelp {

    /**
     * Shape of a line, for a word that stands for no particular modifier.
     */
    @NotNull
    public static final String LINE_SHAPE = "a line is `key = value`; only modifiers such as `read-only`, "
            + "`override` or `secret` stand before a key or section";

    /**
     * Every modifier, in the order in which suggestions prefer them.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> MODIFIERS = List.of(
            "read-only", "volatile", "secret", "final", "open", "override", "deprecated", "required", "local");

    /**
     * The modifier that no question names.
     */
    private static final String SECRET = "secret";

    /**
     * Most edits by which a word may differ from {@code secret} and still be left alone.
     */
    private static final int SECRET_EDITS = 2;

    /**
     * Shortest modifier in which two mistakes still leave the word clear.
     */
    private static final int LONG_MODIFIER = 9;

    /**
     * Edits by which the second nearest modifier must be farther away than the nearest.
     */
    private static final int LEAD = 2;

    /**
     * Longest word that is compared.
     */
    private static final int MAX_WORD = 16;

    /**
     * Ordinary words of a key that are one letter away from a modifier.
     */
    private static final Set<String> ORDINARY = Set.of(
            "finale", "finals", "finial", "locale", "locals", "loyal", "omen", "opel", "opens", "oper", "opex", "oven",
            "overripe", "overrode", "oxen");

    /**
     * Prevents construction of the utility class.
     */
    private ModifierHelp() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the question whether one modifier was meant.
     *
     * @param modifier modifier to name
     * @return text of the help
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @NotNull
    public static String question(@NotNull final String modifier) {
        return "did you mean `" + Objects.requireNonNull(modifier, "modifier") + "`?";
    }

    /**
     * Returns whether a text is the question for a modifier other than {@code secret}.
     *
     * @param text text of a help
     * @return whether {@link #question(String)} writes the text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static boolean isQuestion(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        for (final String modifier : MODIFIERS) {
            if (!modifier.equals(SECRET) && question(modifier).equals(text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the modifier that a misspelled word clearly means.
     *
     * <p>The word begins with the same letter and is one edit away, or up to two for the longest modifiers, while every
     * other modifier is at least two edits farther. The case of the letters does not count. A word close to
     * {@code secret} and a few ordinary words of keys mean nothing.
     *
     * @param word word before the key
     * @return the modifier, or {@code null} when the word means none clearly
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @Nullable
    public static String nearest(@NotNull final String word) {
        Objects.requireNonNull(word, "word");
        if (word.isEmpty() || word.length() > MAX_WORD) {
            return null;
        }
        final String folded = word.toLowerCase(Locale.ROOT);
        if (ORDINARY.contains(folded) || EditDistance.distance(folded, SECRET, SECRET_EDITS) <= SECRET_EDITS) {
            return null;
        }
        String nearest = null;
        int best = Integer.MAX_VALUE;
        int second = Integer.MAX_VALUE;
        for (final String modifier : MODIFIERS) {
            final int distance = EditDistance.distance(folded, modifier, MAX_WORD);
            if (distance < best) {
                second = best;
                best = distance;
                nearest = modifier;
            } else if (distance < second) {
                second = distance;
            }
        }
        final String found = Objects.requireNonNull(nearest, "nearest");
        final int budget = found.length() >= LONG_MODIFIER ? 2 : 1;
        return best <= budget && second - best >= LEAD && found.charAt(0) == folded.charAt(0) ? found : null;
    }
}
