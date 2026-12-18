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

import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Keeps the framework load result and XINI file-read result from one physical read together.
 *
 * @param result the framework-facing result
 * @param read the image-facing result
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record LoadedFile(@NotNull LoadResult result, @NotNull FileRead read) {

    /**
     * Rejects a missing half of the paired result.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LoadedFile {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(read, "read");
    }
}
