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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Collects the corpus cases that are left out with the {@code :skip} attribute.
 *
 * <p>A conformance case whose committed expectation states the language rule while the implementation still deviates
 * from it carries {@code :skip}. The corpus runner leaves such a case out; the runner of its group lists it as a known
 * defect and proves with this collector that the deviation still exists, so the attribute is removed as soon as the
 * defect is repaired.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SkippedCases {

    /**
     * Upper bound of files inspected below one root.
     */
    private static final int MAX_FILES = 10_000;

    /**
     * Upper bound of case blocks read from one corpus file.
     */
    private static final int MAX_CASES = 10_000;

    /**
     * Prevents instantiation of this static collector.
     */
    private SkippedCases() {
    }

    /**
     * Collects every skipped case of the corpora below one root.
     *
     * @param root directory searched recursively for corpus files
     * @return skipped cases ordered by relative path and position
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if the root holds more than 10,000 files or a corpus more than 10,000 cases
     * @throws UncheckedIOException if a directory or a corpus cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<Skipped> below(@NotNull final Path root) {
        return cases(root, true);
    }

    /**
     * Collects every case of the corpora below one root, skipped or not.
     *
     * @param root directory searched recursively for corpus files
     * @return cases ordered by relative path and position
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if the root holds more than 10,000 files or a corpus more than 10,000 cases
     * @throws UncheckedIOException if a directory or a corpus cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<Skipped> every(@NotNull final Path root) {
        return cases(root, false);
    }

    /**
     * Collects the cases of the corpora below one root.
     *
     * @param root directory searched recursively for corpus files
     * @param onlySkipped whether only the cases with the {@code :skip} attribute are collected
     * @return cases ordered by relative path and position
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if the root holds more than 10,000 files or a corpus more than 10,000 cases
     * @throws UncheckedIOException if a directory or a corpus cannot be read
     */
    @NotNull
    @Unmodifiable
    private static List<Skipped> cases(@NotNull final Path root, final boolean onlySkipped) {
        Objects.requireNonNull(root, "root");
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = new ArrayList<>(walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(ConformanceLayout.CORPUS_SUFFIX))
                    .limit(MAX_FILES + 1L).toList());
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + root, exception);
        }
        if (files.size() > MAX_FILES) {
            throw new IllegalStateException("more than " + MAX_FILES + " corpus files below " + root);
        }
        files.sort(Path::compareTo);
        final List<Skipped> result = new ArrayList<>();
        for (final Path file : files) {
            final String relative = root.relativize(file).toString().replace('\\', '/');
            collect(relative, read(file), result, onlySkipped);
        }
        return List.copyOf(result);
    }

    /**
     * Adds the cases of one corpus text.
     *
     * <p>A case is a header block {@code ===}, name, attribute lines, {@code ===}, followed by its input and an
     * optional {@code ---} line with the expectation. The line end before {@code ---} belongs to the separator.
     *
     * @param relative corpus path relative to the searched root
     * @param text corpus text with LF or CRLF line ends
     * @param result list the cases are added to
     * @param onlySkipped whether only the skipped cases are added
     * @throws IllegalStateException if the corpus holds more than 10,000 cases
     */
    private static void collect(@NotNull final String relative,
                                @NotNull final String text,
                                @NotNull final List<Skipped> result,
                                final boolean onlySkipped) {
        final String[] parts = text.replace("\r\n", "\n").split("(?m)^===\\n", -1);
        if (parts.length > 2 * MAX_CASES + 1) {
            throw new IllegalStateException("more than " + MAX_CASES + " cases in " + relative);
        }
        for (int index = 1; index + 1 < parts.length; index += 2) {
            final String[] header = parts[index].split("\\n");
            boolean skipped = false;
            for (int line = 1; line < header.length; line++) {
                skipped |= header[line].equals(":skip");
            }
            if (onlySkipped && !skipped) {
                continue;
            }
            final String body = parts[index + 1];
            final int separator = body.indexOf("\n---\n");
            final String input = separator < 0 ? body : body.substring(0, separator);
            final String expected = separator < 0 ? "" : body.substring(separator + "\n---\n".length());
            result.add(new Skipped(relative, header[0], input, expected));
        }
    }

    /**
     * Reads one UTF-8 file.
     *
     * @param file regular file
     * @return decoded text
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * One skipped corpus case.
     *
     * @param file corpus path relative to the searched root, with {@code /} separators
     * @param name case name
     * @param input case input without the line end before the separator
     * @param expected committed expectation, empty when the case has none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Skipped(@NotNull String file, @NotNull String name, @NotNull String input, @NotNull String expected) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        Skipped {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(expected, "expected");
        }

        /**
         * Returns the corpus kind named by the file.
         *
         * @return middle part of {@code <stem>.<kind>.corpus}
         */
        @NotNull
        String kind() {
            final String fileName = this.file.substring(this.file.lastIndexOf('/') + 1);
            final String[] parts = fileName.split("\\.", -1);
            return parts.length == 3 ? parts[1] : "";
        }

        /**
         * Returns the case identity used in defect lists.
         *
         * @return relative file and case name joined by {@code #}
         */
        @NotNull
        String id() {
            return this.file + '#' + this.name;
        }
    }
}
