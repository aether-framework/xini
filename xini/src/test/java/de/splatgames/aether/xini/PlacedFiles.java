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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Stores the files of one test case on disk or in memory, behind the same operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PlacedFiles {

    /**
     * Storage of the files.
     */
    @NotNull
    private final SaveOutcomeTest.Place place;

    /**
     * Directory of disk files.
     */
    @NotNull
    private final Path directory;

    /**
     * Set of memory files.
     */
    @NotNull
    private final XiniMemoryFiles memory;

    /**
     * Creates an empty set.
     *
     * @param place storage of the files
     * @param directory directory of disk files
     */
    public PlacedFiles(@NotNull final SaveOutcomeTest.Place place, @NotNull final Path directory) {
        this.place = Objects.requireNonNull(place, "place");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.memory = XiniMemoryFiles.create();
    }

    /**
     * Creates or replaces one file.
     *
     * @param name file name
     * @param text content
     * @return these files
     * @throws IOException if the disk refuses
     */
    @NotNull
    public PlacedFiles put(@NotNull final String name, @NotNull final String text) throws IOException {
        if (this.place == SaveOutcomeTest.Place.DISK) {
            Files.writeString(this.directory.resolve(name), text);
        } else {
            this.memory.put(name, text);
        }
        return this;
    }

    /**
     * Creates or replaces one file with bytes that need not be text.
     *
     * @param name file name
     * @param bytes content
     * @throws IOException if the disk refuses
     */
    void putBytes(@NotNull final String name, @NotNull final byte[] bytes) throws IOException {
        if (this.place == SaveOutcomeTest.Place.DISK) {
            Files.write(this.directory.resolve(name), bytes);
        } else {
            this.memory.putBytes(name, bytes);
        }
    }

    /**
     * Deletes one file.
     *
     * @param name file name
     * @throws IOException if the disk refuses
     */
    public void delete(@NotNull final String name) throws IOException {
        if (this.place == SaveOutcomeTest.Place.DISK) {
            Files.delete(this.directory.resolve(name));
        } else {
            this.memory.delete(name);
        }
    }

    /**
     * Reads one file.
     *
     * @param name file name
     * @return content, or null for a missing file
     * @throws IOException if the disk refuses
     */
    @Nullable
    public String text(@NotNull final String name) throws IOException {
        if (this.place == SaveOutcomeTest.Place.MEMORY) {
            return this.memory.text(name);
        }
        final Path file = this.directory.resolve(name);
        return Files.exists(file) ? Files.readString(file) : null;
    }

    /**
     * Describes one file as a source.
     *
     * @param name file name
     * @return source
     */
    @NotNull
    public XiniSource source(@NotNull final String name) {
        return this.place == SaveOutcomeTest.Place.DISK ? XiniSource.file(this.directory.resolve(name))
                : XiniSource.memory(this.memory, name);
    }

    /**
     * Loads one file with default settings.
     *
     * @param name file name
     * @return configuration
     */
    @NotNull
    public XiniConfig load(@NotNull final String name) {
        return Xini.load(this.source(name));
    }
}
