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

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reports that a live change was rolled back because a check of the configuration failed after it.
 *
 * <p>In a configuration whose scripts run, every change - a single {@code set}, {@code remove}, {@code reset} or
 * {@code replaceScript}, an {@code edit} as a whole, and {@code discardChanges} - runs the checks it can affect before
 * it is published. When one of them is false or fails, the change is refused: no state is published, no listener is
 * called, and the configuration keeps the values it had before the call. The exception carries {@code XINI4010}
 * first, followed by one diagnostic for each failed check: {@code XINI3022} for a check that is false, or the failure
 * of the check's script. Every affected check runs, so {@link #failedChecks()} names all that failed, in the order of
 * the file. A value of a {@code secret} key appears as {@code ***} in every view.
 *
 * <p>{@link #path()} names the first changed path of the refused change, and {@link #reason()} is
 * {@link XiniWritability#WRITABLE}: the key is writable and only the value is refused. The {@code try} forms return
 * the same diagnostics in an {@link XiniEditResult}, whose {@link XiniEditResult#failedChecks()} names the same
 * checks.
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWriteException
 */
public final class XiniCheckFailedException extends XiniWriteException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Reparseable canonical paths of the failed checks, in the order of the file.
     */
    @NotNull
    private final ArrayList<String> failedChecks;

    /**
     * Stores one refusal by checks.
     *
     * @param failure complete safe failure headed by {@code XINI4010}
     * @param path first changed absolute path of the refused change
     * @param failedChecks paths of the failed checks, in the order of the file
     * @throws NullPointerException if an argument is {@code null} or {@code failedChecks} holds {@code null}
     */
    XiniCheckFailedException(@NotNull final Failure failure, @NotNull final XiniPath path,
                             @NotNull final List<XiniPath> failedChecks) {
        super(failure, path, XiniWritability.WRITABLE);
        final ArrayList<String> paths = new ArrayList<>(failedChecks.size());
        for (final XiniPath check : failedChecks) {
            paths.add(Objects.requireNonNull(check, "failed check").toString());
        }
        this.failedChecks = paths;
    }

    /**
     * Returns the checks that failed after the refused change.
     *
     * @return the paths of the failed checks in the order of the file, never empty
     */
    @NotNull
    public @Unmodifiable List<XiniPath> failedChecks() {
        return this.failedChecks.stream().map(XiniPath::parse).toList();
    }
}
