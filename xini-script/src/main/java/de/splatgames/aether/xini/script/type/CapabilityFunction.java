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
    CLOCK_NOW("clock", "now", List.of(), CheckType.of(XiniType.OFFSET_DATETIME), true),
    /**
     * Reads the milliseconds since the epoch.
     */
    CLOCK_UNIX_MILLIS("clock", "unix_millis", List.of(), CheckType.LONG, true),
    /**
     * Draws a {@code long} from its whole range.
     */
    RANDOM_NEXT_LONG("random", "next_long", List.of(), CheckType.LONG, true),
    /**
     * Draws an {@code int} below a bound.
     */
    RANDOM_NEXT_INT("random", "next_int", List.of(CheckType.INT), CheckType.INT, true),
    /**
     * Draws a {@code double} between zero and one.
     */
    RANDOM_NEXT_DOUBLE("random", "next_double", List.of(), CheckType.DOUBLE, true),
    /**
     * Reads one declared environment variable, which may be missing.
     */
    ENV_GET("env", "get", List.of(CheckType.STRING), CheckType.optionalOf(CheckType.STRING), false);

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
     * Stores one signature.
     *
     * @param module module name
     * @param functionName function name
     * @param parameterTypes immutable parameter types
     * @param result result type
     * @param volatileResult whether two calls may give different results
     */
    CapabilityFunction(@NotNull final String module, @NotNull final String functionName,
                       @NotNull final List<CheckType> parameterTypes, @NotNull final CheckType result,
                       final boolean volatileResult) {
        this.module = module;
        this.functionName = functionName;
        this.parameterTypes = parameterTypes;
        this.result = result;
        this.volatileResult = volatileResult;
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
}
