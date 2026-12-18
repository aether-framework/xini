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

package de.splatgames.aether.xini.runtime.backend;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Executes one checked function body through the runtime call boundary.
 *
 * <p>Arguments are already converted to the declared parameter types and contain revealed values in parameter order.
 * Their count is exactly {@code signature().parameters().size()}; an implementation rejects a different count with
 * {@link IllegalArgumentException}. Return values follow {@link CallOutcome}: an ordinary value, successful absence, or
 * the error branch of a declared result.
 *
 * <p>Value traps propagate as {@link de.splatgames.aether.xini.runtime.diagnostic.XiniTrap}; framework evaluation
 * aborts propagate unchanged and are never caught here. Implementations are immutable and may be called concurrently by
 * independent top-level runs. One instance does not retain a run environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface CompiledFunction {

    /**
     * Runs the checked function body once in an active evaluation.
     *
     * @param context active framework execution context
     * @param environment authority-scoped configuration environment
     * @param arguments converted revealed values in parameter order, {@code null} for the absent value of an optional
     *        parameter
     * @return the function's value, absence or declared error branch
     * @throws NullPointerException if an argument or the list is {@code null}, or an element for a parameter that is
     *         not optional
     * @throws IllegalArgumentException if the argument count differs from the signature
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if guest evaluation raises a value trap
     */
    @NotNull
    CallOutcome call(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                     @NotNull final List<XiniValue> arguments);

    /**
     * Checks that arguments fit the declared parameters, without running the function.
     *
     * <p>The default accepts every list. An implementation that knows the layouts of the declared structs and enums
     * refuses an argument whose variant, field count or field types differ from its parameter, so that a call which
     * cannot run fails on the calling thread before anything has run.
     *
     * @param arguments revealed values in parameter order, {@code null} for the absent value of an optional parameter
     * @throws NullPointerException if the list is {@code null}, or an element for a parameter that is not optional
     * @throws IllegalArgumentException if the argument count differs from the signature or an argument does not fit
     *         its parameter; the message names types only, never a value
     */
    default void check(@NotNull final List<XiniValue> arguments) {
        Objects.requireNonNull(arguments, "arguments");
    }

    /**
     * Returns the checked function signature used for call conversion and arity.
     *
     * @return the immutable declared signature
     */
    @NotNull
    FunctionSignature signature();
}
