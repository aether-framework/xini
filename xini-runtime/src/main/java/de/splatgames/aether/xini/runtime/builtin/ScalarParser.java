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
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.LiteralStyle;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads the literals of one scalar type from texts.
 *
 * <p>A text is accepted if a file may write it bare for a key of the type. Nothing is trimmed or repaired. Every other
 * text gives an error that quotes its start and names the reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScalarParser {

    /**
     * Largest number of UTF-16 units of a text that is read; the time to read a number grows faster than its length.
     */
    private static final int MAX_LENGTH = 4_096;

    /**
     * Largest number of characters an error quotes.
     */
    private static final int MAX_QUOTED = 40;

    /**
     * Type to read.
     */
    @NotNull
    private final XiniType type;

    /**
     * Creates a parser.
     *
     * @param type type to read
     */
    private ScalarParser(@NotNull final XiniType type) {
        this.type = type;
    }

    /**
     * Creates the parser of a type.
     *
     * @param type integer, {@code float}, {@code double}, {@code boolean}, {@code char}, {@code duration}, {@code size}
     *             or a quantity type
     * @return parser for the type
     * @throws IllegalArgumentException if the type is another one
     */
    @NotNull
    static ScalarParser of(@NotNull final XiniType type) {
        final boolean number = type.minValue() != null || type.equals(XiniType.FLOAT) || type.equals(XiniType.DOUBLE);
        if (!number && !type.equals(XiniType.BOOLEAN) && !type.equals(XiniType.CHAR) && !hasUnits(type)) {
            throw Shapes.refused(type);
        }
        return new ScalarParser(type);
    }

    /**
     * Reads a text and charges the result.
     *
     * @param context active execution context
     * @param text text to read
     * @param maxLength largest number of UTF-16 units of an error
     * @return {@code Ok} with the value, or {@code Err} with the reason
     */
    @NotNull
    XiniVariant parse(@NotNull final ExecutionContext context, @NotNull final String text, final int maxLength) {
        if (text.length() > MAX_LENGTH) {
            return error(context, "the text is too long", maxLength);
        }
        if (this.type.equals(XiniType.CHAR)) {
            return text.codePointCount(0, text.length()) == 1 ? XiniVariant.ok(context, (long) text.codePointAt(0))
                    : error(context, this.mismatch(text), maxLength);
        }
        final ClassifiedLiteral literal = LiteralClassifier.classify(text);
        final Conformance conformance = this.conform(literal);
        if (conformance.conforms()) {
            return XiniVariant.ok(context, Values.fromModel(conformance.value(), this.type, VariantTypes.NONE));
        }
        final String reason = this.reason(literal, conformance);
        if (reason != null) {
            return error(context, quote(text) + reason, maxLength);
        }
        return error(context, this.hasLeadingZero(text) ? "leading zero in " + quote(text) : this.mismatch(text),
                maxLength);
    }

    /**
     * Reports whether the values of a type are written with units.
     *
     * @param type type to look at
     * @return {@code true} for {@code duration}, {@code size} and the quantity types
     */
    private static boolean hasUnits(@NotNull final XiniType type) {
        return type.equals(XiniType.DURATION) || type.equals(XiniType.SIZE) || type.kind() == XiniValueKind.QUANTITY;
    }

    /**
     * Conforms a literal to the type.
     *
     * @param literal literal to conform
     * @return value of the type, or the failure
     */
    @NotNull
    private Conformance conform(@NotNull final ClassifiedLiteral literal) {
        final XiniValue value = literal.value();
        return LiteralClassifier.conform(value == null || this.type.kind() == XiniValueKind.QUANTITY
                ? new XiniValue.Text(literal.text(), XiniType.STRING, literal.text()) : value, this.type);
    }

    /**
     * Names the reason for which a literal of the right form is no value of the type.
     *
     * @param literal refused literal
     * @param conformance its failure
     * @return words behind the quoted text, or {@code null} if the text has another form
     */
    @Nullable
    private String reason(@NotNull final ClassifiedLiteral literal, @NotNull final Conformance conformance) {
        final LiteralStyle.Form form = literal.style().form();
        final boolean sameForm = this.type.equals(XiniType.DURATION) && form == LiteralStyle.Form.DURATION
                || this.type.equals(XiniType.SIZE) && form == LiteralStyle.Form.SIZE;
        final LiteralFinding.Kind finding = sameForm && !literal.findings().isEmpty()
                ? literal.findings().getFirst().kind() : null;
        if (conformance.outcome() == Conformance.Outcome.OUT_OF_RANGE
                || finding == LiteralFinding.Kind.NUMBER_OUT_OF_RANGE) {
            return " does not fit " + this.type.name();
        }
        if (conformance.outcome() == Conformance.Outcome.NOT_EXACT
                || finding == LiteralFinding.Kind.FRACTIONAL_BASE_UNIT) {
            return " is not exactly " + this.named();
        }
        final boolean number = (form == LiteralStyle.Form.INTEGER || form == LiteralStyle.Form.FLOAT)
                && literal.style().suffix() == LiteralStyle.NO_SUFFIX && hasDigit(literal.text());
        return number && hasUnits(this.type) ? " has no unit of " + this.type.name() : null;
    }

    /**
     * Reports whether a text has the form of the type once the zeros in front of its first digit are gone.
     *
     * @param text refused text
     * @return {@code true} if only leading zeros keep the text from being a literal
     */
    private boolean hasLeadingZero(@NotNull final String text) {
        final int sign = text.startsWith("+") || text.startsWith("-") ? 1 : 0;
        int digit = sign;
        while (digit + 1 < text.length() && text.charAt(digit) == '0' && isDigit(text.charAt(digit + 1))) {
            digit++;
        }
        if (digit == sign) {
            return false;
        }
        final ClassifiedLiteral literal = LiteralClassifier.classify(text.substring(0, sign) + text.substring(digit));
        final Conformance conformance = this.conform(literal);
        return conformance.conforms() || this.reason(literal, conformance) != null;
    }

    /**
     * Reports whether a number is written with digits.
     *
     * @param text literal of a number
     * @return {@code false} for {@code Infinity} and {@code NaN}
     */
    private static boolean hasDigit(@NotNull final String text) {
        return text.chars().anyMatch(unit -> isDigit((char) unit));
    }

    /**
     * Reports whether a unit is a decimal digit of a number.
     *
     * @param unit UTF-16 unit
     * @return {@code true} for the ASCII digits
     */
    private static boolean isDigit(final char unit) {
        return unit >= '0' && unit <= '9';
    }

    /**
     * Writes the error for a text of another form.
     *
     * @param text refused text
     * @return error
     */
    @NotNull
    private String mismatch(@NotNull final String text) {
        return quote(text) + " is not " + this.named();
    }

    /**
     * Returns the name of the type with its article.
     *
     * @return {@code an} in front of a vowel other than {@code u}, which the types with {@code u} do not sound like
     */
    @NotNull
    private String named() {
        return ("AEIOaeio".indexOf(this.type.name().charAt(0)) >= 0 ? "an " : "a ") + this.type.name();
    }

    /**
     * Quotes the start of a text.
     *
     * @param text text to quote
     * @return at most forty characters in quotation marks, with dots if the text goes on
     */
    @NotNull
    private static String quote(@NotNull final String text) {
        final boolean whole = text.codePointCount(0, text.length()) <= MAX_QUOTED;
        return '\'' + (whole ? text : text.substring(0, text.offsetByCodePoints(0, MAX_QUOTED)) + "...") + '\'';
    }

    /**
     * Creates an error and charges its text.
     *
     * @param context active execution context
     * @param reason text of the error
     * @param maxLength largest number of UTF-16 units of the text
     * @return the error
     */
    @NotNull
    private static XiniVariant error(@NotNull final ExecutionContext context, @NotNull final String reason,
                                     final int maxLength) {
        Charges.string(context, reason.length(), maxLength);
        return XiniVariant.err(context, reason);
    }
}
