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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Lets a host token cancel one operation and nothing that outlives it.
 *
 * <p>A load hands its token to the query evaluator, and the evaluator keeps it for the lifetime of the loaded state:
 * every later read of a lazily computed value polls it. The host token of a loader, however, governs loads, reloads
 * and saves only. A read must never end as cancelled because the host cancelled its token after the load completed.
 * This token therefore forwards to the host token while its operation runs and reports "not cancelled" for good once
 * {@link #close()} ended the operation.
 *
 * <p>Instances are thread-safe: the open flag is volatile and the host token is thread-safe by its contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OperationCancellation implements Cancellation, AutoCloseable {

    /**
     * Token of the host.
     */
    @NotNull
    private final Cancellation host;

    /**
     * Whether the operation still runs.
     */
    private volatile boolean open = true;

    /**
     * Creates an open token over a host token.
     *
     * @param host token of the host
     * @throws NullPointerException if {@code host} is {@code null}
     */
    public OperationCancellation(@NotNull final Cancellation host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Reports whether the operation is still running and the host requested cancellation.
     *
     * @return {@code true} while open and cancelled by the host
     */
    @Override
    public boolean isCancelled() {
        return this.open && this.host.isCancelled();
    }

    /**
     * Throws the host's cancellation while the operation is still running.
     *
     * <p>The host token's own check runs, so a more specific {@code CancelledException} it throws is preserved.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if open and cancelled by the host
     */
    @Override
    public void checkCancelled() {
        if (this.open) {
            this.host.checkCancelled();
        }
    }

    /**
     * Ends the operation; the token never reports cancellation again. Idempotent.
     */
    @Override
    public void close() {
        this.open = false;
    }

    /**
     * Returns a summary without the host token.
     *
     * @return the state of the operation
     */
    @NotNull
    @Override
    public String toString() {
        return "OperationCancellation[" + (this.open ? "open" : "closed") + ']';
    }
}
