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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries one validated include line from a parsed file to graph loading.
 *
 * @param path span of the quoted path literal
 * @param written decoded source spelling
 * @param request validated resolver request
 * @param optional whether absence is allowed
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record IncludeLine(@NotNull Span path, @NotNull String written, @NotNull String request, boolean optional) {

    /**
     * Rejects null reference components.
     *
     * @throws NullPointerException if {@code path}, {@code written} or {@code request} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeLine {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(request, "request");
    }
}
