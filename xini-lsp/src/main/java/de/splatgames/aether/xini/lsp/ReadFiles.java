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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers the closed files that a server has read.
 *
 * <p>An answer that has to be complete depends on all of them, also on those without a place in it: such a file can
 * have one on the disk by now. A path is never forgotten; the server itself leaves out the files whose text it no
 * longer holds when it compares them with the disk, and a
 * request compares only those that include lines link to it.
 *
 * <h2>Thread safety</h2>
 * Thread-safe when the wrapped loader is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReadFiles implements FileLoader {

    /**
     * Loader of the texts.
     */
    @NotNull
    private final FileLoader next;

    /**
     * The files that were asked for, also the missing ones.
     */
    @NotNull
    private final Set<VfsPath> paths = ConcurrentHashMap.newKeySet();

    /**
     * Wraps a loader.
     *
     * @param next loader of the texts
     * @throws NullPointerException if {@code next} is {@code null}
     */
    ReadFiles(@NotNull final FileLoader next) {
        this.next = Objects.requireNonNull(next, "next");
    }

    /**
     * Loads a file and remembers its path.
     *
     * @param path the path
     * @param cancellation the cancellation of the server
     * @return the answer of the wrapped loader, {@code null} for a file that does not exist
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    @Nullable
    @Override
    public LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
        this.paths.add(Objects.requireNonNull(path, "path"));
        return this.next.load(path, cancellation);
    }

    /**
     * Returns the remembered files that an analysis knows.
     *
     * @param analysis the analysis
     * @return the files by path
     */
    @NotNull
    @Unmodifiable
    List<FileId> in(@NotNull final Analysis analysis) {
        return this.paths.stream().sorted().map(analysis::fileId).filter(Objects::nonNull).toList();
    }
}
