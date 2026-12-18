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

import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Makes the executor that runs the scripts of one load.
 *
 * <p>A host hands a factory to the loader when its scripts are to run somewhere else than in the process, or on an
 * evaluator of its own. The loader calls {@link #create(ExecutorSetup)} once for every load and every reload that has
 * scripts to run, never for a read, and keeps the executor for every state that continues the load: saves, writes and
 * live edits use it as well. An executor is bound to the program of the one load it was made for.
 *
 * <p>The loader never closes an executor a factory made; the owner of the factory does, after the last configuration
 * of those loads is no longer read. An exception the factory throws fails the load as an internal failure, and its
 * message is never shown, because it may name what the scripts of the file hold.
 *
 * <p>Without a factory of the host the loader uses {@link #inProcess()}.
 *
 * <h2>Thread safety</h2>
 * Loads on several threads may call one factory at the same time, so an implementation is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutorSetup
 * @see InProcessExecutor
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ScriptExecutorFactory {

    /**
     * Returns the factory that runs scripts in the calling process with what the policy grants.
     *
     * <p>Its executors are those of {@link InProcessExecutor#create(ScriptProgram, ScriptPolicy)} for the program and
     * the policy of the setup.
     *
     * @return the shared default factory
     */
    @NotNull
    @Contract(pure = true)
    static ScriptExecutorFactory inProcess() {
        return InProcessFactory.INSTANCE;
    }

    /**
     * Makes the executor of one load.
     *
     * @param setup program and policy of the load
     * @return a new executor, owned by the owner of this factory
     * @throws NullPointerException if {@code setup} is {@code null}
     * @throws IllegalArgumentException if the program has errors and the executor refuses it
     */
    @NotNull
    ScriptExecutor create(@NotNull final ExecutorSetup setup);

    /**
     * Returns the policy the executors of this factory run with, when the factory decides it.
     *
     * <p>A factory whose scripts run somewhere else, under a policy fixed there, names it here. The loader then adopts
     * it: its grants and signatures, and its ceiling, become those of every load, so the host states its policy once.
     * A loader given a policy of its own as well refuses to build unless both grant the same.
     *
     * @return the policy of this factory, or {@code null} if the loader's policy applies; the default
     */
    @Nullable
    @Contract(pure = true)
    default ScriptPolicy policy() {
        return null;
    }
}
