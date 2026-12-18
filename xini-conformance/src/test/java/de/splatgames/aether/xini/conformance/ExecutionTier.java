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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * One way of running the scripts of a load, under which every execution snapshot is computed.
 *
 * <p>An execution case states one expectation; the harness computes it once per registered tier and requires equal
 * texts. The executor function receives the program of the state, the policy of the case host, which is
 * {@code null} when the case grants nothing, and the files, root, profile and host the state was loaded from.
 *
 * <p>A tier whose scripts run on the cells of the harness lets the {@code memo} snapshot count every evaluation and
 * every memo hit. A tier whose scripts run elsewhere, as in a worker process, evaluates the nested reads of a key
 * where it runs, so the cells of the harness see neither; for such a tier the {@code memo} snapshot is compared
 * without its counter lines, and the outcome of every step still has to agree.
 *
 * @param name lower-case name of the tier, used in failure messages
 * @param hostCells whether the scripts run on the cells of the harness, so the memo counters observe them
 * @param executor creates the executor of one state
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ExecutionTier(@NotNull String name,
                     boolean hostCells,
                     @NotNull Function<TierInput, ScriptExecutor> executor) {

    /**
     * Form of a tier name: a lower-case letter, then lower-case letters, digits and hyphens.
     */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]*");

    /**
     * Tier that runs the closure backend in the process.
     */
    static final ExecutionTier CLOSURE = new ExecutionTier("closure", true, ExecutionTier::inProcess);

    /**
     * Tier that loads the case through the facade and runs its scripts in a worker process of
     * {@code xini-isolation}.
     */
    static final ExecutionTier ISOLATED = new ExecutionTier("isolated", false, IsolatedTiers::executor);

    /**
     * Validates the components.
     *
     * @param name lower-case name of the tier, used in failure messages
     * @param hostCells whether the scripts run on the cells of the harness, so the memo counters observe them
     * @param executor creates the executor of one state
     * @throws IllegalArgumentException if the name is not lower-case
     */
    @SuppressWarnings("RequireJavadocComplete")
    ExecutionTier {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(executor, "executor");
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("tier name '" + name + "' is not lower-case");
        }
    }

    /**
     * Returns the tiers every execution case runs under, the first one being the one compared with the file.
     *
     * @return the registered tiers in order
     */
    @NotNull
    @Unmodifiable
    static List<ExecutionTier> registered() {
        return List.of(CLOSURE, ISOLATED);
    }

    /**
     * Creates the executor of one state.
     *
     * @param input program, policy and case of the state
     * @return a new executor
     */
    @NotNull
    ScriptExecutor create(@NotNull final TierInput input) {
        return Objects.requireNonNull(this.executor.apply(input), "executor of tier " + this.name);
    }

    /**
     * Creates an in-process executor: on the calling thread without grants, on an evaluator with them.
     *
     * @param input program and policy of the state
     * @return a new executor
     */
    @NotNull
    private static ScriptExecutor inProcess(@NotNull final TierInput input) {
        return input.policy() == null ? InProcessExecutor.callerThread(input.program())
                : InProcessExecutor.create(input.program(), input.policy());
    }
}
