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
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the program and the policy of one load for a {@link ScriptExecutorFactory}.
 *
 * @param program compiled scripts of the load
 * @param policy policy the host granted the load
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Setup(@NotNull ScriptProgram program, @NotNull ScriptPolicy policy) implements ExecutorSetup {

    /**
     * Requires both components.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    Setup {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(policy, "policy");
    }

    /**
     * Names the summary of the policy, never the program.
     *
     * @return for example {@code ExecutorSetup[ScriptPolicy[ALLOW, 0 functions, 0 variables]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutorSetup[" + this.policy + "]";
    }
}
