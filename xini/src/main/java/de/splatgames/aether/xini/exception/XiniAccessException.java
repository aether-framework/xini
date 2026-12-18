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

import java.util.Objects;

/**
 * Base class for a failed read of one absolute configuration path.
 *
 * <p>The complete path remains available even when the rendered message abbreviates it. The path names configuration
 * structure and never contains a key's value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public abstract class XiniAccessException extends XiniException {

    /**
     * Serialization version for the initial exception representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Reparseable canonical path text.
     */
    @NotNull
    private final String path;

    /**
     * Creates one access exception from a path and rendered failure.
     *
     * @param failure complete safe failure
     * @param path complete absolute path
     * @throws NullPointerException if an argument is {@code null}
     */
    XiniAccessException(@NotNull final Failure failure, @NotNull final XiniPath path) {
        super(Objects.requireNonNull(failure, "failure"));
        this.path = Objects.requireNonNull(path, "path").toString();
    }

    /**
     * Returns the complete absolute path that was read.
     *
     * @return a newly parsed immutable path
     */
    @NotNull
    public XiniPath path() {
        return XiniPath.parse(this.path);
    }
}
