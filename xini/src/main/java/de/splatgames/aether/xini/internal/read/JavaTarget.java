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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.Objects;
import java.util.UUID;

/**
 * Describes one supported Java target and its XINI conversion type.
 *
 * <p>The table is immutable and contains no configuration value. Primitive classes share the target of their wrapper.
 * Enum targets are created on demand from read-only class metadata.
 *
 * @param <T> Java result type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JavaTarget<T> {

    /**
     * Identifies adaptations that are not expressed by a XINI type alone.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Ordinary carrier with no adaptation.
         */
        DIRECT,
        /**
         * Integer carrier narrowed to byte.
         */
        BYTE,
        /**
         * Integer carrier narrowed to short.
         */
        SHORT,
        /**
         * One-scalar string narrowed to a Java character.
         */
        CHARACTER,
        /**
         * Offset date-time converted to an instant.
         */
        INSTANT,
        /**
         * Decoded text parsed as a path.
         */
        PATH,
        /**
         * Decoded text parsed as a URI.
         */
        URI,
        /**
         * Decoded text parsed as a UUID.
         */
        UUID,
        /**
         * Decoded text matched against enum constants.
         */
        ENUM,
        /**
         * Quantity of whatever type the value has, so no single XINI type describes the target.
         */
        QUANTITY
    }

    /**
     * Boolean target.
     */
    public static final JavaTarget<Boolean> BOOLEAN = direct(Boolean.class, XiniType.BOOLEAN, "boolean", true);
    /**
     * Signed 32-bit integer target.
     */
    public static final JavaTarget<Integer> INT = direct(Integer.class, XiniType.INT, "int", true);
    /**
     * Signed 64-bit integer target.
     */
    public static final JavaTarget<Long> LONG = direct(Long.class, XiniType.LONG, "long", true);
    /**
     * Binary32 target.
     */
    public static final JavaTarget<Float> FLOAT = direct(Float.class, XiniType.FLOAT, "float", true);
    /**
     * Binary64 target.
     */
    public static final JavaTarget<Double> DOUBLE = direct(Double.class, XiniType.DOUBLE, "double", true);
    /**
     * Unbounded integer target.
     */
    public static final JavaTarget<BigInteger> BIG_INT = direct(BigInteger.class, XiniType.BIGINT, "bigint", true);
    /**
     * Arbitrary-precision decimal target.
     */
    public static final JavaTarget<BigDecimal> DECIMAL = direct(BigDecimal.class, XiniType.DECIMAL, "decimal", true);
    /**
     * Duration target.
     */
    public static final JavaTarget<Duration> DURATION = direct(Duration.class, XiniType.DURATION, "duration", true);
    /**
     * Byte-size target.
     */
    public static final JavaTarget<Long> SIZE = direct(Long.class, XiniType.SIZE, "size", true);
    /**
     * Local date target.
     */
    public static final JavaTarget<LocalDate> DATE = direct(LocalDate.class, XiniType.DATE, "date", false);
    /**
     * Local time target.
     */
    public static final JavaTarget<LocalTime> TIME = direct(LocalTime.class, XiniType.TIME, "time", false);
    /**
     * Local date-time target.
     */
    public static final JavaTarget<LocalDateTime> DATE_TIME = direct(
            LocalDateTime.class, XiniType.DATETIME, "datetime", false);
    /**
     * Offset date-time target.
     */
    public static final JavaTarget<OffsetDateTime> OFFSET_DATE_TIME = direct(
            OffsetDateTime.class, XiniType.OFFSET_DATETIME, "offsetdatetime", false);
    /**
     * String target.
     */
    public static final JavaTarget<String> STRING = direct(String.class, XiniType.STRING, "string", false);
    /**
     * Target for a quantity of any type.
     */
    public static final JavaTarget<XiniQuantity> QUANTITY = new JavaTarget<>(
            XiniQuantity.class, null, "quantity", Kind.QUANTITY, false);

    /**
     * Result class, including an enum class.
     */
    @NotNull
    private final Class<T> type;
    /**
     * XINI conversion type, or null for a text-rule target.
     */
    @Nullable
    private final XiniType latticeType;
    /**
     * Type name used in diagnostics.
     */
    @NotNull
    private final String expected;
    /**
     * Result adaptation.
     */
    @NotNull
    private final Kind kind;
    /**
     * Whether the facade exposes a lenient accessor for the target.
     */
    private final boolean lenientGetter;

    /**
     * Stores one target-table row.
     *
     * @param type Java result class
     * @param latticeType XINI conversion type or null
     * @param expected diagnostic type name
     * @param kind adaptation kind
     * @param lenientGetter whether a lenient accessor exists
     */
    private JavaTarget(@NotNull final Class<T> type, @Nullable final XiniType latticeType,
                       @NotNull final String expected, @NotNull final Kind kind, final boolean lenientGetter) {
        this.type = type;
        this.latticeType = latticeType;
        this.expected = expected;
        this.kind = kind;
        this.lenientGetter = lenientGetter;
    }

    /**
     * Looks up a supported scalar Java class.
     *
     * @param <T> requested Java type
     * @param type class to look up
     * @return the target, or {@code null} when unsupported
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    public static <T> JavaTarget<T> of(@NotNull final Class<T> type) {
        Objects.requireNonNull(type, "type");
        final Class<?> boxed = box(type);
        final JavaTarget<?> target;
        if (boxed == String.class) {
            target = STRING;
        } else if (boxed == Boolean.class) {
            target = BOOLEAN;
        } else if (boxed == Integer.class) {
            target = INT;
        } else if (boxed == Long.class) {
            target = LONG;
        } else if (boxed == Float.class) {
            target = FLOAT;
        } else if (boxed == Double.class) {
            target = DOUBLE;
        } else if (boxed == BigInteger.class) {
            target = BIG_INT;
        } else if (boxed == BigDecimal.class) {
            target = DECIMAL;
        } else if (boxed == Duration.class) {
            target = DURATION;
        } else if (boxed == Period.class) {
            target = direct(Period.class, XiniType.PERIOD, "period", false);
        } else if (boxed == LocalDate.class) {
            target = DATE;
        } else if (boxed == LocalTime.class) {
            target = TIME;
        } else if (boxed == LocalDateTime.class) {
            target = DATE_TIME;
        } else if (boxed == OffsetDateTime.class) {
            target = OFFSET_DATE_TIME;
        } else if (boxed == Byte.class) {
            target = new JavaTarget<>(Byte.class, XiniType.sized(8, true), "i8", Kind.BYTE, false);
        } else if (boxed == Short.class) {
            target = new JavaTarget<>(Short.class, XiniType.sized(16, true), "i16", Kind.SHORT, false);
        } else if (boxed == Character.class) {
            target = new JavaTarget<>(Character.class, XiniType.CHAR, "char", Kind.CHARACTER, false);
        } else if (boxed == Instant.class) {
            target = new JavaTarget<>(Instant.class, XiniType.OFFSET_DATETIME, "offsetdatetime", Kind.INSTANT, false);
        } else if (boxed == Path.class) {
            target = new JavaTarget<>(Path.class, null, "path", Kind.PATH, false);
        } else if (boxed == URI.class) {
            target = new JavaTarget<>(URI.class, null, "uri", Kind.URI, false);
        } else if (boxed == UUID.class) {
            target = new JavaTarget<>(UUID.class, null, "uuid", Kind.UUID, false);
        } else if (boxed == XiniQuantity.class) {
            target = QUANTITY;
        } else if (boxed.isEnum()) {
            target = enumTarget(boxed);
        } else {
            return null;
        }
        return castTarget(target);
    }

    /**
     * Creates the target of one lenient read into a given quantity type.
     *
     * @param quantityType quantity type; an optional type stands for its non-optional form
     * @return target that converts to exactly that type
     * @throws NullPointerException if {@code quantityType} is {@code null}
     * @throws IllegalArgumentException if {@code quantityType} is not a quantity type
     */
    @NotNull
    public static JavaTarget<XiniQuantity> quantity(@NotNull final XiniType quantityType) {
        Objects.requireNonNull(quantityType, "quantityType");
        if (quantityType.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException("not a quantity type: " + Bounded.head(quantityType.name()));
        }
        final XiniType plain = quantityType.nonOptional();
        return direct(XiniQuantity.class, plain, plain.name(), false);
    }

    /**
     * Creates a direct target row.
     *
     * @param <T> result type
     * @param type Java result class
     * @param latticeType XINI type
     * @param expected diagnostic type name
     * @param lenientGetter whether a lenient accessor exists
     * @return a new target row
     */
    @NotNull
    private static <T> JavaTarget<T> direct(@NotNull final Class<T> type, @NotNull final XiniType latticeType,
                                            @NotNull final String expected, final boolean lenientGetter) {
        return new JavaTarget<>(type, latticeType, expected, Kind.DIRECT, lenientGetter);
    }

    /**
     * Boxes a supported primitive class.
     *
     * @param type requested class
     * @return wrapper or unchanged class
     */
    @NotNull
    private static Class<?> box(@NotNull final Class<?> type) {
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type;
    }

    /**
     * Creates an enum target after erasure-safe metadata validation.
     *
     * @param type enum class
     * @return enum target
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static JavaTarget<?> enumTarget(@NotNull final Class<?> type) {
        return new JavaTarget<>((Class<? extends Enum<?>>) type, null, "enum " + type.getSimpleName(),
                Kind.ENUM, true);
    }

    /**
     * Restores the caller's type after the class table selected the matching row.
     *
     * @param <T> requested type
     * @param target selected row
     * @return selected row under the requested type
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> JavaTarget<T> castTarget(@NotNull final JavaTarget<?> target) {
        return (JavaTarget<T>) target;
    }

    /**
     * Returns the Java result class.
     *
     * @return result class
     */
    @NotNull
    public Class<T> type() {
        return this.type;
    }

    /**
     * Returns the type name used by access diagnostics.
     *
     * @return bounded type name
     */
    @NotNull
    public String expected() {
        return this.expected;
    }

    /**
     * Returns the XINI conversion type.
     *
     * @return conversion type, or {@code null} for a text-rule target
     */
    @Nullable
    public XiniType latticeType() {
        return this.latticeType;
    }

    /**
     * Reports whether the public lenient view exposes this target.
     *
     * @return lenient-accessor flag
     */
    public boolean hasLenientGetter() {
        return this.lenientGetter;
    }

    /**
     * Returns the adaptation category used by the conversion driver.
     *
     * @return target kind
     */
    @NotNull
    Kind kind() {
        return this.kind;
    }
}
