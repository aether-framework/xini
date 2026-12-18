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
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Reports that a required path has no valued key.
 *
 * <p>A XINI declaration without a value and a path that names only a section are missing for value access. An INI key
 * without an equals sign instead reads as empty text. A bounded search may provide a similar valued key through
 * {@link #suggestion()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniMissingKeyException extends XiniAccessException {

    /**
     * Serialization version for the initial exception representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Similar canonical key path, or null.
     */
    @Nullable
    private final String suggestion;

    /**
     * Creates one missing-key exception.
     *
     * @param failure rendered access failure
     * @param path requested path
     * @param suggestion similar key or null
     * @return a new missing-key exception
     * @throws NullPointerException if {@code failure} or {@code path} is {@code null}
     */
    @NotNull
    static XiniMissingKeyException of(@NotNull final Failure failure, @NotNull final XiniPath path,
                                      @Nullable final String suggestion) {
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(path, "path");
        return new XiniMissingKeyException(failure, path, suggestion);
    }

    /**
     * Stores one missing-key failure.
     *
     * @param failure complete safe failure
     * @param path complete requested path
     * @param suggestion similar key or null
     */
    private XiniMissingKeyException(@NotNull final Failure failure, @NotNull final XiniPath path,
                                    @Nullable final String suggestion) {
        super(failure, path);
        this.suggestion = suggestion;
    }

    /**
     * Returns the canonical path text of a similar valued key.
     *
     * @return the suggestion, or {@code null} when no close key was found
     */
    @Nullable
    public String suggestion() {
        return this.suggestion;
    }
}
