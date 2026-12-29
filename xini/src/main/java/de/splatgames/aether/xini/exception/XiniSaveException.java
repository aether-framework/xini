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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.failure.Failure;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports that a save could not write every file with unsaved changes.
 *
 * <p>{@link #result()} tells for every file whether it was written. Changes of written files are saved; every other
 * change is still pending in the configuration, so a later save writes the rest. A {@link XiniSaveConflictException}
 * reports the case in which a file differs from the one that was loaded. No message, diagnostic or edit holds the value
 * of a secret key.
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig#save()
 */
public class XiniSaveException extends XiniException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Outcome of every file, or null after deserialization.
     */
    @Nullable
    private final transient List<XiniSaveResult.FileOutcome> files;

    /**
     * Stores one failed save.
     *
     * @param failure complete safe failure
     * @param files outcome of every file with changes
     * @throws NullPointerException if an argument or element is {@code null}
     */
    XiniSaveException(@NotNull final Failure failure, @NotNull final List<XiniSaveResult.FileOutcome> files) {
        super(Objects.requireNonNull(failure, "failure"));
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
    }

    /**
     * Returns this failure as a non-throwing save result.
     *
     * <p>The outcomes of the files are not part of the serialized form: the result of a deserialized exception keeps
     * its diagnostics and lists no files.
     *
     * @return a new failed result whose {@link XiniSaveResult#orThrow()} throws this exception
     */
    @NotNull
    public XiniSaveResult result() {
        return EditResults.saveFailed(this, this.files == null ? List.of() : this.files);
    }
}
