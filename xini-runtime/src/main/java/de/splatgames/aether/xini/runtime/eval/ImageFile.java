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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds one file of a {@link StateImage}: its identity, its source unit and the script mode it runs with.
 *
 * <p>The unit is the one the load read and parsed; spans of diagnostics about the file point into it. Its text may hold
 * secret values; {@link #toString()} therefore names the resource, the mode and the length of the text, never the
 * text.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param resource identity of the file in the load
 * @param unit source unit of the file in the load's source map
 * @param mode effective script mode of the file after the host's grants
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StateImage
 */
@ApiStatus.Experimental
public record ImageFile(@NotNull ResourceId resource, @NotNull SourceUnit unit, @NotNull ScriptMode mode) {

    /**
     * Requires every component.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ImageFile {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(mode, "mode");
    }

    /**
     * Names the resource, the mode and the length of the text, never the text.
     *
     * @return for example {@code ImageFile[memory:app.xini, ALLOW, chars=42]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ImageFile[" + this.resource + ", " + this.mode + ", chars=" + this.unit.length() + ']';
    }
}
