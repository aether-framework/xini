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

package de.splatgames.aether.xini.conformance;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Provides bounded access to portable relative files of one directory-form conformance case.
 *
 * @param name slash-separated case path below its group root
 * @param directory case directory
 * @param manifest parsed case manifest
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ConformanceCase(@NotNull String name,
                       @NotNull Path directory,
                       @NotNull CaseManifest manifest) {

    /**
     * Maximum bytes read from any one case file.
     */
    static final long MAX_FILE_BYTES = 67_108_864L;

    /**
     * Maximum directory entries visited when listing case content.
     */
    private static final int MAX_FILE_ENTRIES = 10_000;

    /**
     * Rejects null components while preserving the caller's normalized case identity.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ConformanceCase {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(manifest, "manifest");
    }

    /**
     * Reads the exact bytes of one path-safe case file after checking its size.
     *
     * @param file slash-separated relative file path
     * @return newly allocated exact file bytes
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} is absolute or has an empty, parent or backslash segment
     * @throws IllegalStateException if the file exceeds 67,108,864 bytes
     * @throws UncheckedIOException if metadata or content cannot be read
     */
    @NotNull
    byte[] bytes(@NotNull final String file) {
        return this.bytes(file, MAX_FILE_BYTES);
    }

    /**
     * Reads exact bytes using an injected maximum for a boundary control.
     *
     * @param file slash-separated relative file path
     * @param maximumBytes inclusive maximum byte count
     * @return newly allocated exact file bytes
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} is unsafe or {@code maximumBytes} is negative
     * @throws IllegalStateException if the file exceeds {@code maximumBytes}
     * @throws UncheckedIOException if metadata or content cannot be read
     */
    @NotNull
    byte[] bytes(@NotNull final String file, final long maximumBytes) {
        if (maximumBytes < 0L) {
            throw new IllegalArgumentException("maximumBytes must not be negative: " + maximumBytes);
        }
        final Path path = this.path(file);
        try {
            final long size = Files.size(path);
            if (size > maximumBytes) {
                throw new IllegalStateException(this.name + '/' + file + " has " + size
                        + " bytes, more than the limit of " + maximumBytes);
            }
            return Files.readAllBytes(path);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + this.name + '/' + file, exception);
        }
    }

    /**
     * Strictly decodes one path-safe case file as UTF-8 without removing a byte-order mark.
     *
     * @param file slash-separated relative file path
     * @return exact decoded text
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} violates the relative-path contract
     * @throws IllegalStateException if the file exceeds 67,108,864 bytes
     * @throws UncheckedIOException if reading fails or the bytes are not valid UTF-8
     */
    @NotNull
    String text(@NotNull final String file) {
        final byte[] bytes = this.bytes(file);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new UncheckedIOException(this.name + '/' + file + " is not valid UTF-8", exception);
        }
    }

    /**
     * Lists content files in slash-separated lexical order, excluding case-insensitive harness names.
     *
     * @return immutable relative content-file paths
     * @throws IllegalStateException if more than 10,000 directory entries are visited
     * @throws UncheckedIOException if the directory cannot be walked
     */
    @NotNull
    @Unmodifiable
    List<String> files() {
        return this.files(MAX_FILE_ENTRIES);
    }

    /**
     * Lists content files using an injected entry maximum for a boundary control.
     *
     * @param maximumEntries inclusive maximum number of walked entries
     * @return immutable relative content-file paths
     * @throws IllegalArgumentException if {@code maximumEntries} is negative
     * @throws IllegalStateException if more than {@code maximumEntries} entries are visited
     * @throws UncheckedIOException if the directory cannot be walked
     */
    @NotNull
    @Unmodifiable
    List<String> files(final int maximumEntries) {
        if (maximumEntries < 0) {
            throw new IllegalArgumentException("maximumEntries must not be negative: " + maximumEntries);
        }
        final List<String> result = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(this.directory)) {
            final List<Path> entries = paths.skip(1).limit((long) maximumEntries + 1L).toList();
            if (entries.size() > maximumEntries) {
                throw new IllegalStateException(this.name + " has more than " + maximumEntries
                        + " directory entries");
            }
            for (final Path path : entries) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                final String relative = this.directory.relativize(path).toString()
                        .replace(java.io.File.separatorChar, '/');
                if (ConformanceLayout.isManifestName(relative)
                        || (!relative.contains("/") && ConformanceLayout.isExpectationName(relative))) {
                    continue;
                }
                result.add(relative);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list conformance case " + this.name, exception);
        }
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    /**
     * Validates and resolves one portable slash-separated path below the case directory.
     *
     * @param file proposed relative file path
     * @return resolved path below the case directory
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path can escape, is drive-relative or has an empty segment
     */
    @NotNull
    private Path path(@NotNull final String file) {
        Objects.requireNonNull(file, "file");
        if (file.isEmpty() || file.indexOf('\\') >= 0 || file.indexOf(':') >= 0 || file.startsWith("/")) {
            throw new IllegalArgumentException("case file must be a portable slash-separated relative path: " + file);
        }
        for (final String segment : file.split("/", -1)) {
            if (segment.isEmpty() || segment.equals("..")) {
                throw new IllegalArgumentException("case file must not contain an empty or parent segment: " + file);
            }
        }
        final Path relative = Path.of(file);
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("case file must be relative: " + file);
        }
        return this.directory.resolve(relative);
    }

}
