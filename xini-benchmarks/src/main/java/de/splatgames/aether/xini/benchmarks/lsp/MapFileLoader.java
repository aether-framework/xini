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

package de.splatgames.aether.xini.benchmarks.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stands in for the disk of the benchmark host with a thread-safe map from canonical path to text.
 * A path without an entry does not exist. The test sources of {@code xini-lsp} hold another copy of this loader,
 * {@code de.splatgames.aether.xini.lsp.MapFileLoader}, which also stores texts decoded with a byte-order mark; test
 * sources are not on the class path of another module, so the benchmarks carry their own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapFileLoader implements FileLoader {

    /**
     * Stored disk texts by canonical path.
     */
    @NotNull
    private final Map<String, SourceText> files = new ConcurrentHashMap<>();

    /**
     * Creates an empty disk.
     */
    MapFileLoader() {
        // Entries are added with put.
    }

    /**
     * Stores or replaces the disk text of a path.
     *
     * @param uri canonical path
     * @param text complete disk text
     * @return this loader
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    MapFileLoader put(@NotNull final String uri, @NotNull final String text) {
        this.files.put(Objects.requireNonNull(uri, "uri"), SourceText.of(uri, Objects.requireNonNull(text, "text")));
        return this;
    }

    /**
     * Loads the stored text of a path.
     *
     * @param path canonical virtual-file path
     * @param cancellation host lifetime token
     * @return the stored text without load diagnostics, or {@code null} when the path has no entry
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Override
    public LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final SourceText text = this.files.get(Objects.requireNonNull(path, "path").value());
        return text == null ? null : new LoadedFile(text, List.of());
    }
}
