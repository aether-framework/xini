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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.xini.lsp.analysis.IncludingTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Reads the closed files of the workspace that can include a document.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. What the search remembers is shared by all requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ClosedIncludingTexts implements IncludingTexts {

    /**
     * The shared instance.
     */
    @NotNull
    public static final ClosedIncludingTexts INSTANCE = new ClosedIncludingTexts();

    /**
     * The search, which reads only changed files again.
     */
    @NotNull
    private final IncludingFiles files = new IncludingFiles();

    /**
     * Creates the shared instance.
     */
    private ClosedIncludingTexts() {
    }

    /**
     * Reports whether a closed file that can include the document has a word in it.
     *
     * @param context the context of the request
     * @param word the word
     * @param spent tells whether the time for the search is over
     * @return whether one has it, or whether that is unknown because the search did not end or a file cannot be read
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public boolean mention(@NotNull final FeatureContext context, @NotNull final Pattern word,
                           @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(word, "word");
        Objects.requireNonNull(spent, "spent");
        final List<Path> folders = new ArrayList<>();
        for (final VfsPath folder : context.folders()) {
            final Path path = folder.resource().toPath();
            if (path != null) {
                folders.add(path);
            }
        }
        if (folders.isEmpty()) {
            return false;
        }
        final List<IncludingFiles.Open> open = new ArrayList<>();
        final Set<VfsPath> opened = new HashSet<>();
        for (final FileId file : context.analysis().openFiles()) {
            final ParsedFile parsed = context.syntax(file);
            if (parsed != null) {
                open.add(new IncludingFiles.Open(context.analysis().path(file), parsed.text()));
                opened.add(context.analysis().path(file));
            }
        }
        final IncludingFiles.Found found =
                this.files.find(context.path(), open, folders, context.cancellation(), spent);
        if (!found.complete()) {
            return true;
        }
        for (final VfsPath root : found.roots()) {
            context.cancellation().checkCancelled();
            if (!opened.contains(root) && (spent.getAsBoolean() || isIn(root, word))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a file has a word in it.
     *
     * @param file the file, which the search has read and found small enough
     * @param word the word
     * @return whether it has, or whether it cannot be read any more
     */
    private static boolean isIn(@NotNull final VfsPath file, @NotNull final Pattern word) {
        final Path path = file.resource().toPath();
        try {
            return path == null || word.matcher(Files.readString(path)).find();
        } catch (final IOException _) {
            return true;
        }
    }
}
