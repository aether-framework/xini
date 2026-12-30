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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Lists the functions that a granted capability offers to a script.
 *
 * <p>A script calls them through a module name, as in {@code clock::now()}. The file declares the capability with an
 * {@code extern} item and the host grants it; without both no function of the capability can run.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostGrants
 */
@ApiStatus.Experimental
public enum CapabilityFunction {

    /**
     * Reads the present date and time with its offset.
     */
    CLOCK_NOW("clock", "now", true),
    /**
     * Reads the milliseconds since the epoch.
     */
    CLOCK_UNIX_MILLIS("clock", "unix_millis", true),
    /**
     * Draws a {@code long} from its whole range.
     */
    RANDOM_NEXT_LONG("random", "next_long", true),
    /**
     * Draws an {@code int} below a bound.
     */
    RANDOM_NEXT_INT("random", "next_int", true),
    /**
     * Draws a {@code double} between zero and one.
     */
    RANDOM_NEXT_DOUBLE("random", "next_double", true),
    /**
     * Reads one declared environment variable, which may be missing.
     */
    ENV_GET("env", "get", false);

    /**
     * Module name in front of {@code ::}.
     */
    @NotNull
    private final String module;
    /**
     * Function name after {@code ::}.
     */
    @NotNull
    private final String functionName;
    /**
     * Parameter types in order.
     */
    @NotNull
    private final @Unmodifiable List<CheckType> parameterTypes;
    /**
     * Result type.
     */
    @NotNull
    private final CheckType result;
    /**
     * Whether two calls may give different results.
     */
    private final boolean volatileResult;
    /**
     * Place of the declaration.
     *
     * @since 0.2.0
     */
    @NotNull
    private final BuiltinDeclaration declaration;

    /**
     * Takes the types from the declaration in the standard library.
     *
     * <p>No declaration tells whether a result is volatile, so each constant says it.
     *
     * @param module module name
     * @param functionName function name
     * @param volatileResult whether two calls may give different results
     * @throws IllegalStateException if the library does not declare the function
     */
    CapabilityFunction(@NotNull final String module, @NotNull final String functionName,
                       final boolean volatileResult) {
        final String start = module + "::" + functionName + '(';
        final BuiltinRow row = BuiltinRows.of(BuiltinRow.Kind.CAPABILITY).stream()
                .filter(candidate -> candidate.text().startsWith(start)).findFirst()
                .orElseThrow(() -> new IllegalStateException("no declaration of " + module + "::" + functionName));
        final List<CheckType> types = SignatureParser.parseCapability(row).arguments();
        this.module = module;
        this.functionName = functionName;
        this.parameterTypes = types.subList(0, types.size() - 1);
        this.result = types.getLast();
        this.volatileResult = volatileResult;
        this.declaration = row.declaration();
    }

    /**
     * Finds a function by its written path.
     *
     * @param module exact module name
     * @param name exact function name
     * @return function, or {@code null} when the module offers none of that name
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static CapabilityFunction find(@NotNull final String module, @NotNull final String name) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        for (final CapabilityFunction function : values()) {
            if (function.module.equals(module) && function.functionName.equals(name)) {
                return function;
            }
        }
        return null;
    }

    /**
     * Returns the module name.
     *
     * @return name in front of {@code ::}, which is also the name of the capability
     */
    @NotNull
    public String module() {
        return this.module;
    }

    /**
     * Returns the function name.
     *
     * @return name after {@code ::}
     */
    @NotNull
    public String functionName() {
        return this.functionName;
    }

    /**
     * Returns the parameter types.
     *
     * @return immutable types in order
     */
    @NotNull
    public @Unmodifiable List<CheckType> parameterTypes() {
        return this.parameterTypes;
    }

    /**
     * Returns the result type.
     *
     * @return result type
     */
    @NotNull
    public CheckType result() {
        return this.result;
    }

    /**
     * Reports whether two calls with equal arguments may give different results in one load.
     *
     * @return {@code false} only for {@link #ENV_GET}
     */
    public boolean isVolatile() {
        return this.volatileResult;
    }

    /**
     * Returns where the standard library declares the function.
     *
     * @return the library file and the ranges in it
     * @since 0.2.0
     */
    @NotNull
    public BuiltinDeclaration declaration() {
        return this.declaration;
    }
}
