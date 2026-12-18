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

import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Compares frozen reference-profile expectations exactly without consulting an expectation mode or writing files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrozenExpectations {

    /**
     * Prevents instantiation of the exact comparer.
     */
    private FrozenExpectations() {
    }

    /**
     * Requires an existing bounded UTF-8 file to equal the supplied text byte for byte after decoding.
     *
     * <p>No line ending normalization or final-line-feed insertion is performed. A mismatch is always a failure and
     * never changes the expectation, including when the process requests update mode.
     *
     * @param file absolute expectation path or a path relative to the current Maven module
     * @param actual exact generated text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} names a directory
     * @throws IllegalStateException if the expectation exceeds the case-file byte limit
     * @throws UncheckedIOException if metadata or content cannot be read
     * @throws SnapshotMismatchError if the expectation is missing, malformed UTF-8 or different
     */
    static void assertMatches(@NotNull final Path file, @NotNull final String actual) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        final Path resolved = resolve(file);
        if (Files.isDirectory(resolved)) {
            throw new IllegalArgumentException("frozen expectation is a directory: " + resolved);
        }
        if (!Files.exists(resolved)) {
            throw new SnapshotMismatchError(
                    "frozen expectation is missing: " + resolved + "; it is written by hand, never by a test run",
                    "", actual, resolved.toString());
        }
        final byte[] bytes;
        try {
            final long size = Files.size(resolved);
            if (size > ConformanceCase.MAX_FILE_BYTES) {
                throw new IllegalStateException("frozen expectation " + resolved + " has " + size
                        + " bytes, more than the limit of " + ConformanceCase.MAX_FILE_BYTES);
            }
            bytes = Files.readAllBytes(resolved);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read frozen expectation " + resolved, exception);
        }
        final String expected;
        try {
            expected = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw mismatch(resolved, "", actual);
        }
        if (!expected.equals(actual)) {
            throw mismatch(resolved, expected, actual);
        }
    }

    /**
     * Resolves a path with the same Maven-base rule as the conformance resource root.
     *
     * @param file supplied path
     * @return absolute normalized path
     */
    @NotNull
    private static Path resolve(@NotNull final Path file) {
        if (file.isAbsolute()) {
            return file.normalize();
        }
        final String base = System.getProperty("basedir", System.getProperty("user.dir"));
        return Path.of(base).resolve(file).toAbsolutePath().normalize();
    }

    /**
     * Builds the fixed mismatch shape shared by malformed and different expectations.
     *
     * @param file resolved expectation path
     * @param expected decoded expected text, or empty text when decoding failed
     * @param actual generated text
     * @return new mismatch error
     */
    @NotNull
    private static SnapshotMismatchError mismatch(@NotNull final Path file,
                                                   @NotNull final String expected,
                                                   @NotNull final String actual) {
        return new SnapshotMismatchError(
                "frozen expectation differs: " + file
                        + "; a test run never regenerates it",
                expected, actual, file.toString());
    }
}
