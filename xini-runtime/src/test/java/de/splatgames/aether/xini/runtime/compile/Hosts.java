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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Runs compiled bodies that call host functions.
 *
 * <p>A registration has to equal the signature the file declares, so the helpers register what the program declares.
 * The helpers that take an arity build a signature of {@code int} parameters and no result, which only tests of a
 * registration that does not fit use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Hosts {

    /**
     * Prevents construction of the helper.
     *
     * @throws AssertionError always
     */
    private Hosts() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a policy that registers one function.
     *
     * @param name declared name of the function
     * @param arity number of its parameters
     * @param function implementation
     * @return the policy
     */
    @NotNull
    static ScriptPolicy policy(@NotNull final String name, final int arity, @NotNull final HostFunction function) {
        return ScriptPolicy.allow().function(signature(name, arity), function).build();
    }

    /**
     * Creates a policy that registers one function as the program declares it.
     *
     * @param program program with the {@code extern fn}
     * @param name declared name of the function
     * @param function implementation
     * @return the policy
     */
    @NotNull
    static ScriptPolicy policy(@NotNull final Program program, @NotNull final String name,
                               @NotNull final HostFunction function) {
        return ScriptPolicy.allow().function(signature(program, name), function).build();
    }

    /**
     * Returns the signature a program declares for a host function.
     *
     * @param program program with the {@code extern fn}
     * @param name declared name of the function
     * @return the signature
     */
    @NotNull
    static HostSignature signature(@NotNull final Program program, @NotNull final String name) {
        return program.hostSignature(name);
    }

    /**
     * Creates a signature with {@code int} parameters and no result.
     *
     * @param name declared name of the function
     * @param arity number of its parameters
     * @return the signature
     */
    @NotNull
    static HostSignature signature(@NotNull final String name, final int arity) {
        return HostSignature.of(name, FunctionResultType.unit(),
                Collections.nCopies(arity, XiniType.INT).toArray(XiniType[]::new));
    }

    /**
     * Creates a context that holds the grants of a policy.
     *
     * @param policy policy
     * @param limits limits of the run
     * @return the context
     */
    @NotNull
    static ExecutionContext context(@NotNull final ScriptPolicy policy, @NotNull final ExecutionLimits limits) {
        return ExecutionContext.builder().capabilities(XiniCapabilities.forLoad(policy)).limits(limits).build();
    }

    /**
     * Runs the function {@code t} of a program with one registered function and default limits.
     *
     * @param program program whose sources answer host signatures
     * @param name declared name of the function
     * @param function implementation
     * @return the result of {@code t}
     */
    @Nullable
    static XiniValue run(@NotNull final Program program, @NotNull final String name,
                         @NotNull final HostFunction function) {
        return program.compile().evaluate(context(policy(program, name, function), ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT);
    }

    /**
     * Runs the function {@code t} of a program that ends with a trap.
     *
     * @param program program whose sources answer host signatures
     * @param name declared name of the function
     * @param function implementation
     * @return the trap
     */
    @NotNull
    static XiniTrap trap(@NotNull final Program program, @NotNull final String name,
                         @NotNull final HostFunction function) {
        return assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> run(program, name, function))
                .actual();
    }
}
