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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the result crossing a script function boundary.
 *
 * <p>A result is a key type, no value, or {@code Result<T, E>}, where success is a key type or unit and error is a
 * non-optional key type.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=functionResultTypes :
 * final FunctionResultType value = FunctionResultType.of(XiniType.LONG);
 * final FunctionResultType unit = FunctionResultType.unit();
 * final FunctionResultType result = FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING);
 * final FunctionResultType unitResult = FunctionResultType.unitResultOf(XiniType.STRING);
 * return List.of(value.name(), unit.name(), result.name(), unitResult.name());
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FunctionResultType {

    /**
     * Identifies the three boundary result shapes.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * Success carries a key value.
         */
        VALUE,
        /**
         * Success carries no value.
         */
        UNIT,
        /**
         * Success or failure follows a declared result.
         */
        RESULT
    }

    /**
     * Shared unit result.
     */
    @NotNull private static final FunctionResultType UNIT_RESULT = new FunctionResultType(Kind.UNIT, null, null);

    /**
     * Result shape.
     */
    @NotNull private final Kind kind;
    /**
     * Success key type, absent for unit success.
     */
    @Nullable private final XiniType valueType;
    /**
     * Error key type of a result.
     */
    @Nullable private final XiniType errorType;

    /**
     * Stores one validated result shape.
     * @param kind result shape
     * @param valueType success key type
     * @param errorType error key type
     */
    private FunctionResultType(@NotNull final Kind kind, @Nullable final XiniType valueType,
                               @Nullable final XiniType errorType) {
        this.kind = kind;
        this.valueType = valueType;
        this.errorType = errorType;
    }

    /**
     * Creates a key-valued function result.
     * @param type result key type
     * @return validated result
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the type is not key-storable
     */
    @NotNull
    public static FunctionResultType of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        requireStorable(type, "function result");
        return new FunctionResultType(Kind.VALUE, type, null);
    }

    /**
     * Returns the shared no-value result.
     * @return unit result
     */
    @NotNull
    public static FunctionResultType unit() {
        return UNIT_RESULT;
    }

    /**
     * Creates a value-or-error result.
     * @param value success key type
     * @param error non-optional error key type
     * @return validated result
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if either type is invalid for its position
     */
    @NotNull
    public static FunctionResultType resultOf(@NotNull final XiniType value, @NotNull final XiniType error) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(error, "error");
        requireStorable(value, "function result");
        requireError(error);
        return new FunctionResultType(Kind.RESULT, value, error);
    }

    /**
     * Creates a no-value-or-error result.
     * @param error non-optional error key type
     * @return validated result
     * @throws NullPointerException if {@code error} is {@code null}
     * @throws IllegalArgumentException if the error type is optional or not key-storable
     */
    @NotNull
    public static FunctionResultType unitResultOf(@NotNull final XiniType error) {
        Objects.requireNonNull(error, "error");
        requireError(error);
        return new FunctionResultType(Kind.RESULT, null, error);
    }

    /**
     * Converts an accepted checker result by shape without declaration lookup.
     * @param type checker result type
     * @return boundary result, or {@code null} when no valid shape exists
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    public static FunctionResultType from(@NotNull final CheckType type) {
        Objects.requireNonNull(type, "type");
        if (type.form() == CheckType.Form.UNIT) {
            return unit();
        }
        if (type.form() == CheckType.Form.RESULT) {
            final CheckType value = type.arguments().getFirst();
            final CheckType error = type.arguments().get(1);
            final XiniType errorType = error.toKeyType();
            if (errorType == null || errorType.isOptional()) {
                return null;
            }
            final XiniType valueType = value.form() == CheckType.Form.UNIT ? null : value.toKeyType();
            if (value.form() != CheckType.Form.UNIT && valueType == null) {
                return null;
            }
            try {
                return valueType == null ? unitResultOf(errorType) : resultOf(valueType, errorType);
            } catch (final IllegalArgumentException ignored) {
                return null;
            }
        }
        final XiniType keyType = type.toKeyType();
        if (keyType == null) {
            return null;
        }
        try {
            return of(keyType);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Returns the result shape.
     *
     * @return shape
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }
    /**
     * Returns the success key type.
     * @return type, or null for unit
     */
    @Nullable
    public XiniType valueType() {
        return this.valueType;
    }
    /**
     * Returns the error key type.
     * @return error type exactly for a result
     */
    @Nullable
    public XiniType errorType() {
        return this.errorType;
    }

    /**
     * Converts to the checker representation.
     * @return equal checker type
     */
    @NotNull
    public CheckType toCheckType() {
        return switch (this.kind) {
            case VALUE -> CheckType.of(this.valueType);
            case UNIT -> CheckType.UNIT;
            case RESULT -> CheckType.resultOf(this.valueType == null ? CheckType.UNIT : CheckType.of(this.valueType),
                    CheckType.of(this.errorType));
        };
    }

    /**
     * Returns the canonical script spelling.
     * @return result type name
     */
    @NotNull
    public String name() {
        return toCheckType().name();
    }

    /**
     * Compares result shape and payload types.
     * @param other value to compare
     * @return whether both results are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof FunctionResultType that && this.kind == that.kind
                && Objects.equals(this.valueType, that.valueType) && Objects.equals(this.errorType, that.errorType));
    }

    /**
     * Returns the structural hash.
     *
     * @return hash
     */
    @SuppressWarnings("EnumOrdinal")
    @Override
    public int hashCode() {
        return Objects.hash(this.kind.ordinal(), this.valueType, this.errorType);
    }

    /**
     * Returns the canonical script spelling.
     *
     * @return {@link #name()}
     */
    @NotNull
    @Override
    public String toString() {
        return name();
    }

    /**
     * Rejects a type that a key cannot store.
     *
     * <p>Named types are accepted without declaration lookup because a later checking stage resolves their members.
     *
     * @param type key type
     * @param position description of the result position
     * @throws IllegalArgumentException if the type is not storable
     */
    static void requireStorable(@NotNull final XiniType type, @NotNull final String position) {
        final TypeVerdict verdict = TypeRules.keyStorable(CheckType.of(type), TypeMembers.OPAQUE);
        if (!verdict.isAccepted()) {
            throw new IllegalArgumentException(type.name() + " cannot be a " + position + ": " + verdict.phrase());
        }
    }

    /**
     * Rejects an invalid result error type.
     * @param error error key type
     * @throws IllegalArgumentException if optional or not storable
     */
    private static void requireError(@NotNull final XiniType error) {
        if (error.isOptional()) {
            throw new IllegalArgumentException("the error type of a Result cannot be optional: " + error.name());
        }
        requireStorable(error, "function result");
    }
}
