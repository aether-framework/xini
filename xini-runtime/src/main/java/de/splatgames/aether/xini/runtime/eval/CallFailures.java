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
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;

/**
 * Builds the failures of a call that could not take the lock of its configuration.
 *
 * <p>A call that writes keys waits for the lock under which a configuration changes before it runs. When that wait
 * uses up the deadline of the call, the call fails with {@code XINI3015}, or with {@code XINI3027} under an executor
 * whose requests have a bound of their own; when the call is cancelled or its thread is
 * interrupted while it waits, it fails with {@code XINI3016}. The failures name the function and no value, and they
 * are the failures an evaluation that waits for the evaluation lock reports, so a caller sees one shape for all
 * waits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class CallFailures {

    /**
     * No instances.
     */
    private CallFailures() {
    }

    /**
     * Describes a call whose deadline passed while another change of the configuration held the lock.
     *
     * @param function path of the called function
     * @param deadline the deadline of the call
     * @return a failure with {@code XINI3015} and kind {@link ScriptFailure.Kind#DEADLINE}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptFailure lockBusy(@NotNull final XiniPath function, @NotNull final Duration deadline) {
        return Failures.lockWait(Objects.requireNonNull(function, "function"),
                Objects.requireNonNull(deadline, "deadline"));
    }

    /**
     * Describes a call that did not run, because another change of the configuration held the lock for longer than a
     * request of the executor may take.
     *
     * @param function path of the called function
     * @param waited how long the call waited
     * @return a failure with {@code XINI3027} and kind {@link ScriptFailure.Kind#EXECUTOR}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptFailure heldUp(@NotNull final XiniPath function, @NotNull final Duration waited) {
        return Failures.heldUp(Objects.requireNonNull(function, "function"),
                Objects.requireNonNull(waited, "waited"));
    }

    /**
     * Describes a call that was cancelled or interrupted while it waited for the lock of the configuration.
     *
     * @param function path of the called function
     * @return a failure with {@code XINI3016} and kind {@link ScriptFailure.Kind#CANCELLED}
     * @throws NullPointerException if {@code function} is {@code null}
     */
    @NotNull
    public static ScriptFailure lockCancelled(@NotNull final XiniPath function) {
        return Failures.cancelled(Objects.requireNonNull(function, "function"));
    }
}
