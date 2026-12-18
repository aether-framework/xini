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

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Discovers manifest-bearing directories and builds their lazy runner-agnostic test tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseDirectories {

    /**
     * Maximum directories visited during one discovery walk.
     */
    static final int MAX_DIRECTORIES = 100_000;

    /**
     * Prevents instantiation of the directory-case factory.
     */
    private CaseDirectories() {
    }

    /**
     * Builds a nested group while leaving all case-file reads to executable bodies.
     *
     * @param root root searched iteratively for manifest-bearing directories
     * @param subject subject that computes snapshots and checks
     * @return immutable group containing cases in lexical path order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if more than 100,000 directories are visited
     * @throws UncheckedIOException if a directory cannot be listed
     */
    @NotNull
    static TestGroup of(@NotNull final Path root, @NotNull final CaseSubject subject) {
        return of(root, subject, MAX_DIRECTORIES);
    }

    /**
     * Builds a nested group with an injected directory maximum for a boundary control.
     *
     * @param root root searched iteratively for manifest-bearing directories
     * @param subject subject that computes snapshots and checks
     * @param maximumDirectories inclusive maximum number of directories visited
     * @return immutable group containing cases in lexical path order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maximumDirectories} is negative
     * @throws IllegalStateException if more than {@code maximumDirectories} directories are visited
     * @throws UncheckedIOException if a directory cannot be listed
     */
    @NotNull
    static TestGroup of(@NotNull final Path root,
                        @NotNull final CaseSubject subject,
                        final int maximumDirectories) {
        return of(root, subject, maximumDirectories, Set.of());
    }

    /**
     * Builds a nested group that leaves out the listed cases, the known defects a runner checks on its own.
     *
     * @param root root searched iteratively for manifest-bearing directories
     * @param subject subject that computes snapshots and checks
     * @param maximumDirectories inclusive maximum number of directories visited
     * @param skipped slash-separated names of the cases left out, relative to the root
     * @return immutable group containing the other cases in lexical path order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maximumDirectories} is negative
     * @throws IllegalStateException if more than {@code maximumDirectories} directories are visited
     * @throws UncheckedIOException if a directory cannot be listed
     */
    @NotNull
    static TestGroup of(@NotNull final Path root,
                        @NotNull final CaseSubject subject,
                        final int maximumDirectories,
                        @NotNull final Set<String> skipped) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(skipped, "skipped");
        if (maximumDirectories < 0) {
            throw new IllegalArgumentException("maximumDirectories must not be negative: " + maximumDirectories);
        }
        final String rootName = root.getFileName() == null ? root.toString() : root.getFileName().toString();
        if (!Files.exists(root)) {
            return new TestGroup(rootName, root.toUri(), List.of());
        }
        final DirectoryBuilder tree = new DirectoryBuilder(rootName, root);
        final ArrayDeque<Path> pending = new ArrayDeque<>();
        pending.add(root);
        final int[] visited = new int[] {0};
        while (!pending.isEmpty()) {
            final Path directory = pending.removeFirst();
            visited[0]++;
            if (visited[0] > maximumDirectories) {
                throw new IllegalStateException("more than " + maximumDirectories + " directories below " + root);
            }
            final Path manifest = directory.resolve(ConformanceLayout.MANIFEST);
            if (Files.isRegularFile(manifest)) {
                if (!skipped.contains(root.relativize(directory).toString()
                        .replace(java.io.File.separatorChar, '/'))) {
                    addCase(tree, root, directory, manifest, subject);
                }
                continue;
            }
            final List<Path> children = childDirectories(directory, maximumDirectories);
            pending.addAll(children);
        }
        return freeze(tree);
    }

    /**
     * Lists direct child directories in lexical file-name order.
     *
     * @param directory directory to list
     * @param maximumDirectories inclusive maximum number of directories visited by the caller
     * @return sorted child directories, capped at one beyond the caller's maximum
     * @throws UncheckedIOException if listing fails
     */
    @NotNull
    private static List<Path> childDirectories(@NotNull final Path directory, final int maximumDirectories) {
        try (Stream<Path> children = Files.list(directory)) {
            return children.filter(Files::isDirectory)
                    .sorted((left, right) -> left.getFileName().toString()
                            .compareTo(right.getFileName().toString()))
                    .limit((long) maximumDirectories + 1L)
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list case directory " + directory, exception);
        }
    }

    /**
     * Inserts one lazily executable case into its parent directory node.
     *
     * @param tree mutable root builder
     * @param root discovery root
     * @param directory case directory
     * @param manifest manifest file used as source URI
     * @param subject case subject
     */
    private static void addCase(@NotNull final DirectoryBuilder tree,
                                @NotNull final Path root,
                                @NotNull final Path directory,
                                @NotNull final Path manifest,
                                @NotNull final CaseSubject subject) {
        final String relative = root.relativize(directory).toString().replace(java.io.File.separatorChar, '/');
        if (relative.isEmpty()) {
            tree.cases.put(tree.name, new TestCase(tree.name, manifest.toUri(),
                    () -> runCase(tree.name, directory, manifest, subject)));
            return;
        }
        final String[] segments = relative.split("/");
        DirectoryBuilder parent = tree;
        for (final String segment : List.of(segments).subList(0, segments.length - 1)) {
            final Path childPath = parent.path.resolve(segment);
            parent = parent.directories.computeIfAbsent(segment, ignored -> new DirectoryBuilder(segment, childPath));
        }
        final String caseName = segments[segments.length - 1];
        final String fullName = relative;
        parent.cases.put(caseName, new TestCase(caseName, manifest.toUri(),
                () -> runCase(fullName, directory, manifest, subject)));
    }

    /**
     * Executes one case in snapshot, invariant and expected-mark order.
     *
     * @param name slash-separated case name
     * @param directory case directory
     * @param manifestFile manifest path
     * @param subject subject that owns snapshots and checks
     * @throws Exception if subject processing cannot complete
     */
    private static void runCase(@NotNull final String name,
                                @NotNull final Path directory,
                                @NotNull final Path manifestFile,
                                @NotNull final CaseSubject subject) throws Exception {
        final CaseManifest manifest = CaseManifest.parse(readManifest(manifestFile, name), name);
        if (!manifest.host().equals(CaseHost.NONE) && !subject.acceptsHost()) {
            throw new AssertionError(name + ": manifest member 'host' is not supported by this group");
        }
        final ConformanceCase conformanceCase = new ConformanceCase(name, directory, manifest);
        final Path rootFile = directory.resolve(manifest.root());
        if (!Files.isRegularFile(rootFile)) {
            throw new AssertionError(name + ": root file '" + manifest.root() + "' is missing");
        }
        assertNoOrphans(conformanceCase);
        for (final String kind : manifest.snapshots()) {
            final Path expected = directory.resolve(ConformanceLayout.EXPECTED_PREFIX + kind);
            if (ConformanceLayout.isByteKind(kind)) {
                final byte[] actual = subject.bytes(conformanceCase, kind);
                if (actual == null) {
                    throw new AssertionError(name + ": byte kind '" + kind + "' is not produced by this group");
                }
                assertBytes(name, expected, actual, ExpectMode.current());
            } else {
                Golden.assertMatches(expected, subject.snapshot(conformanceCase, kind));
            }
        }
        subject.check(conformanceCase);
        SyntaxChecks.assertErrorMark(name, subject.hasErrors(conformanceCase), manifest.expectErrors());
    }

    /**
     * Compares raw bytes with an expected file under an expectation mode.
     *
     * <p>Nothing is normalized: a missing final line feed, CRLF against LF or a trailing U+001A is a difference. A
     * missing file fails in strict mode and is never written there; verify mode writes it and fails; update mode writes
     * a missing or differing file and passes. Written files hold exactly {@code actual}.
     *
     * @param name case name prefixed to a failure
     * @param file expected file
     * @param actual exact actual bytes
     * @param mode expectation mode
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the mode requires a failure for a difference or a missing file
     * @throws IllegalStateException if the expected file exceeds the case-file limit
     * @throws UncheckedIOException if reading or writing the file fails
     */
    static void assertBytes(@NotNull final String name,
                            @NotNull final Path file,
                            @NotNull final byte[] actual,
                            @NotNull final ExpectMode mode) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(mode, "mode");
        final String fileName = String.valueOf(file.getFileName());
        try {
            if (!Files.isRegularFile(file)) {
                if (mode.writesMissing()) {
                    Files.write(file, actual);
                }
                if (mode.rewritesMismatches()) {
                    return;
                }
                throw new AssertionError(mode.writesMissing()
                        ? name + ": " + fileName + " was missing and has been written"
                        : name + ": " + fileName + " is missing");
            }
            final long size = Files.size(file);
            if (size > ConformanceCase.MAX_FILE_BYTES) {
                throw new IllegalStateException(name + ": " + fileName + " has " + size
                        + " bytes, more than the limit of " + ConformanceCase.MAX_FILE_BYTES);
            }
            final byte[] expected = Files.readAllBytes(file);
            final int offset = Arrays.mismatch(expected, actual);
            if (offset < 0) {
                return;
            }
            if (mode.rewritesMismatches()) {
                Files.write(file, actual);
                return;
            }
            throw new AssertionError(name + ": " + fileName + " differs at byte " + offset + " (expected "
                    + expected.length + " bytes, actual " + actual.length + ")");
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot compare " + name + "/" + fileName, exception);
        }
    }

    /**
     * Strictly reads a case-bounded JSON manifest before a case value exists.
     *
     * @param file manifest file
     * @param name case name
     * @return exact UTF-8 manifest text
     * @throws IllegalStateException if the manifest exceeds the case-file limit
     * @throws UncheckedIOException if reading or decoding fails
     */
    @NotNull
    static String readManifest(@NotNull final Path file, @NotNull final String name) {
        return readManifest(file, name, ConformanceCase.MAX_FILE_BYTES);
    }

    /**
     * Strictly reads a manifest using an injected size maximum for a boundary control.
     *
     * @param file manifest file
     * @param name case name
     * @param maximumBytes inclusive maximum byte count
     * @return exact UTF-8 manifest text
     * @throws IllegalArgumentException if {@code maximumBytes} is negative
     * @throws IllegalStateException if the manifest exceeds {@code maximumBytes}
     * @throws UncheckedIOException if reading or decoding fails
     */
    @NotNull
    static String readManifest(@NotNull final Path file, @NotNull final String name, final long maximumBytes) {
        if (maximumBytes < 0L) {
            throw new IllegalArgumentException("maximumBytes must not be negative: " + maximumBytes);
        }
        try {
            final long size = Files.size(file);
            if (size > maximumBytes) {
                throw new IllegalStateException(name + "/case.json has " + size
                        + " bytes, more than the limit of " + maximumBytes);
            }
            final byte[] bytes = Files.readAllBytes(file);
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new UncheckedIOException(name + "/case.json is not valid UTF-8", exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + name + "/case.json", exception);
        }
    }

    /**
     * Rejects direct expectation files whose suffix is not declared by the manifest.
     *
     * @param conformanceCase case to inspect
     * @throws AssertionError if an orphaned expectation exists
     * @throws UncheckedIOException if the directory cannot be listed
     */
    private static void assertNoOrphans(@NotNull final ConformanceCase conformanceCase) {
        try (Stream<Path> files = Files.list(conformanceCase.directory())) {
            final List<Path> sorted = files.filter(Files::isRegularFile)
                    .sorted((left, right) -> left.getFileName().toString()
                            .compareTo(right.getFileName().toString()))
                    .toList();
            for (final Path file : sorted) {
                final String fileName = file.getFileName().toString();
                if (!ConformanceLayout.isExpectationName(fileName)) {
                    continue;
                }
                final String kind = fileName.substring(ConformanceLayout.EXPECTED_PREFIX.length());
                if (!conformanceCase.manifest().snapshots().contains(kind)) {
                    throw new AssertionError(conformanceCase.name() + ": orphaned expectation " + fileName);
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list conformance case " + conformanceCase.name(), exception);
        }
    }


    /**
     * Freezes the mutable directory tree by iterative post-order traversal.
     *
     * @param root mutable root builder
     * @return immutable root test group
     */
    @NotNull
    private static TestGroup freeze(@NotNull final DirectoryBuilder root) {
        final ArrayDeque<FreezeTask> tasks = new ArrayDeque<>();
        final Map<Path, TestGroup> frozen = new HashMap<>();
        tasks.push(new FreezeTask(root, false));
        while (!tasks.isEmpty()) {
            final FreezeTask task = tasks.pop();
            if (!task.expanded()) {
                tasks.push(new FreezeTask(task.directory(), true));
                for (final DirectoryBuilder child : task.directory().directories.reversed().values()) {
                    tasks.push(new FreezeTask(child, false));
                }
                continue;
            }
            final TreeMap<String, TestNode> children = new TreeMap<>();
            for (final Map.Entry<String, DirectoryBuilder> entry : task.directory().directories.entrySet()) {
                children.put(entry.getKey(), Objects.requireNonNull(frozen.get(entry.getValue().path)));
            }
            children.putAll(task.directory().cases);
            frozen.put(task.directory().path, new TestGroup(task.directory().name, task.directory().path.toUri(),
                    new ArrayList<>(children.values())));
        }
        return Objects.requireNonNull(frozen.get(root.path));
    }

    /**
     * Accumulates directory groups and cases before the immutable tree is built.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DirectoryBuilder {

        /**
         * Display name of the directory node.
         */
        @NotNull
        private final String name;

        /**
         * Concrete directory path used as source URI.
         */
        @NotNull
        private final Path path;

        /**
         * Child directories keyed in lexical order.
         */
        @NotNull
        private final TreeMap<String, DirectoryBuilder> directories = new TreeMap<>();

        /**
         * Direct child cases keyed in lexical order.
         */
        @NotNull
        private final TreeMap<String, TestCase> cases = new TreeMap<>();

        /**
         * Creates one mutable directory node used only during discovery.
         *
         * @param name display name
         * @param path concrete directory path
         */
        private DirectoryBuilder(@NotNull final String name, @NotNull final Path path) {
            this.name = name;
            this.path = path;
        }
    }

    /**
     * Marks whether a directory's children have been frozen during post-order traversal.
     *
     * @param directory mutable directory node
     * @param expanded whether child tasks have already been scheduled
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FreezeTask(@NotNull DirectoryBuilder directory, boolean expanded) {
    }
}
