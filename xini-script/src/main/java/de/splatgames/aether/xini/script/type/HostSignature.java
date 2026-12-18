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
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Declares the name and boundary types of one host function.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hostSignatureBasics :
 * final HostSignature jitter = HostSignature.of("jitter_ms",
 *         FunctionResultType.of(XiniType.LONG), XiniType.LONG);
 * final HostSignature log = HostSignature.of("log_line", FunctionResultType.unit(), XiniType.STRING);
 * final HostSignatures all = HostSignatures.of(List.of(jitter, log));
 * return List.of(jitter.toString(), log.toString(), all.find("jitter_ms").name());
 * }
 * <!-- @formatter:on -->
 *
 * <p>The name is normalized to NFC and every parameter must be key-storable when declaration details are treated as
 * opaque. The signature grants no capability and contains no implementation handle. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostSignatures
 */
public final class HostSignature {

    /**
     * Canonical NFC function name.
     */
    @NotNull private final String name;
    /**
     * Boundary result type.
     */
    @NotNull private final FunctionResultType result;
    /**
     * Immutable parameter types.
     */
    @NotNull private final @Unmodifiable List<XiniType> parameters;

    /**
     * Stores validated immutable state.
     * @param name canonical name
     * @param result result type
     * @param parameters parameter types
     */
    private HostSignature(@NotNull final String name, @NotNull final FunctionResultType result,
                          @NotNull final List<XiniType> parameters) {
        this.name = name;
        this.result = result;
        this.parameters = parameters;
    }

    /**
     * Creates a host signature and defensively copies its parameters.
     *
     * @param name script function name, normalized to NFC
     * @param result boundary result
     * @param parameters ordered key-storable parameter types
     * @return validated signature
     * @throws NullPointerException if an argument or parameter is {@code null}
     * @throws IllegalArgumentException if the name is not an identifier or a parameter cannot cross the boundary
     */
    @NotNull
    public static HostSignature of(@NotNull final String name, @NotNull final FunctionResultType result,
                                   @NotNull final XiniType... parameters) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(parameters, "parameters");
        final String normalized = ScriptIdentifiers.normalize(name);
        if (!ScriptIdentifiers.isIdentifier(normalized)) {
            throw new IllegalArgumentException("\"" + name + "\" is not a function name");
        }
        final List<XiniType> copied = new ArrayList<>(parameters.length);
        for (int index = 0; index < parameters.length; index++) {
            final XiniType parameter = Objects.requireNonNull(parameters[index], "parameters[" + index + "]");
            final TypeVerdict verdict = TypeRules.hostParameter(CheckType.of(parameter), TypeMembers.OPAQUE);
            if (!verdict.isAccepted()) {
                throw new IllegalArgumentException("parameter " + index + " of type " + parameter.name()
                        + " cannot cross the host boundary: " + verdict.phrase());
            }
            copied.add(parameter);
        }
        return new HostSignature(normalized, result, List.copyOf(copied));
    }

    /**
     * Returns the canonical NFC function name.
     *
     * @return name
     */
    @NotNull
    public String name() {
        return this.name;
    }
    /**
     * Returns the boundary result.
     * @return result type
     */
    @NotNull
    public FunctionResultType result() {
        return this.result;
    }
    /**
     * Returns ordered immutable parameter types.
     * @return parameters
     */
    @NotNull
    public @Unmodifiable List<XiniType> parameters() {
        return this.parameters;
    }

    /**
     * Compares the name, result and ordered parameters.
     * @param other value to compare
     * @return whether both signatures are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof HostSignature that && this.name.equals(that.name)
                && this.result.equals(that.result) && this.parameters.equals(that.parameters));
    }

    /**
     * Returns the structural hash.
     *
     * @return hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.result, this.parameters);
    }

    /**
     * Returns script declaration-like text without parameter names.
     * @return bounded signature text
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder(this.name).append('(');
        for (int index = 0; index < this.parameters.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(this.parameters.get(index).name());
        }
        text.append(')');
        if (this.result.kind() != FunctionResultType.Kind.UNIT) {
            text.append(" -> ").append(this.result.name());
        }
        return text.toString();
    }
}
