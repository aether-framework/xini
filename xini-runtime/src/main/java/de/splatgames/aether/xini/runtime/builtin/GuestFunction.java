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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * A function value of a script, ready to be called by a built-in function such as {@code map} or {@code fold}.
 *
 * <p>Each call is a call of the script: it enters one more level of the call depth, charges its own step and runs its
 * body, which charges what it does. A trap of the body leaves the call with the code, the message, the location and
 * the guest frame of the body, whose name is {@code <closure>}. A {@code return} or {@code ?} in the body ends the
 * call, not the built-in function.
 *
 * <p>Arguments and the result are boxed as a list holds them: integers of every kind, characters, durations, sizes and
 * quantities as {@link Long}, floating-point numbers as {@link Double}, truth values as {@link Boolean}, everything
 * else as the object the run time uses.
 *
 * <p>An instance belongs to one evaluation of the call of a built-in function and must not be kept beyond it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FunctionCode
 */
@ApiStatus.Experimental
@FunctionalInterface
public interface GuestFunction {

    /**
     * Calls the function once.
     *
     * @param context active execution context
     * @param arguments one boxed value per parameter of the function
     * @return the boxed result
     * @throws IllegalArgumentException if the number of arguments differs from the number of parameters
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the body fails, with the location of the failure
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    @NotNull
    Object call(@NotNull final ExecutionContext context, @NotNull final Object... arguments);
}
