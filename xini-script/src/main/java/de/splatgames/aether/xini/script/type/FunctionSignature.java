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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes a script function as seen by name resolution and type checking.
 *
 * <p>The signature is intentionally constructible for invalid script programs: duplicate names and boundary-ineligible
 * types remain available to later checks. Only empty names and null references are Java API misuse. Copies produced by
 * flag methods retain all structural type instances.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FunctionSignature {

    /**
     * Associates a source parameter name with its checker type.
     *
     * @param name parameter name as supplied by name resolution
     * @param type checker type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Parameter(@NotNull String name, @NotNull CheckType type) {
        /**
         * Rejects null record components while retaining empty names for the signature factory to diagnose.
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Function name.
     */
    @NotNull private final String name;
    /**
     * Ordered named parameters.
     */
    @NotNull private final @Unmodifiable List<Parameter> parameters;
    /**
     * Ordered parameter types.
     */
    @NotNull private final @Unmodifiable List<CheckType> parameterTypes;
    /**
     * Result checker type.
     */
    @NotNull private final CheckType result;
    /**
     * Whether invocation may write keys.
     */
    private final boolean mutating;
    /**
     * Whether the function reads or returns secret data.
     */
    private final boolean secret;

    /**
     * Stores immutable signature state.
     * @param name function name
     * @param parameters named parameters
     * @param parameterTypes parameter types
     * @param result result type
     * @param mutating mutating flag
     * @param secret secret flag
     */
    private FunctionSignature(@NotNull final String name, @NotNull final List<Parameter> parameters,
                              @NotNull final List<CheckType> parameterTypes, @NotNull final CheckType result,
                              final boolean mutating, final boolean secret) {
        this.name = name;
        this.parameters = parameters;
        this.parameterTypes = parameterTypes;
        this.result = result;
        this.mutating = mutating;
        this.secret = secret;
    }

    /**
     * Creates a pure, non-secret signature.
     * @param name non-empty name, taken as supplied
     * @param parameters ordered named parameters
     * @param result result type
     * @return immutable signature
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the function or a parameter name is empty
     */
    @NotNull
    public static FunctionSignature of(@NotNull final String name, @NotNull final List<Parameter> parameters,
                                       @NotNull final CheckType result) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(result, "result");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a function name must not be empty");
        }
        final List<Parameter> copied = new ArrayList<>(parameters.size());
        final List<CheckType> types = new ArrayList<>(parameters.size());
        for (int index = 0; index < parameters.size(); index++) {
            final Parameter parameter = Objects.requireNonNull(parameters.get(index), "parameters[" + index + "]");
            if (parameter.name().isEmpty()) {
                throw new IllegalArgumentException("parameter " + index + " has an empty name");
            }
            copied.add(parameter);
            types.add(parameter.type());
        }
        return new FunctionSignature(name, List.copyOf(copied), List.copyOf(types), result, false, false);
    }

    /**
     * Returns a copy with the requested mutation flag.
     * @param mutating whether invocation may write keys
     * @return this instance when unchanged, otherwise a new signature
     */
    @NotNull
    public FunctionSignature withMutating(final boolean mutating) {
        return this.mutating == mutating ? this : new FunctionSignature(this.name, this.parameters,
                this.parameterTypes, this.result, mutating, this.secret);
    }

    /**
     * Returns a copy with the requested secret flag.
     * @param secret whether the function handles secret data
     * @return this instance when unchanged, otherwise a new signature
     */
    @NotNull
    public FunctionSignature withSecret(final boolean secret) {
        return this.secret == secret ? this : new FunctionSignature(this.name, this.parameters,
                this.parameterTypes, this.result, this.mutating, secret);
    }

    /**
     * Returns the name as supplied.
     *
     * @return function name
     */
    @NotNull
    public String name() {
        return this.name;
    }
    /**
     * Returns ordered named parameters.
     * @return immutable parameter list
     */
    @NotNull
    public @Unmodifiable List<Parameter> parameters() {
        return this.parameters;
    }
    /**
     * Returns ordered parameter types.
     * @return immutable type list
     */
    @NotNull
    public @Unmodifiable List<CheckType> parameterTypes() {
        return this.parameterTypes;
    }
    /**
     * Returns the checker result type.
     * @return result type
     */
    @NotNull
    public CheckType result() {
        return this.result;
    }
    /**
     * Reports whether invocation may write keys.
     * @return mutating flag
     */
    public boolean isMutating() {
        return this.mutating;
    }
    /**
     * Reports whether the function handles secrets.
     * @return secret flag
     */
    public boolean isSecret() {
        return this.secret;
    }

    /**
     * Returns the structural function type, independent of mutation and secrecy flags.
     * @return function checker type
     */
    @NotNull
    public CheckType functionType() {
        return CheckType.functionOf(this.parameterTypes, this.result);
    }

    /**
     * Converts to a boundary signature when every shape is representable and passable.
     * @return host signature, or {@code null} when any requirement fails
     */
    @Nullable
    public HostSignature toHostSignature() {
        final XiniType[] boundaryParameters = new XiniType[this.parameterTypes.size()];
        for (int index = 0; index < this.parameterTypes.size(); index++) {
            boundaryParameters[index] = this.parameterTypes.get(index).toKeyType();
            if (boundaryParameters[index] == null) {
                return null;
            }
        }
        final FunctionResultType boundaryResult = FunctionResultType.from(this.result);
        if (boundaryResult == null) {
            return null;
        }
        try {
            return HostSignature.of(this.name, boundaryResult, boundaryParameters);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Compares every structural and semantic property.
     * @param other value to compare
     * @return whether both signatures are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof FunctionSignature that && this.mutating == that.mutating
                && this.secret == that.secret && this.name.equals(that.name)
                && this.parameters.equals(that.parameters) && this.result.equals(that.result));
    }

    /**
     * Returns the complete structural hash.
     *
     * @return hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.parameters, this.result, this.mutating, this.secret);
    }

    /**
     * Returns declaration-like script text.
     * @return bounded signature text
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder();
        if (this.secret) {
            text.append("secret ");
        }
        if (this.mutating) {
            text.append("mut ");
        }
        text.append("fn ").append(this.name).append('(');
        for (int index = 0; index < this.parameters.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            final Parameter parameter = this.parameters.get(index);
            text.append(parameter.name()).append(": ").append(parameter.type().name());
        }
        text.append(')');
        if (this.result.form() != CheckType.Form.UNIT) {
            text.append(" -> ").append(this.result.name());
        }
        return text.toString();
    }
}
