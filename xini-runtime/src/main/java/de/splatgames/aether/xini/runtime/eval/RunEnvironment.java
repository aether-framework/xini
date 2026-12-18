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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Configuration view of one run that records the paths the run has read.
 *
 * <p>An instance serves one target of one request. The evaluating thread reads through it; the list of paths is asked
 * for only after the run has ended, and never after a run whose thread had to be given up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public interface RunEnvironment extends ScriptEnvironment {

    /**
     * Returns the paths the ended run has read while it was running.
     *
     * <p>A path may occur more than once. Repeats are dropped before the paths are counted, so only the number of
     * different paths is bounded, by {@link de.splatgames.aether.xini.runtime.ScriptOutcome#MAX_READS}.
     *
     * @return recorded paths in any order, none of them the root
     */
    @NotNull
    List<XiniPath> reads();

    /**
     * Reports whether the ended run read a secret entry or a secret value, so that its outcome is secret as a whole.
     *
     * <p>The executor asks after the run has ended and masks the outcome when either the target itself or this
     * environment says so.
     *
     * @return {@code true} if the run read a secret; {@code false} by default
     */
    default boolean isSecret() {
        return false;
    }

    /**
     * Reports whether the ended run read a value that is evaluated again on every read.
     *
     * <p>The executor asks after the run has ended, on the calling thread, and marks the outcome volatile when either
     * the target itself or this environment says so. A volatile outcome is never kept.
     *
     * @return {@code true} if the run read a volatile value; {@code false} by default
     */
    default boolean isVolatile() {
        return false;
    }

    /**
     * Returns the keys the ended run wrote, in the order of their first write and with the last value of each.
     *
     * <p>The executor asks only after a completed call whose outcome is a value or nothing, on the calling thread, and
     * never after a run whose thread had to be given up: that thread may still write into its environment.
     *
     * @return an immutable list, empty by default
     */
    @NotNull
    @Unmodifiable
    default List<KeyWrite> writes() {
        return List.of();
    }

    /**
     * Commits what the ended run learned about other values, such as the results of nested reads of computed keys.
     *
     * <p>The executor calls this once, on the calling thread, after a run that completed, was aborted by a limit, a
     * deadline or a cancellation, or failed. It never calls it after a run whose thread had to be given up, nor for a
     * target that never began, so a thread that is still running can never have its results committed. The default
     * does nothing.
     */
    default void settle() {
    }
}
