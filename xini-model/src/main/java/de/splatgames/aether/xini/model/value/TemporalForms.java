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

import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAccessor;
import java.util.List;

/**
 * Recognizes period, date and time literal forms without exception-driven validation.
 *
 * <p>Fixed-position date and time fields are checked before a JDK carrier is created. Period magnitudes are decoded
 * only after their complete ordered grammar is known.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
final class TemporalForms {

    /**
     * Prevents construction of the stateless scanner.
     */
    private TemporalForms() {
    }

    /**
     * Classifies one complete calendar-period spelling.
     *
     * @param text exact candidate text
     * @return the classification, or {@code null} when the period grammar does not match
     * @throws IllegalStateException if the decoder rejects a syntactically validated period component
     */
    @Nullable
    static ClassifiedLiteral period(@NotNull final String text) {
        int position = 0;
        final boolean negative;
        if (!text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-')) {
            negative = text.charAt(0) == '-';
            position++;
        } else {
            negative = false;
        }
        if (position >= text.length() || text.charAt(position) != 'P') {
            return null;
        }
        position++;
        final long[] values = new long[4];
        final char[] names = {'Y', 'M', 'W', 'D'};
        int partCount = 0;
        for (int component = 0; component < names.length && position < text.length(); component++) {
            final int start = position;
            position = scanDecimal(text, position);
            if (position < 0) {
                return null;
            }
            if (position == start) {
                continue;
            }
            if (position >= text.length() || text.charAt(position) != names[component]) {
                position = start;
                continue;
            }
            final IntegerResult decoded = IntegerLiterals.parseLong(text, start, position, 10, '_', false);
            if (decoded instanceof IntegerResult.Malformed) {
                throw new IllegalStateException("validated period component was rejected by the decoder");
            }
            values[component] = decoded instanceof IntegerResult.Value value ? value.bits() : Long.MAX_VALUE;
            partCount++;
            position++;
        }
        if (partCount == 0 || position != text.length()) {
            return null;
        }

        final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.PERIOD).sign(text)
                .partCount(partCount).separators(text.indexOf('_') >= 0).build();
        final long limit = negative ? 2_147_483_648L : Integer.MAX_VALUE;
        if (values[0] > limit || values[1] > limit || values[2] > limit || values[3] > limit) {
            return outOfRange(text, style);
        }
        final long days = values[2] * 7L + values[3];
        if (days > limit) {
            return outOfRange(text, style);
        }
        final int years = signed(values[0], negative);
        final int months = signed(values[1], negative);
        final int totalDays = signed(days, negative);
        final Period value = Period.of(years, months, totalDays);
        return new ClassifiedLiteral(text, new XiniValue.PeriodValue(value, text), style, List.of());
    }

    /**
     * Classifies one complete local or offset date-and-time spelling.
     *
     * @param text exact candidate text
     * @return the classification, or {@code null} when no temporal grammar matches
     * @throws IllegalStateException if a recognized shape has no temporal form
     */
    @Nullable
    static ClassifiedLiteral temporal(@NotNull final String text) {
        final Shape shape = temporalShape(text);
        if (shape == null) {
            return null;
        }
        final LiteralStyle style = new LiteralStyle.Builder(shape.form).seconds(shape.seconds)
                .fraction(shape.fractionDigits > 0).fractionDigits(shape.fractionDigits)
                .zuluOffset(shape.zulu).build();
        final String subject = switch (shape.form) {
            case DATE -> "date";
            case TIME -> "time";
            case DATETIME, OFFSET_DATETIME -> "date and time";
            default -> throw new IllegalStateException("non-temporal shape");
        };
        if (!validFields(shape)) {
            return new ClassifiedLiteral(text, null, style,
                    List.of(new LiteralFinding(LiteralFinding.Kind.INVALID_DATE_TIME, subject, null)));
        }
        final TemporalAccessor carrier;
        final XiniType type;
        if (shape.form == LiteralStyle.Form.DATE) {
            carrier = LocalDate.of(shape.year, shape.month, shape.day);
            type = XiniType.DATE;
        } else {
            final LocalTime time = LocalTime.of(shape.hour, shape.minute, shape.second, shape.nano);
            if (shape.form == LiteralStyle.Form.TIME) {
                carrier = time;
                type = XiniType.TIME;
            } else {
                final LocalDate date = LocalDate.of(shape.year, shape.month, shape.day);
                final LocalDateTime dateTime = LocalDateTime.of(date, time);
                if (shape.form == LiteralStyle.Form.DATETIME) {
                    carrier = dateTime;
                    type = XiniType.DATETIME;
                } else {
                    final int offsetSeconds = shape.offsetSign * (shape.offsetHour * 3_600
                            + shape.offsetMinute * 60);
                    carrier = OffsetDateTime.of(dateTime, ZoneOffset.ofTotalSeconds(offsetSeconds));
                    type = XiniType.OFFSET_DATETIME;
                }
            }
        }
        return new ClassifiedLiteral(text, new XiniValue.Temporal(carrier, type, text), style, List.of());
    }

    /**
     * Recognizes fixed temporal positions and extracts numeric fields.
     *
     * @param text candidate text
     * @return extracted shape, or {@code null}
     */
    @Nullable
    private static Shape temporalShape(@NotNull final String text) {
        if (text.length() == 10 && dateSyntax(text, 0)) {
            return new Shape(LiteralStyle.Form.DATE, number(text, 0, 4), number(text, 5, 7),
                    number(text, 8, 10), 0, 0, 0, 0, false, 0, false, 0, 0, 0);
        }
        if (timeSyntax(text, 0, text.length())) {
            return timeShape(text, 0, text.length(), LiteralStyle.Form.TIME, 0, 0, 0);
        }
        if (text.length() < 16 || !dateSyntax(text, 0) || text.charAt(10) != 'T') {
            return null;
        }
        int timeEnd = text.length();
        boolean zulu = false;
        int offsetSign = 0;
        int offsetHour = 0;
        int offsetMinute = 0;
        LiteralStyle.Form form = LiteralStyle.Form.DATETIME;
        if (text.charAt(text.length() - 1) == 'Z') {
            zulu = true;
            timeEnd--;
            form = LiteralStyle.Form.OFFSET_DATETIME;
        } else if (text.length() >= 6) {
            final int offsetStart = text.length() - 6;
            final char sign = text.charAt(offsetStart);
            if ((sign == '+' || sign == '-') && digits(text, offsetStart + 1, offsetStart + 3)
                    && text.charAt(offsetStart + 3) == ':'
                    && digits(text, offsetStart + 4, offsetStart + 6)) {
                offsetSign = sign == '-' ? -1 : 1;
                offsetHour = number(text, offsetStart + 1, offsetStart + 3);
                offsetMinute = number(text, offsetStart + 4, offsetStart + 6);
                timeEnd = offsetStart;
                form = LiteralStyle.Form.OFFSET_DATETIME;
            }
        }
        if (!timeSyntax(text, 11, timeEnd)) {
            return null;
        }
        final Shape time = timeShape(text, 11, timeEnd, form, offsetSign, offsetHour, offsetMinute);
        return new Shape(form, number(text, 0, 4), number(text, 5, 7), number(text, 8, 10),
                time.hour, time.minute, time.second, time.nano, time.seconds, time.fractionDigits, zulu,
                offsetSign, offsetHour, offsetMinute);
    }

    /**
     * Extracts a validated time range.
     *
     * @param text source text
     * @param start inclusive time start
     * @param end exclusive time end
     * @param form target form
     * @param offsetSign offset sign
     * @param offsetHour offset hour
     * @param offsetMinute offset minute
     * @return extracted shape
     */
    @NotNull
    private static Shape timeShape(@NotNull final String text, final int start, final int end,
                                   @NotNull final LiteralStyle.Form form, final int offsetSign,
                                   final int offsetHour, final int offsetMinute) {
        final int hour = number(text, start, start + 2);
        final int minute = number(text, start + 3, start + 5);
        final boolean seconds = end > start + 5;
        final int second = seconds ? number(text, start + 6, start + 8) : 0;
        int fractionDigits = 0;
        int nano = 0;
        if (seconds && end > start + 8) {
            fractionDigits = end - (start + 9);
            nano = number(text, start + 9, end);
            for (int index = fractionDigits; index < 9; index++) {
                nano *= 10;
            }
        }
        return new Shape(form, 0, 0, 0, hour, minute, second, nano, seconds, fractionDigits,
                false, offsetSign, offsetHour, offsetMinute);
    }

    /**
     * Tests fixed local-time syntax in a range.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether the range is {@code hh:mm}, {@code hh:mm:ss}, or has a one-to-nine digit fraction
     */
    private static boolean timeSyntax(@NotNull final String text, final int start, final int end) {
        final int length = end - start;
        if (length != 5 && length != 8 && (length < 10 || length > 18)) {
            return false;
        }
        if (!digits(text, start, start + 2) || text.charAt(start + 2) != ':'
                || !digits(text, start + 3, start + 5)) {
            return false;
        }
        if (length == 5) {
            return true;
        }
        if (text.charAt(start + 5) != ':' || !digits(text, start + 6, start + 8)) {
            return false;
        }
        return length == 8 || (text.charAt(start + 8) == '.' && digits(text, start + 9, end));
    }

    /**
     * Tests fixed four-digit date syntax.
     *
     * @param text source text
     * @param start inclusive date start
     * @return whether ten characters have the date shape
     */
    private static boolean dateSyntax(@NotNull final String text, final int start) {
        return start + 10 <= text.length() && digits(text, start, start + 4) && text.charAt(start + 4) == '-'
                && digits(text, start + 5, start + 7) && text.charAt(start + 7) == '-'
                && digits(text, start + 8, start + 10);
    }

    /**
     * Validates extracted calendar, clock and offset fields.
     *
     * @param shape extracted shape
     * @return whether every field is in range
     */
    private static boolean validFields(@NotNull final Shape shape) {
        if (shape.form != LiteralStyle.Form.TIME) {
            if (shape.month < 1 || shape.month > 12 || shape.day < 1
                    || shape.day > monthLength(shape.year, shape.month)) {
                return false;
            }
        }
        if (shape.form != LiteralStyle.Form.DATE
                && (shape.hour > 23 || shape.minute > 59 || shape.second > 59)) {
            return false;
        }
        return shape.form != LiteralStyle.Form.OFFSET_DATETIME || shape.zulu
                || (shape.offsetHour <= 18 && shape.offsetMinute <= 59
                && (shape.offsetHour != 18 || shape.offsetMinute == 0));
    }

    /**
     * Returns a Gregorian month's length.
     *
     * @param year year from 0 through 9999
     * @param month month from 1 through 12
     * @return month length
     */
    private static int monthLength(final int year, final int month) {
        return switch (month) {
            case 2 -> Year.isLeap(year) ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
    }

    /**
     * Scans one period decimal with no leading zero and valid separators.
     *
     * @param text source text
     * @param start inclusive start
     * @return exclusive end, {@code start} for no digits, or {@code -1} for malformed separators or leading zero
     */
    private static int scanDecimal(@NotNull final String text, final int start) {
        if (start >= text.length() || text.charAt(start) < '0' || text.charAt(start) > '9') {
            return start;
        }
        if (text.charAt(start) == '0' && start + 1 < text.length()
                && ((text.charAt(start + 1) >= '0' && text.charAt(start + 1) <= '9')
                || text.charAt(start + 1) == '_')) {
            return -1;
        }
        int position = start;
        while (position < text.length() && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
            position++;
            if (position < text.length() && text.charAt(position) == '_') {
                if (position + 1 >= text.length() || text.charAt(position + 1) < '0'
                        || text.charAt(position + 1) > '9') {
                    return -1;
                }
                position++;
            }
        }
        return position;
    }

    /**
     * Tests whether a range contains only ASCII digits.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether every character is a digit and the range is non-empty
     */
    private static boolean digits(@NotNull final String text, final int start, final int end) {
        if (start >= end || start < 0 || end > text.length()) {
            return false;
        }
        for (int index = start; index < end; index++) {
            if (text.charAt(index) < '0' || text.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Parses a short validated ASCII decimal range.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return primitive value
     */
    private static int number(@NotNull final String text, final int start, final int end) {
        int result = 0;
        for (int index = start; index < end; index++) {
            result = result * 10 + text.charAt(index) - '0';
        }
        return result;
    }

    /**
     * Applies a leading period sign without overflowing on 2^31.
     *
     * @param magnitude non-negative magnitude at most 2^31
     * @param negative whether to negate it
     * @return exact signed component
     */
    private static int signed(final long magnitude, final boolean negative) {
        return negative ? (int) -magnitude : (int) magnitude;
    }

    /**
     * Creates the period range-failure result.
     *
     * @param text source text
     * @param style matched period style
     * @return text with the range finding
     */
    @NotNull
    private static ClassifiedLiteral outOfRange(@NotNull final String text, @NotNull final LiteralStyle style) {
        return new ClassifiedLiteral(text, null, style,
                List.of(new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, "a period", null)));
    }

    /**
     * Stores extracted temporal fields before validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Shape {
        /**
         * Matched temporal form.
         */
        @NotNull
        private final LiteralStyle.Form form;
        /**
         * Year field.
         */
        private final int year;
        /**
         * Month field.
         */
        private final int month;
        /**
         * Day field.
         */
        private final int day;
        /**
         * Hour field.
         */
        private final int hour;
        /**
         * Minute field.
         */
        private final int minute;
        /**
         * Second field.
         */
        private final int second;
        /**
         * Nanosecond field.
         */
        private final int nano;
        /**
         * Whether seconds occur.
         */
        private final boolean seconds;
        /**
         * Written fraction precision.
         */
        private final int fractionDigits;
        /**
         * Whether the offset is {@code Z}.
         */
        private final boolean zulu;
        /**
         * Offset sign, or zero.
         */
        private final int offsetSign;
        /**
         * Offset hour.
         */
        private final int offsetHour;
        /**
         * Offset minute.
         */
        private final int offsetMinute;

        /**
         * Stores extracted temporal fields.
         *
         * @param form matched form
         * @param year year
         * @param month month
         * @param day day
         * @param hour hour
         * @param minute minute
         * @param second second
         * @param nano nanosecond
         * @param seconds seconds presence
         * @param fractionDigits fraction precision
         * @param zulu Zulu-offset presence
         * @param offsetSign offset sign
         * @param offsetHour offset hour
         * @param offsetMinute offset minute
         */
        private Shape(@NotNull final LiteralStyle.Form form, final int year, final int month, final int day,
                      final int hour, final int minute, final int second, final int nano, final boolean seconds,
                      final int fractionDigits, final boolean zulu, final int offsetSign, final int offsetHour,
                      final int offsetMinute) {
            this.form = form;
            this.year = year;
            this.month = month;
            this.day = day;
            this.hour = hour;
            this.minute = minute;
            this.second = second;
            this.nano = nano;
            this.seconds = seconds;
            this.fractionDigits = fractionDigits;
            this.zulu = zulu;
            this.offsetSign = offsetSign;
            this.offsetHour = offsetHour;
            this.offsetMinute = offsetMinute;
        }
    }
}
