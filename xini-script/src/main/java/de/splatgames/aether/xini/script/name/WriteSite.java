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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one place of a script body that an assignment changes.
 *
 * <p>The span covers the longest part of the written place that names the target. An assignment that goes on behind a
 * key, with a field or an index, changes a part of its value; a key is only written as a whole.
 *
 * @param span the span of the path in the file of the script
 * @param target what the place refers to
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReadSet
 */
@ApiStatus.Experimental
public record WriteSite(@NotNull Span span, @NotNull ConfigurationTarget target) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WriteSite {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(target, "target");
    }
}
