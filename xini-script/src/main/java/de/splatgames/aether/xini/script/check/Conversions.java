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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeMembers;
import de.splatgames.aether.xini.script.type.TypeRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Knows which built-in type a value converts to, and names the way when a script wrote another type.
 *
 * <p>The check of a call {@code x.to<T>()} and every help that offers a conversion ask the same rule, so a help never
 * names a conversion that the checker rejects.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class Conversions {

    /**
     * The signatures of the language.
     */
    @NotNull private static final BuiltinSignatures SIGNATURES = BuiltinSignatures.standard();

    /**
     * Members of the declared types, for the bounds.
     */
    @NotNull private final TypeMembers types;
    /**
     * Minor version of the language that the file uses. It decides which methods exist.
     */
    private final int minor;

    /**
     * Stores the types and the version of a file.
     *
     * @param types members of the declared types
     * @param minor minor version of the language that the file uses
     * @throws NullPointerException if {@code types} is {@code null}
     */
    Conversions(@NotNull final TypeMembers types, final int minor) {
        this.types = Objects.requireNonNull(types, "types");
        this.minor = minor;
    }

    /**
     * Reports whether a conversion method accepts a type argument.
     *
     * @param signature the method, or {@code null} when the receiver has no such method
     * @param from the type of the receiver
     * @param to the type that the call names
     * @return {@code true} if {@code from} converts to {@code to}
     */
    boolean accepts(@Nullable final BuiltinSignature signature, @NotNull final CheckType from,
                    @NotNull final CheckType to) {
        final BuiltinSignature.TypeParameter named = signature == null ? null : named(signature);
        return named != null && named.bound().accepts(to, this.types)
                && (!to.equals(CheckType.CHAR) || from.equals(CheckType.builtIn("u32")));
    }

    /**
     * Finds the type parameter that a call of a method names.
     *
     * @param signature the method
     * @return the parameter, or {@code null} when the method takes no type argument
     */
    @Nullable
    static BuiltinSignature.TypeParameter named(@NotNull final BuiltinSignature signature) {
        BuiltinSignature.TypeParameter named = null;
        for (final BuiltinSignature.TypeParameter parameter : signature.typeParameters()) {
            named = parameter.explicit() ? parameter : named;
        }
        return named;
    }

    /**
     * Finds the method that turns a value of the wrong type into one of the wanted type.
     *
     * <p>A number with a fraction is rounded first, because its plain conversion to an integer stops at every value
     * that has one.
     *
     * @param from the type of the value
     * @param to the wanted type
     * @param shown the wanted type as the file writes it
     * @param position how a method call can be written behind the value
     * @return the help, or {@code null} when no conversion exists or none can be written there
     */
    @Nullable
    String mismatchHelp(@NotNull final CheckType from, @NotNull final CheckType to, @NotNull final String shown,
                        @NotNull final Draft.Postfix position) {
        if (position == Draft.Postfix.NONE) {
            return null;
        }
        final String start = position == Draft.Postfix.PARENTHESES ? "put parentheses around it and " : "";
        if (from.equals(CheckType.STRING) && !to.equals(CheckType.STRING)) {
            final String parsed = this.parseHelp(to, shown);
            return parsed == null ? null : start + parsed + ", which gives a `Result`";
        }
        final String call = this.call(from, to, shown);
        return call == null ? null : start + "convert it with `" + call + "`";
    }

    /**
     * Writes the call that turns a value of the wrong type into one of the wanted type.
     *
     * @param from the type of the value
     * @param to the wanted type
     * @param shown the wanted type as the file writes it
     * @return the call from its dot on, or {@code null} when no conversion gives the wanted type itself
     */
    @Nullable
    String call(@NotNull final CheckType from, @NotNull final CheckType to, @NotNull final String shown) {
        if (to.equals(CheckType.STRING)) {
            return TypeRules.isDisplayable(from) ? ".to_string()" : null;
        }
        if (!this.accepts(SIGNATURES.member(from, "to", this.minor), from, to)) {
            return null;
        }
        final boolean rounded = TypeRules.isFloat(from) && TypeRules.isInteger(to);
        if (rounded && SIGNATURES.member(from, "round", this.minor) == null) {
            return null;
        }
        return (rounded ? ".round()" : "") + ".to<" + shown + ">()";
    }

    /**
     * Finds a way to write a conversion that does not exist.
     *
     * @param name the conversion method
     * @param from the type of the receiver
     * @param to the wanted type
     * @param shown the wanted type as the file writes it
     * @return the help, or {@code null} when nothing comes close
     */
    @Nullable
    String methodHelp(@NotNull final String name, @NotNull final CheckType from, @NotNull final CheckType to,
                      @NotNull final String shown) {
        if (to.equals(CheckType.STRING) && TypeRules.isDisplayable(from)) {
            return "write `.to_string()`";
        }
        final boolean number = BuiltinSignature.Bound.NUMERIC.accepts(to, this.types);
        if (number && from.equals(CheckType.DURATION)) {
            return "read the number with `.as_nanos()`, `.as_millis()` or `.as_seconds()`";
        }
        if (number && from.equals(CheckType.SIZE)) {
            return "read the number with `.as_bytes()`";
        }
        if (number && UnitOperators.baseUnit(from) != null) {
            return "read the count with `.count()`";
        }
        if (from.equals(CheckType.STRING)) {
            return this.parseHelp(to, shown);
        }
        if (from.equals(CheckType.CHAR)) {
            return number ? "a `char` converts to `u32` with `.to<u32>()`" : null;
        }
        if (!BuiltinSignature.Bound.NUMERIC.accepts(from, this.types)) {
            return null;
        }
        if (to.equals(CheckType.CHAR)) {
            return from.equals(CheckType.builtIn("u32")) ? "write `.to<char>()`"
                    : "write `.to<u32>().to<char>()`";
        }
        return switch (name) {
            case "wrapping_to" -> "`wrapping_to` converts an integer to another integer type";
            case "saturating_to" -> "`saturating_to` converts a number to an integer type";
            case "rounding_to" -> "`rounding_to` converts a number to `float` or `double`";
            default -> null;
        };
    }

    /**
     * Offers to read a value from a text.
     *
     * @param to the wanted type
     * @param shown the wanted type as the file writes it
     * @return the help, or {@code null} when no text is read as this type
     */
    @Nullable
    private String parseHelp(@NotNull final CheckType to, @NotNull final String shown) {
        return BuiltinSignature.Bound.PARSABLE.accepts(to, this.types)
                ? "read the text with `.parse<" + shown + ">()`" : null;
    }
}
