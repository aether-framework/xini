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
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.XiniFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports that a file to be saved is no longer the file that was loaded.
 *
 * <p>Another program or person changed or deleted the file in the meantime. Nothing was written to any file, and every
 * unsaved change is still pending. The caller decides: save again with
 * {@link de.splatgames.aether.xini.store.XiniSaveOptions.Conflict#OVERWRITE} to replace the other version, or keep the
 * file and drop the changes with {@link XiniConfig#discardChanges()}.
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig#save()
 */
public final class XiniSaveConflictException extends XiniSaveException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * First conflicting file, or null after deserialization.
     */
    @Nullable
    private final transient XiniFile file;

    /**
     * Hash of the bytes that were loaded.
     */
    @NotNull
    private final String loadedHash;

    /**
     * Hash of the bytes found by the save, or null for a deleted file.
     */
    @Nullable
    private final String currentHash;

    /**
     * Stores one refused save.
     *
     * @param failure complete safe failure
     * @param files outcome of every file with changes
     * @param file first conflicting file
     * @param loadedHash hash of the loaded bytes
     * @param currentHash hash of the bytes found, or {@code null} when the file is gone or could not be hashed
     * @throws NullPointerException if an argument other than {@code currentHash} is {@code null}
     */
    XiniSaveConflictException(@NotNull final Failure failure,
                              @NotNull final List<XiniSaveResult.FileOutcome> files, @NotNull final XiniFile file,
                              @NotNull final String loadedHash, @Nullable final String currentHash) {
        super(failure, files);
        this.file = Objects.requireNonNull(file, "file");
        this.loadedHash = Objects.requireNonNull(loadedHash, "loadedHash");
        this.currentHash = currentHash;
    }

    /**
     * Returns the first file that differs from the loaded one.
     *
     * @return the conflicting file as it was loaded
     * @throws IllegalStateException if this exception was deserialized; the file is not part of the serialized form
     */
    @NotNull
    public XiniFile file() {
        if (this.file == null) {
            throw new IllegalStateException("a deserialized exception does not hold its file");
        }
        return this.file;
    }

    /**
     * Returns the hash of the bytes the configuration was loaded from.
     *
     * @return lower-case hexadecimal SHA-256 hash
     */
    @NotNull
    public String loadedHash() {
        return this.loadedHash;
    }

    /**
     * Returns the hash of the bytes the save found.
     *
     * @return lower-case hexadecimal SHA-256 hash, or {@code null} when the file was deleted or is larger than the
     * loader's file limit and therefore was not read completely
     */
    @Nullable
    public String currentHash() {
        return this.currentHash;
    }
}
