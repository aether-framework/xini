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

package de.splatgames.aether.xini.model.condition;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;

/**
 * Represents one typed value visible to conditional evaluation.
 *
 * <p>Language version 1 admits only constants. String descriptions reveal their UTF-16 length but never their content;
 * {@link Constant#stringValue()} and {@link Constant#literal()} are the explicit text-bearing views. Values are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSymbols
 */
@ApiStatus.Experimental
public sealed interface SymbolValue permits SymbolValue.Constant {

    /**
     * Returns the value's condition-language type.
     *
     * @return non-null symbol type
     */
    @NotNull
    @Contract(pure = true)
    SymbolType type();

    /**
     * Creates a boolean symbol constant.
     *
     * @param value boolean payload
     * @return a new immutable constant
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Constant ofBool(final boolean value) {
        return new Constant(SymbolType.BOOL, value, 0L, null);
    }

    /**
     * Creates a signed 64-bit symbol constant.
     *
     * @param value integer payload
     * @return a new immutable constant
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Constant ofLong(final long value) {
        return new Constant(SymbolType.LONG, false, value, null);
    }

    /**
     * Creates a string symbol constant.
     *
     * @param value well-formed UTF-16 text
     * @return a new immutable constant
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains an unpaired surrogate
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Constant ofString(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (malformedIndex(value) >= 0) {
            throw new IllegalArgumentException("value must be well-formed UTF-16");
        }
        return new Constant(SymbolType.STRING, false, 0L, value);
    }

    /**
     * Finds the first unpaired surrogate without allocating intermediate text.
     *
     * @param value candidate text
     * @return malformed UTF-16 index, or {@code -1}
     */
    private static int malformedIndex(@NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    return index;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Stores one boolean, signed integer, or string constant.
     *
     * <p>Accessors reject a value of another type rather than converting it. Equality compares the type and its
     * payload.
     * String descriptions contain no payload text. Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    final class Constant implements SymbolValue {
        /**
         * Value type.
         */
        @NotNull
        private final SymbolType type;
        /**
         * Boolean payload when the type is boolean.
         */
        private final boolean booleanValue;
        /**
         * Integer payload when the type is long.
         */
        private final long longValue;
        /**
         * String payload when the type is string.
         */
        @Nullable
        private final String stringValue;

        /**
         * Stores exactly one typed payload.
         *
         * @param type payload type
         * @param booleanValue boolean payload
         * @param longValue integer payload
         * @param stringValue string payload, or {@code null}
         */
        private Constant(@NotNull final SymbolType type, final boolean booleanValue, final long longValue,
                         @Nullable final String stringValue) {
            this.type = type;
            this.booleanValue = booleanValue;
            this.longValue = longValue;
            this.stringValue = stringValue;
        }

        /**
         * Returns the value's condition-language type.
         *
         * @return non-null symbol type
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public SymbolType type() {
            return this.type;
        }

        /**
         * Returns the boolean payload without conversion.
         *
         * @return boolean payload
         * @throws IllegalStateException if {@link #type()} is not {@link SymbolType#BOOL}
         */
        @Contract(pure = true)
        public boolean booleanValue() {
            if (this.type != SymbolType.BOOL) {
                throw new IllegalStateException("symbol value is " + this.type.keyword() + ", not bool");
            }
            return this.booleanValue;
        }

        /**
         * Returns the signed integer payload without conversion.
         *
         * @return signed 64-bit payload
         * @throws IllegalStateException if {@link #type()} is not {@link SymbolType#LONG}
         */
        @Contract(pure = true)
        public long longValue() {
            if (this.type != SymbolType.LONG) {
                throw new IllegalStateException("symbol value is " + this.type.keyword() + ", not long");
            }
            return this.longValue;
        }

        /**
         * Returns the string payload without conversion.
         *
         * @return exact well-formed UTF-16 payload
         * @throws IllegalStateException if {@link #type()} is not {@link SymbolType#STRING}
         */
        @NotNull
        @Contract(pure = true)
        public String stringValue() {
            if (this.type != SymbolType.STRING) {
                throw new IllegalStateException("symbol value is " + this.type.keyword() + ", not string");
            }
            return Objects.requireNonNull(this.stringValue, "stringValue");
        }

        /**
         * Returns a source literal that reads as the same symbol value.
         *
         * <p>Strings use double quotes and escape backslash, quote, common controls, and other ISO controls. No locale
         * participates in integer or boolean formatting.
         *
         * @return canonical source literal
         */
        @NotNull
        @Contract(pure = true)
        public String literal() {
            return switch (this.type) {
                case BOOL -> Boolean.toString(this.booleanValue);
                case LONG -> Long.toString(this.longValue);
                case STRING -> quote(Objects.requireNonNull(this.stringValue, "stringValue"));
            };
        }

        /**
         * Quotes one validated string constant.
         *
         * @param value string payload
         * @return escaped double-quoted literal
         */
        @NotNull
        private static String quote(@NotNull final String value) {
            final StringBuilder result = new StringBuilder(value.length() + 2);
            result.append('"');
            for (int index = 0; index < value.length();) {
                final int codePoint = value.codePointAt(index);
                index += Character.charCount(codePoint);
                switch (codePoint) {
                    case '\\' -> result.append("\\\\");
                    case '"' -> result.append("\\\"");
                    case '\n' -> result.append("\\n");
                    case '\r' -> result.append("\\r");
                    case '\t' -> result.append("\\t");
                    default -> {
                        if (Character.isISOControl(codePoint)) {
                            result.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(Locale.ROOT))
                                    .append('}');
                        } else {
                            result.appendCodePoint(codePoint);
                        }
                    }
                }
            }
            return result.append('"').toString();
        }

        /**
         * Compares the type and its selected payload.
         *
         * @param other candidate value
         * @return whether both constants carry the same typed payload
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof final Constant that) || this.type != that.type) {
                return false;
            }
            return switch (this.type) {
                case BOOL -> this.booleanValue == that.booleanValue;
                case LONG -> this.longValue == that.longValue;
                case STRING -> Objects.equals(this.stringValue, that.stringValue);
            };
        }

        /**
         * Hashes the type and selected payload.
         *
         * @return deterministic structural hash
         */
        @Override
        @SuppressWarnings("EnumOrdinal")
        public int hashCode() {
            final int payload = switch (this.type) {
                case BOOL -> Boolean.hashCode(this.booleanValue);
                case LONG -> Long.hashCode(this.longValue);
                case STRING -> Objects.hashCode(this.stringValue);
            };
            return 31 * this.type.ordinal() + payload;
        }

        /**
         * Returns the type and a bounded non-secret description.
         *
         * @return payload for booleans and integers, or only the UTF-16 length for strings
         */
        @NotNull
        @Override
        public String toString() {
            return switch (this.type) {
                case BOOL -> "bool " + this.booleanValue;
                case LONG -> "long " + this.longValue;
                case STRING -> "string(" + Objects.requireNonNull(this.stringValue, "stringValue").length()
                        + " units)";
            };
        }
    }
}
