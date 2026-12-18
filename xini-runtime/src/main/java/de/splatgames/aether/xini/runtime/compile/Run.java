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
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds what all frames of one evaluation share.
 *
 * <p>Compiled code receives only a frame and the execution context, so every frame keeps its run in the object slot
 * {@link Slots#RUN_SLOT}. A run belongs to one body or one call from the host, and to one thread. Its levels are
 * counted on the counter of the environment, which every body evaluated for a read of the same top-level evaluation
 * shares: their Java frames lie on one stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Run {

    /**
     * Operations the host offers to this evaluation.
     */
    @NotNull
    private final ScriptEnvironment environment;

    /**
     * Sum of the heights of all units that are active in the top-level evaluation.
     */
    @NotNull
    private final ActiveLevels levels;

    /**
     * Creates the state of one body or one call from the host.
     *
     * @param environment operations the host offers
     */
    Run(@NotNull final ScriptEnvironment environment) {
        this.environment = environment;
        this.levels = Objects.requireNonNull(environment.levels(), "levels");
    }

    /**
     * Returns the run a frame belongs to.
     *
     * @param frame frame opened by {@link Unit#open(Run)}
     * @return its run
     */
    @NotNull
    static Run of(@NotNull final Frame frame) {
        return (Run) Objects.requireNonNull(frame.get(Slots.RUN_SLOT), "run");
    }

    /**
     * Returns the operations the host offers.
     *
     * @return the environment of this evaluation
     */
    @NotNull
    ScriptEnvironment environment() {
        return this.environment;
    }

    /**
     * Counts the levels of a unit that is about to run.
     *
     * @param height height of the unit
     * @param context active execution context
     * @throws NestingLimitExceeded if more than {@link ClosureBackend#MAX_ACTIVE_LEVELS} levels would be active;
     *         nothing is counted then
     */
    void enter(final int height, @NotNull final ExecutionContext context) {
        if (!this.levels.enter(height, ClosureBackend.MAX_ACTIVE_LEVELS)) {
            throw new NestingLimitExceeded(ClosureBackend.MAX_ACTIVE_LEVELS, context.captureStackTrace());
        }
    }

    /**
     * Takes back the levels of a unit that has ended.
     *
     * @param height height given to {@link #enter}
     */
    void leave(final int height) {
        this.levels.leave(height);
    }
}
