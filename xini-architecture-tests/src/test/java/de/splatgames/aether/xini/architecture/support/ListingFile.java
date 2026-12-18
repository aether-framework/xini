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

package de.splatgames.aether.xini.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads ordered, comment-aware listing resources from a repository.
 *
 * <p>Blank lines and lines whose stripped form starts with {@code #} are omitted. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ListingFile {

    /**
     * Repository-relative source path.
     */
    private final String relativePath;

    /**
     * Significant lines in file order.
     */
    private final List<Entry> entries;

    /**
     * Creates an immutable parsed listing.
     *
     * @param relativePath repository-relative source path
     * @param entries significant lines in file order
     */
    private ListingFile(@NotNull final String relativePath, @NotNull final List<Entry> entries) {
        this.relativePath = relativePath;
        this.entries = List.copyOf(entries);
    }

    /**
     * Reads a UTF-8 listing when the path denotes a regular file.
     *
     * @param repository repository containing the listing
     * @param relativePath path relative to the repository root
     * @return immutable listing, or {@code null} when the path is absent or not a regular file
     * @throws NullPointerException if either parameter is {@code null}
     * @throws UncheckedIOException if the file cannot be decoded or read
     */
    @Nullable
    public static ListingFile read(@NotNull final Repository repository, @NotNull final String relativePath) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(relativePath, "relativePath");
        final Path path = repository.root().resolve(relativePath);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            final List<Entry> entries = new ArrayList<>();
            final List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (int index = 0; index < lines.size(); index++) {
                final String stripped = lines.get(index).strip();
                if (!stripped.isEmpty() && !stripped.startsWith("#")) {
                    entries.add(new Entry(index + 1, stripped));
                }
            }
            return new ListingFile(relativePath, entries);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + relativePath, exception);
        }
    }

    /**
     * Returns the repository-relative source path.
     *
     * @return path supplied to {@link #read(Repository, String)}
     */
    @NotNull
    public String relativePath() {
        return this.relativePath;
    }

    /**
     * Returns significant lines in file order.
     *
     * @return immutable entries with original one-based line numbers
     */
    @NotNull
    public @Unmodifiable List<Entry> entries() {
        return this.entries;
    }

    /**
     * Describes one significant listing line.
     *
     * @param line original one-based line number
     * @param text stripped line text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(int line, @NotNull String text) {

        /**
         * Rejects null text.
         *
         * @param line original one-based line number
         * @param text stripped line text
         * @throws NullPointerException if {@code text} is {@code null}
         */
        public Entry {
            Objects.requireNonNull(text, "text");
        }
    }
}
