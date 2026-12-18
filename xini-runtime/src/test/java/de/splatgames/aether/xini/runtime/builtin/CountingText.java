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

import org.jetbrains.annotations.NotNull;

/**
 * Counts how often the units of a text are read, which bounds the comparisons of a search from outside.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CountingText implements CharSequence {

    /**
     * Counted text.
     */
    @NotNull
    private final String text;

    /**
     * Number of units read so far.
     */
    private long reads;

    /**
     * Creates a counter that has seen no read.
     *
     * @param text text to count
     */
    CountingText(@NotNull final String text) {
        this.text = text;
    }

    /**
     * Returns the number of units read so far.
     *
     * @return number of calls of {@link #charAt(int)}
     */
    long reads() {
        return this.reads;
    }

    /**
     * Returns the length of the text.
     *
     * @return number of UTF-16 units
     */
    @Override
    public int length() {
        return this.text.length();
    }

    /**
     * Reads and counts one unit.
     *
     * @param index index of the unit
     * @return the unit
     */
    @Override
    public char charAt(final int index) {
        this.reads++;
        return this.text.charAt(index);
    }

    /**
     * Refuses to hand out units that nobody counts.
     *
     * @param start first unit
     * @param end end of the part
     * @return never
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public CharSequence subSequence(final int start, final int end) {
        throw new UnsupportedOperationException("a part would not be counted");
    }

    /**
     * Returns the text.
     *
     * @return the counted text
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}
