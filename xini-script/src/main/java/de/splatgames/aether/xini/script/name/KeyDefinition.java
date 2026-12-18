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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies the definition that one file gives a configuration path.
 *
 * <p>A path can be defined by several files of a load. The definition names one of them, so an overridden script keeps
 * its own identity beside the one that overrides it. A file that writes a path more than once has one definition of
 * it: the occurrence that the file contributes to the merged configuration.
 *
 * @param file the file that defines the path
 * @param path the defined path, never the root path
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigurationTarget.Key
 */
@ApiStatus.Experimental
public record KeyDefinition(@NotNull FileKey file, @NotNull XiniPath path) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root path
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyDefinition {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        if (path.length() == 0) {
            throw new IllegalArgumentException("the root path names no definition");
        }
    }
}
