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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Tells which files are the same behind links.
 *
 * <p>A file that does not exist, such as an unsaved one, stands where the links of its folders lead. Each answer of the
 * file system is remembered for the life of the instance, which serves one request.
 *
 * <p>Not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RealFiles {

    /**
     * The files asked about so far.
     */
    @NotNull
    private final Map<Path, Path> known = new HashMap<>();

    /**
     * Returns where a file really is.
     *
     * @param file the file
     * @return the file without links, or the file itself when the file system cannot tell
     */
    @NotNull
    Path of(@NotNull final Path file) {
        Path real = this.known.get(file);
        if (real == null) {
            real = this.follow(file);
            this.known.put(file, real);
        }
        return real;
    }

    /**
     * Returns where a resource really is.
     *
     * @param resource the resource
     * @return the resource of the file without links; the resource itself when it is no file
     */
    @NotNull
    ResourceId of(@NotNull final ResourceId resource) {
        final Path file = resource.toPath();
        return file == null ? resource : ResourceId.file(this.of(file));
    }

    /**
     * Asks the file system, and for a file that is not there asks about its folder.
     *
     * @param file the file
     * @return the file without links
     */
    @NotNull
    private Path follow(@NotNull final Path file) {
        try {
            return file.toRealPath();
        } catch (final IOException missing) {
            final Path folder = file.getParent();
            final Path name = file.getFileName();
            return folder == null || name == null ? file : this.of(folder).resolve(name);
        }
    }
}
