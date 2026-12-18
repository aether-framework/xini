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
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Makes the in-process executor of a load, the default of a loader without a factory of the host.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptExecutorFactory#inProcess()
 */
final class InProcessFactory implements ScriptExecutorFactory {

    /**
     * The shared instance; one instance keeps equal loader settings equal.
     */
    @NotNull
    static final InProcessFactory INSTANCE = new InProcessFactory();

    /**
     * Creates the shared instance.
     */
    private InProcessFactory() {
    }

    /**
     * Makes an executor that runs the program in this process with what the policy grants.
     *
     * @param setup program and policy of the load
     * @return a new in-process executor
     * @throws NullPointerException if {@code setup} is {@code null}
     * @throws IllegalArgumentException if the program has errors
     */
    @NotNull
    @Override
    public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
        Objects.requireNonNull(setup, "setup");
        return InProcessExecutor.create(setup.program(), setup.policy());
    }

    /**
     * Names the default.
     *
     * @return {@code in-process}
     */
    @NotNull
    @Override
    public String toString() {
        return "in-process";
    }
}
