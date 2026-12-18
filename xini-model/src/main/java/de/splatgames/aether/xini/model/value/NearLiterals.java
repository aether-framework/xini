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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Finds bounded ASCII-case corrections that turn text into a valid literal value.
 *
 * <p>Suggestions are checked by the same classifiers as ordinary values and are returned only when the corrected text
 * has a value. Inputs longer than 64 UTF-16 units are deliberately ignored so a finding's detail stays bounded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NearLiterals {

    /**
     * Maximum text length considered for a suggestion.
     */
    private static final int MAX_LENGTH = 64;

    /**
     * Prevents construction of the stateless finder.
     */
    private NearLiterals() {
    }

    /**
     * Finds the first valid ASCII-case correction in language precedence order.
     *
     * @param text exact text-classified spelling
     * @return a near-literal finding, or {@code null}
     * @throws IllegalStateException if a recognized temporal suggestion has no temporal form
     */
    @Nullable
    static LiteralFinding find(@NotNull final String text) {
        if (text.length() > MAX_LENGTH) {
            return null;
        }
        if (!text.equals("true") && equalsAsciiCase(text, "true")) {
            return near("a boolean", "true");
        }
        if (!text.equals("false") && equalsAsciiCase(text, "false")) {
            return near("a boolean", "false");
        }
        final String[] reals = {"NaN", "Infinity", "+Infinity", "-Infinity"};
        for (final String candidate : reals) {
            if (!text.equals(candidate) && equalsAsciiCase(text, candidate)) {
                return near("a double", candidate);
            }
        }

        final int sign = !text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-') ? 1 : 0;
        if (sign + 2 <= text.length() && text.charAt(sign) == '0') {
            final char prefix = text.charAt(sign + 1);
            if (prefix == 'X' || prefix == 'O' || prefix == 'B') {
                final String candidate = text.substring(0, sign + 1) + asciiLower(prefix)
                        + text.substring(sign + 2);
                final ClassifiedLiteral integer = NumberForms.integer(candidate);
                if (integer != null && integer.value() != null) {
                    return near("an integer", candidate);
                }
            }
        }

        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        if (shape != null && shape.category() == UnitLiteralShape.Category.OTHER) {
            final String duration = respellUnits(shape, UnitLiterals.DURATION.units());
            if (duration != null && UnitLiterals.DURATION.evaluate(duration).outcome() == UnitLiterals.Outcome.VALUE) {
                return near("a duration", duration);
            }
            if (shape.size() == 1) {
                final String size = respellUnits(shape, UnitLiterals.SIZE.units());
                if (size != null && UnitLiterals.SIZE.evaluate(size).outcome() == UnitLiterals.Outcome.VALUE) {
                    return near("a size", size);
                }
            }
        }

        final String upper = asciiUpper(text);
        if (!upper.equals(text)) {
            final ClassifiedLiteral period = TemporalForms.period(upper);
            if (period != null && period.value() != null) {
                return near("a period", upper);
            }
            final ClassifiedLiteral temporal = TemporalForms.temporal(upper);
            if (temporal != null && temporal.value() != null) {
                final String subject = switch (temporal.style().form()) {
                    case DATE -> "a date";
                    case TIME -> "a time";
                    case DATETIME, OFFSET_DATETIME -> "a date and time";
                    default -> throw new IllegalStateException("non-temporal suggestion");
                };
                return near(subject, upper);
            }
        }
        return null;
    }

    /**
     * Replaces every unit with its case-exact table spelling.
     *
     * @param shape source shape
     * @param units candidate table names
     * @return corrected text, or {@code null} when a unit has no ASCII-case match
     */
    @Nullable
    private static String respellUnits(@NotNull final UnitLiteralShape shape, @NotNull final List<String> units) {
        final StringBuilder result = new StringBuilder(shape.text().length());
        int copied = 0;
        for (int index = 0; index < shape.size(); index++) {
            final String sourceUnit = shape.unit(index);
            String replacement = null;
            for (final String unit : units) {
                if (equalsAsciiCase(sourceUnit, unit)) {
                    replacement = unit;
                    break;
                }
            }
            if (replacement == null) {
                return null;
            }
            result.append(shape.text(), copied, shape.unitStart(index));
            result.append(replacement);
            copied = shape.unitEnd(index);
        }
        result.append(shape.text(), copied, shape.text().length());
        final String candidate = result.toString();
        return candidate.equals(shape.text()) ? null : candidate;
    }

    /**
     * Creates the common near-literal finding shape.
     *
     * @param subject literal category words
     * @param detail corrected spelling
     * @return the finding
     */
    @NotNull
    private static LiteralFinding near(@NotNull final String subject, @NotNull final String detail) {
        return new LiteralFinding(LiteralFinding.Kind.NEAR_LITERAL, subject, detail);
    }

    /**
     * Compares equal-length strings after folding ASCII upper-case letters only.
     *
     * @param left first text
     * @param right second text
     * @return whether the ASCII-folded characters are equal
     */
    private static boolean equalsAsciiCase(@NotNull final String left, @NotNull final String right) {
        if (left.length() != right.length()) {
            return false;
        }
        for (int index = 0; index < left.length(); index++) {
            if (asciiLower(left.charAt(index)) != asciiLower(right.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Converts ASCII letters to upper case while preserving every other UTF-16 unit.
     *
     * @param text source text
     * @return converted text
     */
    @NotNull
    private static String asciiUpper(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            result.append(character >= 'a' && character <= 'z' ? (char) (character - ('a' - 'A')) : character);
        }
        return result.toString();
    }

    /**
     * Folds one ASCII upper-case letter to lower case.
     *
     * @param character source character
     * @return folded character
     */
    private static char asciiLower(final char character) {
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }
}
