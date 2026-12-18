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

package de.splatgames.aether.xini.runtime.diagnostic;

import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Ends an evaluation whose active calls together nest deeper than the native stack is sized for.
 *
 * <p>The call depth limit counts calls, whatever their size. A host that raises it can let calls of large bodies use
 * more native stack than the evaluation thread has. Compiled code therefore also counts the levels of the bodies that
 * are active at once and throws this exception before it enters a call that would cross the bound.
 *
 * <p>The exception is no language trap: a script has no code for it and cannot catch it, and it is no
 * {@link XiniTrap}. Like a trap it must be caught inside the top-level evaluation, because an exception that leaves an
 * evaluation is reported as a failure of the host.
 *
 * <p>The Java exception is stackless and suppression is disabled. Its message holds the limit only and names nothing of
 * the script.
 *
 * <h2>Serialization</h2>
 * The guest stack is transient. A deserialized exception keeps its limit and message and reports an empty guest stack.
 *
 * <h2>Thread safety</h2>
 * The exception is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniTrap
 */
@ApiStatus.Experimental
public final class NestingLimitExceeded extends RuntimeException {

    /**
     * Serialization version of the stable throwable representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Largest accepted number of active levels.
     */
    private final long limit;

    /**
     * Guest frames active when the call was refused, omitted from serialization.
     */
    @Nullable
    private final transient GuestStackTrace guestStack;

    /**
     * Creates the report of one refused call.
     *
     * @param limit largest accepted number of active levels
     * @param stack guest stack of the caller, without the refused call
     * @throws NullPointerException if {@code stack} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public NestingLimitExceeded(final long limit, @NotNull final GuestStackTrace stack) {
        super("the active calls of a script nest deeper than " + limit + " levels", null, false, false);
        this.guestStack = Objects.requireNonNull(stack, "stack");
        if (limit < 0L) {
            throw new IllegalArgumentException("limit must not be negative: " + limit);
        }
        this.limit = limit;
    }

    /**
     * Returns the crossed bound.
     *
     * @return largest accepted number of active levels
     */
    public long limit() {
        return this.limit;
    }

    /**
     * Returns the guest frames that were active when the call was refused.
     *
     * @return the original bounded guest stack, or an empty stack after serialization
     */
    @NotNull
    public GuestStackTrace guestStack() {
        return this.guestStack == null ? GuestStackTrace.empty() : this.guestStack;
    }
}
