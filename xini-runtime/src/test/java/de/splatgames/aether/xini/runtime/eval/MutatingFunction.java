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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-written {@code mut fn} whose body is a lambda that sees the context and the environment of its run.
 *
 * @param signature its signature
 * @param body its body
 * @author Erik Pförtner
 * @since 0.1.0
 */
record MutatingFunction(@NotNull FunctionSignature signature, @NotNull Body body) implements CompiledFunction {

    /**
     * Body of a hand-written function that sees the run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Body {

        /**
         * Runs the body.
         *
         * @param context context of the run
         * @param environment environment of the run
         * @param arguments arguments
         * @return the outcome
         */
        @NotNull
        CallOutcome run(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                        @NotNull final List<XiniValue> arguments);
    }

    /**
     * Creates a {@code mut fn m} with one {@code int} parameter per argument and an {@code int} result.
     *
     * @param arity number of parameters
     * @param mutating whether the signature is that of a {@code mut fn}
     * @param body its body
     * @return the function
     */
    @NotNull
    static MutatingFunction of(final int arity, final boolean mutating, @NotNull final Body body) {
        final List<FunctionSignature.Parameter> parameters = new ArrayList<>();
        for (int index = 0; index < arity; index++) {
            parameters.add(new FunctionSignature.Parameter("p" + index, CheckType.INT));
        }
        return new MutatingFunction(FunctionSignature.of("m", parameters, CheckType.INT).withMutating(mutating), body);
    }

    /**
     * Runs the body.
     *
     * @param context context
     * @param environment environment
     * @param arguments arguments
     * @return the outcome of the body
     */
    @NotNull
    @Override
    public CallOutcome call(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                            @NotNull final List<XiniValue> arguments) {
        return this.body.run(context, environment, arguments);
    }
}
