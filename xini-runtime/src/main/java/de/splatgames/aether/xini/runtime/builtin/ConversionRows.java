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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.value.Conversions;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements the conversions between the numeric types and from and to {@code char}.
 *
 * <p>The source and the target are looked up while the call is compiled, so running code holds one conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConversionRows {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private ConversionRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions that convert numbers.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("numeric.to", Shapes.CONSTANT, ConversionRows::exact),
                new BuiltinFunction("numeric.try_to", Shapes.OPTIONAL, ConversionRows::attempt),
                new BuiltinFunction("numeric.saturating_to", Shapes.CONSTANT, ConversionRows::saturating),
                new BuiltinFunction("numeric.rounding_to", Shapes.CONSTANT, ConversionRows::rounding),
                new BuiltinFunction("char.to", Shapes.CONSTANT, (call, cost) -> {
                    requireCodePoint(call);
                    return Shapes.longToLong(call, cost, (context, value) -> Conversions.fromChar(value));
                }),
                new BuiltinFunction("char.try_to", Shapes.OPTIONAL, (call, cost) -> {
                    requireCodePoint(call);
                    return Shapes.longToOptional(call, cost, (context, value) -> Conversions.fromChar(value));
                }));
    }

    /**
     * Requires a sized integer type.
     *
     * @param type type to look up
     * @return kind of the type
     * @throws IllegalArgumentException if the type is another one
     */
    @NotNull
    static IntegerKind integer(@NotNull final XiniType type) {
        final IntegerKind kind = IntegerKind.of(type);
        if (kind == null) {
            throw Shapes.refused(type);
        }
        return kind;
    }

    /**
     * Requires a floating-point type.
     *
     * @param type type to look up
     * @return kind of the type
     * @throws IllegalArgumentException if the type is another one
     */
    @NotNull
    static FloatKind real(@NotNull final XiniType type) {
        final FloatKind kind = FloatKind.of(type);
        if (kind == null) {
            throw Shapes.refused(type);
        }
        return kind;
    }

    /**
     * Compiles a conversion that traps if the value is not exactly one of the target.
     *
     * @param call call site with the target as its type argument
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode exact(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType source = Shapes.atom(call, 0);
        final XiniType target = Shapes.target(call);
        final FloatKind toReal = FloatKind.of(target);
        final FloatKind fromReal = FloatKind.of(source);
        if (fromReal != null) {
            if (toReal != null) {
                return Shapes.doubleToDouble(call, cost, (context, value) ->
                        Conversions.toFloat(context, fromReal, value, toReal));
            }
            final IntegerKind to = integer(target);
            return Shapes.doubleToLong(call, cost, (context, value) ->
                    Conversions.toInteger(context, fromReal, value, to));
        }
        final IntegerKind from = integer(source);
        if (toReal != null) {
            return Shapes.longToDouble(call, cost, (context, value) ->
                    Conversions.toFloat(context, from, value, toReal));
        }
        if (isCharacter(from, target)) {
            return Shapes.longToLong(call, cost, Conversions::toChar);
        }
        final IntegerKind to = integer(target);
        return Shapes.longToLong(call, cost, (context, value) -> Conversions.toInteger(context, from, value, to));
    }

    /**
     * Compiles a conversion that is absent if the value is not exactly one of the target.
     *
     * @param call call site with the target as its type argument
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode attempt(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType source = Shapes.atom(call, 0);
        final XiniType target = Shapes.target(call);
        final FloatKind toReal = FloatKind.of(target);
        final FloatKind fromReal = FloatKind.of(source);
        if (fromReal != null) {
            if (toReal != null) {
                return Shapes.doubleToOptional(call, cost, (context, value) ->
                        Conversions.fitsFloat(fromReal, value, toReal)
                                ? Conversions.toFloat(context, fromReal, value, toReal) : null);
            }
            final IntegerKind to = integer(target);
            return Shapes.doubleToOptional(call, cost, (context, value) ->
                    Conversions.fitsInteger(fromReal, value, to)
                            ? Conversions.toInteger(context, fromReal, value, to) : null);
        }
        final IntegerKind from = integer(source);
        if (toReal != null) {
            return Shapes.longToOptional(call, cost, (context, value) ->
                    Conversions.fitsFloat(from, value, toReal)
                            ? Conversions.toFloat(context, from, value, toReal) : null);
        }
        if (isCharacter(from, target)) {
            return Shapes.longToOptional(call, cost, (context, value) -> Conversions.fitsChar(value) ? value : null);
        }
        final IntegerKind to = integer(target);
        return Shapes.longToOptional(call, cost, (context, value) ->
                Conversions.fitsInteger(from, value, to) ? value : null);
    }

    /**
     * Compiles a conversion to an integer type that ends at the bounds of the target.
     *
     * @param call call site with the target as its type argument
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode saturating(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType source = Shapes.atom(call, 0);
        final IntegerKind to = integer(Shapes.target(call));
        final FloatKind fromReal = FloatKind.of(source);
        if (fromReal != null) {
            return Shapes.doubleToLong(call, cost, (context, value) ->
                    Conversions.saturateToInteger(fromReal, value, to));
        }
        final IntegerKind from = integer(source);
        return Shapes.longToLong(call, cost, (context, value) -> Conversions.saturateToInteger(from, value, to));
    }

    /**
     * Compiles a conversion to a floating-point type that gives the nearest number of the target.
     *
     * @param call call site with the target as its type argument
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode rounding(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType source = Shapes.atom(call, 0);
        final FloatKind to = real(Shapes.target(call));
        final FloatKind fromReal = FloatKind.of(source);
        if (fromReal != null) {
            return Shapes.doubleToDouble(call, cost, (context, value) ->
                    Conversions.roundToFloat(fromReal, value, to));
        }
        final IntegerKind from = integer(source);
        return Shapes.longToDouble(call, cost, (context, value) -> Conversions.roundToFloat(from, value, to));
    }

    /**
     * Reports whether an integer becomes a character.
     *
     * @param from kind of the source
     * @param target type of the result
     * @return {@code true} if the target is {@code char}
     * @throws IllegalArgumentException if it is, and the source is another type than {@code u32}
     */
    private static boolean isCharacter(@NotNull final IntegerKind from, @NotNull final XiniType target) {
        if (!target.equals(XiniType.CHAR)) {
            return false;
        }
        if (from != IntegerKind.U32) {
            throw Shapes.refused(from.type());
        }
        return true;
    }

    /**
     * Requires a call that turns a character into its code point.
     *
     * @param call call site
     * @throws IllegalArgumentException if the receiver is no {@code char} or the target is not {@code u32}
     */
    private static void requireCodePoint(@NotNull final BuiltinCall call) {
        CharRows.requireCharacter(call);
        final XiniType target = Shapes.target(call);
        if (IntegerKind.of(target) != IntegerKind.U32) {
            throw Shapes.refused(target);
        }
    }
}
