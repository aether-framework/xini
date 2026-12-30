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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Failure;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports that a load, a reload or a save ended because it was cancelled.
 *
 * <p>The exception always carries {@code XINI5014}. It is thrown when the cancellation token of
 * {@link de.splatgames.aether.xini.host.XiniHostOptions} reports cancellation while the operation runs, and when
 * the thread that runs a save or a staleness check is interrupted while it waits for a file or writes one. An
 * interrupt alone does not cancel a load or a reload. Both the throwing form and the {@code try} form of an operation
 * throw it: a cancelled operation has no outcome that a result could carry.
 *
 * <p>A cancellation leaves no file half-written. A cancelled load returns no configuration, a cancelled reload keeps
 * the previous state, and a save that is cancelled before its first file leaves the files and the pending changes
 * untouched. A save of several files that is cancelled or interrupted between two files keeps the files it wrote;
 * their changes no longer count as unsaved, and the other changes stay pending. When the thread was interrupted, its
 * interrupt status stays set: the exception never clears it, so code further up the stack still sees the request to
 * stop.
 *
 * <p>The exception has one diagnostic and no source position. Its {@link #getCause() cause} may hold the signal that
 * ended the operation; the type of that cause is not part of the API.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeCancelledLoad :
 * final AtomicBoolean stop = new AtomicBoolean(true);
 * final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancelWhen(stop::get)).build();
 * try {
 *     loader.load(XiniSource.text("app.xini", "port = 8080\n"));
 *     return "loaded";
 * } catch (final XiniCancelledException cancelled) {
 *     return cancelled.code();                                // XINI5014
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniCancelledException extends XiniException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stores one cancellation.
     *
     * @param failure complete safe failure headed by {@code XINI5014}
     * @param cause the signal that ended the operation
     * @throws NullPointerException if an argument is {@code null}
     */
    XiniCancelledException(@NotNull final Failure failure, @NotNull final Throwable cause) {
        super(failure);
        this.initCause(Objects.requireNonNull(cause, "cause"));
    }
}
