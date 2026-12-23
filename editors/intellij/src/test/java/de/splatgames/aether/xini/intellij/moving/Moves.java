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

package de.splatgames.aether.xini.intellij.moving;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Swaps lines as the platform does it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class Moves {

    /**
     * Prevents instances of a class with static members only.
     */
    private Moves() {
    }

    /**
     * Swaps the lines of a plan after a check that they lie in the text and do not cross.
     *
     * @param text text before the move
     * @param swap lines to swap
     * @return text after the move; a last line without a line break gets one when it moves up
     */
    @NotNull
    static String apply(@NotNull final String text, @NotNull final XiniMove.Swap swap) {
        final boolean down = swap.first() < swap.second();
        final int upper = down ? swap.first() : swap.second();
        final int upperEnd = down ? swap.firstEnd() : swap.secondEnd();
        final int lower = down ? swap.second() : swap.first();
        final int lowerEnd = down ? swap.secondEnd() : swap.firstEnd();
        final List<String> lines = Arrays.asList(text.split("\n", -1));
        assertTrue(0 <= upper && upper < upperEnd && upperEnd <= lower && lower < lowerEnd
                && lowerEnd <= lines.size(), () -> swap + " in " + lines.size() + " lines");
        final List<String> moved = new ArrayList<>(lines.subList(0, upper));
        moved.addAll(lines.subList(lower, lowerEnd));
        moved.addAll(lines.subList(upperEnd, lower));
        moved.addAll(lines.subList(upper, upperEnd));
        moved.addAll(lines.subList(lowerEnd, lines.size()));
        return String.join("\n", moved);
    }

    /**
     * Returns the first line of what moved, after the move.
     *
     * @param swap lines that were swapped
     * @return the line, counted from 0
     */
    static int newLine(@NotNull final XiniMove.Swap swap) {
        return swap.first() < swap.second()
                ? swap.secondEnd() - (swap.firstEnd() - swap.first())
                : swap.second();
    }
}
