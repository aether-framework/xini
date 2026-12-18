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

import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Describes the one load a {@link ScriptExecutorFactory} makes an executor for.
 *
 * <p>A setup holds the compiled scripts of the load and the policy the host granted it. The executor gives the
 * scripts exactly what the policy grants and nothing else. Further members may be added; a host reads a setup and
 * never implements the type.
 *
 * <p>The {@code toString} of a setup names the summary of the policy only, never the program.
 *
 * <h2>Thread safety</h2>
 * Setups are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptExecutorFactory
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface ExecutorSetup {

    /**
     * Creates the setup of one load.
     *
     * @param program compiled scripts of the load
     * @param policy policy the host granted the load
     * @return a new setup
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    static ExecutorSetup of(@NotNull final ScriptProgram program, @NotNull final ScriptPolicy policy) {
        return new Setup(program, policy);
    }

    /**
     * Returns the compiled scripts of the load.
     *
     * @return the program
     */
    @NotNull
    @Contract(pure = true)
    ScriptProgram program();

    /**
     * Returns the policy the host granted the load.
     *
     * @return the policy, whose ceiling the load has already applied
     */
    @NotNull
    @Contract(pure = true)
    ScriptPolicy policy();
}
