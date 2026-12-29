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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies a place in a script that names something below a section.
 *
 * <p>Values are immutable and thread-safe.
 *
 * @param file file that contains the script
 * @param module file whose keys the path reaches through a module name, or {@code null} for every visible file
 * @param section the section before the dot
 * @param own path of the computed value that contains the place, or {@code null} for any other script
 * @param use what happens to the key
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniScriptQueries#KEY_CHOICES
 */
@ApiStatus.Experimental
public record KeyPlace(@NotNull FileKey file, @Nullable ResourceId module, @NotNull XiniPath section,
                       @Nullable XiniPath own, @NotNull Use use) {

    /**
     * Rejects missing components.
     *
     * @throws NullPointerException if {@code file}, {@code section} or {@code use} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyPlace {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(use, "use");
    }

    /**
     * Says what a script does with the key it names.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public enum Use {
        /**
         * It reads or calls the key.
         */
        READ,
        /**
         * It gives the key another value.
         */
        WRITE
    }
}
