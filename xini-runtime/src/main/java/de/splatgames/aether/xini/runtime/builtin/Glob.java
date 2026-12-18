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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;

/**
 * Matches a whole text against a pattern with {@code *}, {@code ?} and classes such as {@code [a-c_]}.
 *
 * <p>{@code *} stands for any text, {@code ?} for one character and a class for one of its characters. A class holds
 * characters and ranges and is never empty; {@code -} at its start or its end is the character itself. Nothing escapes
 * a character, {@code [*]} matches a star. A class that starts with {@code !} or {@code ^} is refused, because other
 * languages read it as a negation. The whole pattern is checked before the text is looked at.
 *
 * <p>Only the last star is ever tried again, one character further on. So each character of the text meets each part of
 * the pattern at most once for one place of that star, and the units read in the text are no more than the product of
 * both lengths and the length of the text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Glob {

    /**
     * Mask of the number of comparisons after which the match looks for a cancelled context.
     */
    private static final int POLL_MASK = 1_024 - 1;

    /**
     * Code point that no character has.
     */
    private static final int NO_CHARACTER = -1;

    /**
     * Active execution context.
     */
    @NotNull
    private final ExecutionContext context;

    /**
     * Pattern to match.
     */
    @NotNull
    private final CharSequence pattern;

    /**
     * Number of comparisons so far.
     */
    private int comparisons;

    /**
     * Whether the class read last holds the character it was read for.
     */
    private boolean member;

    /**
     * Creates a matcher for one call.
     *
     * @param context active execution context
     * @param pattern pattern to match
     */
    private Glob(@NotNull final ExecutionContext context, @NotNull final CharSequence pattern) {
        this.context = context;
        this.pattern = pattern;
    }

    /**
     * Reports whether a pattern matches a whole text.
     *
     * @param context active execution context
     * @param text text to match
     * @param pattern pattern
     * @return {@code true} if the pattern matches from the first to the last character
     * @throws XiniTrap with {@code XINI3009} if the pattern is malformed
     */
    static boolean matches(@NotNull final ExecutionContext context, @NotNull final CharSequence text,
                           @NotNull final CharSequence pattern) {
        final Glob glob = new Glob(context, pattern);
        glob.validate();
        return glob.match(text);
    }

    /**
     * Checks every class of the pattern.
     *
     * @throws XiniTrap if a class is malformed
     */
    private void validate() {
        int at = 0;
        while (at < this.pattern.length()) {
            this.count();
            at = this.pattern.charAt(at) == '[' ? this.readClass(at, NO_CHARACTER) : at + 1;
        }
    }

    /**
     * Matches the checked pattern.
     *
     * @param text text to match
     * @return {@code true} if the whole text matches
     */
    private boolean match(@NotNull final CharSequence text) {
        final int end = this.pattern.length();
        int part = 0;
        int at = 0;
        int afterStar = -1;
        int restart = 0;
        while (at < text.length()) {
            this.count();
            final char unit = part < end ? this.pattern.charAt(part) : '\0';
            if (part < end && unit == '*') {
                part++;
                if (part == end) {
                    return true;
                }
                afterStar = part;
                restart = at;
                continue;
            }
            int width = 0;
            int next = part + 1;
            if (part < end) {
                if (unit == '?') {
                    width = Character.charCount(characterAt(text, at));
                } else if (unit == '[') {
                    final int character = characterAt(text, at);
                    next = this.readClass(part, character);
                    width = this.member ? Character.charCount(character) : 0;
                } else if (unit == text.charAt(at)) {
                    width = 1;
                }
            }
            if (width > 0) {
                at += width;
                part = next;
            } else if (afterStar >= 0) {
                restart += Character.charCount(characterAt(text, restart));
                at = restart;
                part = afterStar;
            } else {
                return false;
            }
        }
        while (part < end && this.pattern.charAt(part) == '*') {
            this.count();
            part++;
        }
        return part == end;
    }

    /**
     * Reads one class and looks for a character in it.
     *
     * <p>Every unit of the class is read once. The answer is kept in {@link #member}.
     *
     * @param open position of the opening bracket
     * @param character code point to look for
     * @return position behind the closing bracket
     * @throws XiniTrap if the class is malformed
     */
    private int readClass(final int open, final int character) {
        this.member = false;
        int at = open + 1;
        int unit = this.classUnit(open, at);
        if (unit == ']' || unit == '!' || unit == '^') {
            throw this.malformed(at);
        }
        while (unit != ']') {
            final int start = at;
            final int first = this.classCharacter(open, at, unit);
            int last = first;
            at += Character.charCount(first);
            unit = this.classUnit(open, at);
            if (unit == '-') {
                at++;
                unit = this.classUnit(open, at);
                if (unit == ']') {
                    this.member |= character == '-';
                } else {
                    last = this.classCharacter(open, at, unit);
                    at += Character.charCount(last);
                    unit = this.classUnit(open, at);
                }
            }
            if (first > last) {
                throw this.malformed(start);
            }
            this.member |= first <= character && character <= last;
        }
        return at + 1;
    }

    /**
     * Reads one unit of a class.
     *
     * @param open position of the opening bracket
     * @param at position of the unit
     * @return the unit
     * @throws XiniTrap if the pattern ends before the class does
     */
    private int classUnit(final int open, final int at) {
        this.count();
        if (at >= this.pattern.length()) {
            throw this.malformed(open);
        }
        return this.pattern.charAt(at);
    }

    /**
     * Completes a character of a class whose first unit is read.
     *
     * @param open position of the opening bracket
     * @param at position of the first unit
     * @param unit the first unit
     * @return code point of the character
     * @throws XiniTrap if the pattern ends inside the character
     */
    private int classCharacter(final int open, final int at, final int unit) {
        return Character.isHighSurrogate((char) unit)
                ? Character.toCodePoint((char) unit, (char) this.classUnit(open, at + 1)) : unit;
    }

    /**
     * Reads a character and no unit more than it has.
     *
     * @param text text to read
     * @param at position of its first unit
     * @return code point of the character
     */
    private static int characterAt(@NotNull final CharSequence text, final int at) {
        final char unit = text.charAt(at);
        return Character.isHighSurrogate(unit) ? Character.toCodePoint(unit, text.charAt(at + 1)) : unit;
    }

    /**
     * Counts one comparison and looks for a cancelled context from time to time.
     */
    private void count() {
        this.comparisons++;
        if ((this.comparisons & POLL_MASK) == 0) {
            this.context.checkpoint();
        }
    }

    /**
     * Creates the trap for a malformed pattern.
     *
     * @param at UTF-16 position of the mistake, shown as the number of characters in front of it
     * @return trap to throw
     */
    @NotNull
    private XiniTrap malformed(final int at) {
        return Shapes.failure(this.context, "the pattern is not valid at position "
                + Character.codePointCount(this.pattern, 0, at));
    }
}
