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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names what a path in a script refers to: a key or a section of the configuration.
 *
 * <p>A target holds no value and no source position, so it stays equal when values change or text moves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReadSite
 */
@ApiStatus.Experimental
public sealed interface ConfigurationTarget permits ConfigurationTarget.Key, ConfigurationTarget.Section {

    /**
     * Returns the absolute path of the target.
     *
     * @return the path; the root path only for a section
     */
    @NotNull
    XiniPath path();

    /**
     * Names a key, which includes computed values and functions.
     *
     * @param path the absolute path of the key
     * @param definingFile the file whose own definition is read, or {@code null} for the definition that wins in the
     *                     whole load
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Key(@NotNull XiniPath path, @Nullable ResourceId definingFile) implements ConfigurationTarget {

        /**
         * Validates the path.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is the root path
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Key {
            Objects.requireNonNull(path, "path");
            if (path.length() == 0) {
                throw new IllegalArgumentException("the root path is a section");
            }
        }
    }

    /**
     * Names a section of the merged configuration.
     *
     * @param path the absolute path of the section, the root path for the root section
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Section(@NotNull XiniPath path) implements ConfigurationTarget {

        /**
         * Validates the path.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Section {
            Objects.requireNonNull(path, "path");
        }
    }
}
