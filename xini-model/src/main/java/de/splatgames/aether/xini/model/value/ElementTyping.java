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

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Computes and joins the inference shapes of homogeneous composite elements.
 *
 * <p>Shapes defer numeric adaptation until every sibling has been inspected. Wrapper joins and type resolution peel
 * list and map layers iteratively, so a maximum-depth value does not consume the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ElementTyping {

    /**
     * Largest signed 32-bit value.
     */
    @NotNull
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
    /**
     * Smallest signed 32-bit value.
     */
    @NotNull
    private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);
    /**
     * Largest signed 64-bit value.
     */
    @NotNull
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    /**
     * Smallest signed 64-bit value.
     */
    @NotNull
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    /**
     * Largest unsigned 64-bit value.
     */
    @NotNull
    private static final BigInteger U64_MAX = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

    /**
     * Prevents construction of the static typing helper.
     */
    private ElementTyping() {
    }

    /**
     * Builds the deferred inference shape of one already-classified scalar.
     *
     * @param value classified scalar value
     * @return immutable scalar shape
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if a composite or special value is supplied
     */
    @NotNull
    static Shape shapeOf(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof XiniValue.Int integer && integer.isAdaptable()) {
            final BigInteger number = integer.value();
            return Shape.adaptInt(number, number, exactFloat(number), exactDouble(number));
        }
        if (value instanceof XiniValue.Real real && real.isAdaptable()) {
            return Shape.adaptReal(floatAdaptable(real));
        }
        if (value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                || value instanceof XiniValue.Struct || value instanceof XiniValue.Script
                || value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("shapeOf requires a data scalar");
        }
        return Shape.fixed(value.type());
    }

    /**
     * Joins two element shapes symmetrically.
     *
     * @param first one sibling shape
     * @param second another sibling shape
     * @return joined shape, or {@code null} when no common inferred type exists
     * @throws NullPointerException if either shape is {@code null}
     */
    @Nullable
    static Shape join(@NotNull final Shape first, @NotNull final Shape second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        Shape left = first;
        Shape right = second;
        final List<ShapeKind> wrappers = new ArrayList<>();
        while (true) {
            if (left.kind == ShapeKind.EMPTY_LIST && right.kind == ShapeKind.EMPTY_LIST) {
                left = Shape.emptyList();
                break;
            }
            if (left.kind == ShapeKind.EMPTY_MAP && right.kind == ShapeKind.EMPTY_MAP) {
                left = Shape.emptyMap();
                break;
            }
            if (left.kind == ShapeKind.EMPTY_LIST && right.kind == ShapeKind.LIST) {
                left = right;
                break;
            }
            if (right.kind == ShapeKind.EMPTY_LIST && left.kind == ShapeKind.LIST) {
                break;
            }
            if (left.kind == ShapeKind.EMPTY_MAP && right.kind == ShapeKind.MAP) {
                left = right;
                break;
            }
            if (right.kind == ShapeKind.EMPTY_MAP && left.kind == ShapeKind.MAP) {
                break;
            }
            if (left.kind == ShapeKind.LIST && right.kind == ShapeKind.LIST) {
                wrappers.add(ShapeKind.LIST);
                left = Objects.requireNonNull(left.element, "left.element");
                right = Objects.requireNonNull(right.element, "right.element");
                continue;
            }
            if (left.kind == ShapeKind.MAP && right.kind == ShapeKind.MAP) {
                wrappers.add(ShapeKind.MAP);
                left = Objects.requireNonNull(left.element, "left.element");
                right = Objects.requireNonNull(right.element, "right.element");
                continue;
            }
            left = joinScalar(left, right);
            break;
        }
        if (left == null) {
            return null;
        }
        for (int index = wrappers.size() - 1; index >= 0; index--) {
            left = wrappers.get(index) == ShapeKind.LIST ? Shape.list(left) : Shape.map(left);
        }
        return left;
    }

    /**
     * Resolves a deferred shape to its concrete default type.
     *
     * @param shape shape to resolve
     * @return non-optional concrete type
     * @throws NullPointerException if {@code shape} is {@code null}
     * @throws IllegalStateException if an integer shape lies outside every inference range
     */
    @NotNull
    static XiniType resolve(@NotNull final Shape shape) {
        Objects.requireNonNull(shape, "shape");
        Shape current = shape;
        final List<ShapeKind> wrappers = new ArrayList<>();
        while (current.kind == ShapeKind.LIST || current.kind == ShapeKind.MAP) {
            wrappers.add(current.kind);
            current = Objects.requireNonNull(current.element, "shape.element");
        }
        XiniType type = switch (current.kind) {
            case ADAPT_INT -> resolveInteger(current);
            case ADAPT_REAL -> XiniType.DOUBLE;
            case FIXED -> Objects.requireNonNull(current.type, "shape.type");
            case EMPTY_LIST -> XiniType.listOf(XiniType.STRING);
            case EMPTY_MAP -> XiniType.mapOf(XiniType.STRING);
            case LIST, MAP -> throw new IllegalStateException("wrapper was not peeled");
        };
        for (int index = wrappers.size() - 1; index >= 0; index--) {
            type = wrappers.get(index) == ShapeKind.LIST ? XiniType.listOf(type) : XiniType.mapOf(type);
        }
        return type;
    }

    /**
     * Adapts one classified scalar exactly to the target chosen for its composite.
     *
     * @param value classified scalar
     * @param target resolved target type
     * @return the original value or an exact re-typed adaptable numeric value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the requested adaptation is not exact or supported
     */
    @NotNull
    static XiniValue adapt(@NotNull final XiniValue value, @NotNull final XiniType target) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(target, "target");
        if (value.type().equals(target)) {
            return value;
        }
        if (value instanceof XiniValue.Int integer && integer.isAdaptable()) {
            if (target.equals(XiniType.LONG) || target.equals(XiniType.sized(64, false))) {
                return new XiniValue.Int(integer.value(), target, true, integer.sourceText());
            }
            if (target.equals(XiniType.DOUBLE)) {
                if (!exactDouble(integer.value())) {
                    throw new IllegalArgumentException("integer is not exact as double");
                }
                return new XiniValue.Real(integer.value().doubleValue(), target, true, integer.sourceText());
            }
            if (target.equals(XiniType.FLOAT)) {
                if (!exactFloat(integer.value())) {
                    throw new IllegalArgumentException("integer is not exact as float");
                }
                return new XiniValue.Real((double) integer.value().floatValue(), target, true, integer.sourceText());
            }
        }
        if (value instanceof XiniValue.Real real && real.isAdaptable() && target.equals(XiniType.FLOAT)) {
            final double narrowed;
            if (Double.isNaN(real.value()) || Double.isInfinite(real.value())) {
                narrowed = (double) (float) real.value();
            } else {
                final String source = real.sourceText();
                if (source == null) {
                    narrowed = (double) (float) real.value();
                } else {
                    final XiniValue classified = LiteralClassifier.classify(source + "F").value();
                    if (!(classified instanceof XiniValue.Real asFloat)) {
                        throw new IllegalArgumentException("real is not in float range");
                    }
                    narrowed = asFloat.value();
                }
            }
            return new XiniValue.Real(narrowed, XiniType.FLOAT, true, real.sourceText());
        }
        throw new IllegalArgumentException("cannot adapt " + value.type().name() + " to " + target.name());
    }

    /**
     * Joins two shapes after all common collection wrappers have been removed.
     *
     * <p>An adaptable integer interval must remain representable as {@code int}, {@code long}, or {@code u64}.
     * A negative lower bound and a maximum above {@link Long#MAX_VALUE} therefore reject at the second integer;
     * a later real sibling cannot change that mismatch.
     *
     * @param first left scalar or empty shape
     * @param second right scalar or empty shape
     * @return joined shape, or {@code null}
     */
    @Nullable
    private static Shape joinScalar(@NotNull final Shape first, @NotNull final Shape second) {
        if (first.kind == ShapeKind.ADAPT_INT && second.kind == ShapeKind.ADAPT_INT) {
            final BigInteger minimum = first.minimum.min(second.minimum);
            final BigInteger maximum = first.maximum.max(second.maximum);
            if (minimum.compareTo(LONG_MIN) < 0 || maximum.compareTo(U64_MAX) > 0
                    || (minimum.signum() < 0 && maximum.compareTo(LONG_MAX) > 0)) {
                return null;
            }
            return Shape.adaptInt(minimum, maximum, first.floatOk && second.floatOk,
                    first.doubleOk && second.doubleOk);
        }
        if (first.kind == ShapeKind.ADAPT_INT && second.kind == ShapeKind.ADAPT_REAL) {
            return first.doubleOk ? Shape.adaptReal(first.floatOk && second.floatOk) : null;
        }
        if (second.kind == ShapeKind.ADAPT_INT && first.kind == ShapeKind.ADAPT_REAL) {
            return second.doubleOk ? Shape.adaptReal(second.floatOk && first.floatOk) : null;
        }
        if (first.kind == ShapeKind.ADAPT_REAL && second.kind == ShapeKind.ADAPT_REAL) {
            return Shape.adaptReal(first.floatOk && second.floatOk);
        }
        if (first.kind == ShapeKind.ADAPT_INT && second.kind == ShapeKind.FIXED) {
            return joinIntegerFixed(first, second.type);
        }
        if (second.kind == ShapeKind.ADAPT_INT && first.kind == ShapeKind.FIXED) {
            return joinIntegerFixed(second, first.type);
        }
        if (first.kind == ShapeKind.ADAPT_REAL && second.kind == ShapeKind.FIXED) {
            return joinRealFixed(first, second.type);
        }
        if (second.kind == ShapeKind.ADAPT_REAL && first.kind == ShapeKind.FIXED) {
            return joinRealFixed(second, first.type);
        }
        if (first.kind == ShapeKind.FIXED && second.kind == ShapeKind.FIXED
                && Objects.equals(first.type, second.type)) {
            return first;
        }
        return null;
    }

    /**
     * Joins an adaptable integer with one fixed scalar type.
     *
     * @param integer adaptable integer shape
     * @param fixed fixed type
     * @return fixed result or {@code null}
     */
    @Nullable
    private static Shape joinIntegerFixed(@NotNull final Shape integer, @Nullable final XiniType fixed) {
        if (XiniType.LONG.equals(fixed) && fits(integer, LONG_MIN, LONG_MAX)) {
            return Shape.fixed(XiniType.LONG);
        }
        if (XiniType.FLOAT.equals(fixed) && integer.floatOk) {
            return Shape.fixed(XiniType.FLOAT);
        }
        if (XiniType.DOUBLE.equals(fixed) && integer.doubleOk) {
            return Shape.fixed(XiniType.DOUBLE);
        }
        return null;
    }

    /**
     * Joins an adaptable real with one fixed scalar type.
     *
     * @param real adaptable real shape
     * @param fixed fixed type
     * @return fixed result or {@code null}
     */
    @Nullable
    private static Shape joinRealFixed(@NotNull final Shape real, @Nullable final XiniType fixed) {
        if (XiniType.FLOAT.equals(fixed) && real.floatOk) {
            return Shape.fixed(XiniType.FLOAT);
        }
        if (XiniType.DOUBLE.equals(fixed)) {
            return Shape.fixed(XiniType.DOUBLE);
        }
        return null;
    }

    /**
     * Resolves the narrowest default integer type containing both bounds.
     *
     * @param shape adaptable integer shape
     * @return int, long or unsigned 64-bit type
     * @throws IllegalStateException if no default inference range contains the bounds
     */
    @NotNull
    private static XiniType resolveInteger(@NotNull final Shape shape) {
        if (fits(shape, INT_MIN, INT_MAX)) {
            return XiniType.INT;
        }
        if (fits(shape, LONG_MIN, LONG_MAX)) {
            return XiniType.LONG;
        }
        if (fits(shape, BigInteger.ZERO, U64_MAX)) {
            return XiniType.sized(64, false);
        }
        throw new IllegalStateException("adaptable integer shape lies outside inference ranges");
    }

    /**
     * Tests whether both bounds lie inside an inclusive range.
     *
     * @param shape adaptable integer shape
     * @param minimum inclusive range minimum
     * @param maximum inclusive range maximum
     * @return whether both bounds fit
     */
    private static boolean fits(@NotNull final Shape shape, @NotNull final BigInteger minimum,
                                @NotNull final BigInteger maximum) {
        return shape.minimum.compareTo(minimum) >= 0 && shape.maximum.compareTo(maximum) <= 0;
    }

    /**
     * Tests exact conversion of an integer to binary32.
     *
     * @param value exact integer
     * @return whether conversion preserves the number
     */
    private static boolean exactFloat(@NotNull final BigInteger value) {
        return new BigDecimal(value).compareTo(new BigDecimal((double) value.floatValue())) == 0;
    }

    /**
     * Tests exact conversion of an integer to binary64.
     *
     * @param value exact integer
     * @return whether conversion preserves the number
     */
    private static boolean exactDouble(@NotNull final BigInteger value) {
        return new BigDecimal(value).compareTo(new BigDecimal(value.doubleValue())) == 0;
    }

    /**
     * Tests whether an adaptable real can take the fixed float type under literal-rounding rules.
     *
     * @param value adaptable real
     * @return whether the corresponding float literal is accepted
     */
    private static boolean floatAdaptable(@NotNull final XiniValue.Real value) {
        if (Double.isNaN(value.value()) || Double.isInfinite(value.value())) {
            return true;
        }
        final String source = value.sourceText();
        if (source == null) {
            final float narrowed = (float) value.value();
            return (Float.isFinite(narrowed) && narrowed != 0.0F) || value.value() == 0.0D;
        }
        return LiteralClassifier.classify(source + "F").value() != null;
    }

    /**
     * Names scalar, wrapper and empty-composite shape forms.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ShapeKind {
        /**
         * Adaptable integer interval.
         */
        ADAPT_INT,
        /**
         * Adaptable binary64 literal.
         */
        ADAPT_REAL,
        /**
         * Fixed scalar type.
         */
        FIXED,
        /**
         * Non-empty list wrapper.
         */
        LIST,
        /**
         * Non-empty map wrapper.
         */
        MAP,
        /**
         * Empty list that can adopt a sibling list shape.
         */
        EMPTY_LIST,
        /**
         * Empty map that can adopt a sibling map shape.
         */
        EMPTY_MAP
    }

    /**
     * Stores one immutable deferred element type without recursively computing its type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Shape {
        /**
         * Shape form.
         */
        @NotNull
        private final ShapeKind kind;
        /**
         * Child shape of a list or map wrapper.
         */
        @Nullable
        private final Shape element;
        /**
         * Fixed scalar type.
         */
        @Nullable
        private final XiniType type;
        /**
         * Inclusive adaptable-integer lower bound.
         */
        @Nullable
        private final BigInteger minimum;
        /**
         * Inclusive adaptable-integer upper bound.
         */
        @Nullable
        private final BigInteger maximum;
        /**
         * Whether the adaptable numeric shape is valid at binary32 width.
         */
        private final boolean floatOk;
        /**
         * Whether an adaptable integer shape is exact at binary64 width.
         */
        private final boolean doubleOk;

        /**
         * Stores one already-validated shape form.
         *
         * @param kind shape form
         * @param element wrapper child
         * @param type fixed type
         * @param minimum integer lower bound
         * @param maximum integer upper bound
         * @param floatOk binary32 compatibility
         * @param doubleOk binary64 exactness
         */
        private Shape(@NotNull final ShapeKind kind, @Nullable final Shape element,
                      @Nullable final XiniType type, @Nullable final BigInteger minimum,
                      @Nullable final BigInteger maximum, final boolean floatOk, final boolean doubleOk) {
            this.kind = kind;
            this.element = element;
            this.type = type;
            this.minimum = minimum;
            this.maximum = maximum;
            this.floatOk = floatOk;
            this.doubleOk = doubleOk;
        }

        /**
         * Creates an adaptable integer interval.
         *
         * @param minimum inclusive lower bound
         * @param maximum inclusive upper bound
         * @param floatOk whether every value is exact as binary32
         * @param doubleOk whether every value is exact as binary64
         * @return new deferred integer shape
         */
        @NotNull
        static Shape adaptInt(@NotNull final BigInteger minimum, @NotNull final BigInteger maximum,
                              final boolean floatOk, final boolean doubleOk) {
            return new Shape(ShapeKind.ADAPT_INT, null, null, minimum, maximum, floatOk, doubleOk);
        }

        /**
         * Creates an adaptable real shape.
         *
         * @param floatOk whether literal-rounding permits binary32
         * @return new deferred real shape
         */
        @NotNull
        static Shape adaptReal(final boolean floatOk) {
            return new Shape(ShapeKind.ADAPT_REAL, null, null, null, null, floatOk, true);
        }

        /**
         * Creates a fixed scalar shape.
         *
         * @param type concrete scalar type
         * @return new fixed shape
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        static Shape fixed(@NotNull final XiniType type) {
            return new Shape(ShapeKind.FIXED, null, Objects.requireNonNull(type, "type"), null, null, false, false);
        }

        /**
         * Wraps a non-empty list element shape.
         *
         * @param element joined element shape
         * @return new list shape
         * @throws NullPointerException if {@code element} is {@code null}
         */
        @NotNull
        static Shape list(@NotNull final Shape element) {
            return new Shape(ShapeKind.LIST, Objects.requireNonNull(element, "element"), null,
                    null, null, false, false);
        }

        /**
         * Wraps a non-empty map value shape.
         *
         * @param element joined value shape
         * @return new map shape
         * @throws NullPointerException if {@code element} is {@code null}
         */
        @NotNull
        static Shape map(@NotNull final Shape element) {
            return new Shape(ShapeKind.MAP, Objects.requireNonNull(element, "element"), null,
                    null, null, false, false);
        }

        /**
         * Creates the adaptable empty-list shape.
         *
         * @return empty list shape
         */
        @NotNull
        static Shape emptyList() {
            return new Shape(ShapeKind.EMPTY_LIST, null, null, null, null, false, false);
        }

        /**
         * Creates the adaptable empty-map shape.
         *
         * @return empty map shape
         */
        @NotNull
        static Shape emptyMap() {
            return new Shape(ShapeKind.EMPTY_MAP, null, null, null, null, false, false);
        }

        /**
         * Returns the concrete type represented by the complete deferred shape.
         *
         * @return resolved type
         */
        @NotNull
        XiniType type() {
            return resolve(this);
        }

        /**
         * Compares shape trees iteratively through their resolved type and scalar adaptation facts.
         *
         * @param other candidate object
         * @return structural equality
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Shape shape)) {
                return false;
            }
            Shape left = this;
            Shape right = shape;
            while (left.kind == right.kind && (left.kind == ShapeKind.LIST || left.kind == ShapeKind.MAP)) {
                left = Objects.requireNonNull(left.element, "left.element");
                right = Objects.requireNonNull(right.element, "right.element");
            }
            return left.kind == right.kind && Objects.equals(left.type, right.type)
                    && Objects.equals(left.minimum, right.minimum) && Objects.equals(left.maximum, right.maximum)
                    && left.floatOk == right.floatOk && left.doubleOk == right.doubleOk;
        }

        /**
         * Hashes wrapper order and scalar adaptation facts iteratively.
         *
         * @return deterministic structural hash
         */
        @Override
        public int hashCode() {
            int hash = 1;
            Shape current = this;
            while (current.kind == ShapeKind.LIST || current.kind == ShapeKind.MAP) {
                hash = 31 * hash + current.kind.name().hashCode();
                current = Objects.requireNonNull(current.element, "shape.element");
            }
            hash = 31 * hash + current.kind.name().hashCode();
            hash = 31 * hash + Objects.hashCode(current.type);
            hash = 31 * hash + Objects.hashCode(current.minimum);
            hash = 31 * hash + Objects.hashCode(current.maximum);
            hash = 31 * hash + Boolean.hashCode(current.floatOk);
            return 31 * hash + Boolean.hashCode(current.doubleOk);
        }

        /**
         * Returns a bounded description through the resolved type name.
         *
         * @return resolved type name
         */
        @NotNull
        @Override
        public String toString() {
            return "Shape[" + this.type().name() + "]";
        }
    }
}
