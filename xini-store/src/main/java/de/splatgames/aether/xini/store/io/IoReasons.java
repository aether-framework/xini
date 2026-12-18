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

package de.splatgames.aether.xini.store.io;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.util.Objects;

/**
 * Converts I/O failures to bounded, path-free reason text.
 *
 * <p>Exception messages are deliberately ignored because a store implementation may include a path or file content in
 * them. A file-system reason is retained only where the JDK exposes it separately from the involved paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IoReasons {

    /**
     * Prevents construction of the mapper.
     */
    private IoReasons() {
    }

    /**
     * Maps one failure to path-free text suitable for a result.
     *
     * @param failure failure to classify
     * @return fixed text or the operating system's path-free reason
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String of(@NotNull final IOException failure) {
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof NoSuchFileException) {
            return "file not found";
        }
        if (failure instanceof AccessDeniedException) {
            return "permission denied";
        }
        if (failure instanceof FileAlreadyExistsException) {
            return "file already exists";
        }
        if (failure instanceof ClosedByInterruptException || failure instanceof InterruptedIOException) {
            return "interrupted";
        }
        if (failure instanceof FileSystemException fileSystemFailure && fileSystemFailure.getReason() != null) {
            return fileSystemFailure.getReason();
        }
        return "I/O error: " + failure.getClass().getSimpleName();
    }
}
