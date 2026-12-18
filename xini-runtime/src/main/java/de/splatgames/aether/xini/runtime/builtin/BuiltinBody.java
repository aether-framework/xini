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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Compiles the calls of one built-in function.
 *
 * <p>A body does not receive values. It receives the compiled arguments of one call site and returns the compiled
 * code of the call, so a function over primitives is primitive code around primitive code and nothing is boxed. It is
 * run once per call site while a script is compiled. Everything that depends on types is decided there; the returned
 * code only computes.
 *
 * <p>The returned code does its work in a fixed order: it runs the arguments from left to right, charges the steps,
 * checks the arguments, charges the allocation and then builds the result. A trap of the function itself gets the
 * location of the call with {@link de.splatgames.aether.xini.runtime.diagnostic.XiniTrap#at}; a trap of an argument
 * keeps its own. The code may be run by several evaluations at the same time and keeps no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinFunction
 */
@FunctionalInterface
@ApiStatus.Experimental
public interface BuiltinBody {

    /**
     * Compiles one call.
     *
     * @param call call site with the compiled arguments
     * @param cost reviewed cost of the function, which the returned code charges
     * @return code of the call, in the form of its result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the arguments do not fit the function, which the type checker rules out
     */
    @NotNull
    BuiltinCode link(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost);
}
