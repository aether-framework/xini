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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Validates the frozen INI-1 input layout and its separate tree and rendered snapshot roots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Ini1Layout {

    /**
     * Portable case stem used by files and byte-case directories.
     */
    private static final Pattern STEM = Pattern.compile("[a-z0-9][a-z0-9-]*");

    /**
     * INI-1 axes whose golden inputs must load without an error.
     */
    private static final Set<String> OK_AXES = Set.of(
            "comments", "delimiter", "quoting", "global-keys", "duplicate-keys", "empty-sections",
            "section-names", "byte-order-mark", "line-endings", "end-of-file-character", "empty-values",
            "blank-characters", "verbatim-content", "example-file");

    /**
     * INI-1 axes whose golden inputs specify at least one error.
     */
    private static final Set<String> ERR_AXES = Set.of("section-header", "empty-key");

    /**
     * Suffixes of the files of one inert case: its input and its three frozen expectations.
     */
    private static final List<String> INERT_SUFFIXES = List.of(".ini", ".model", ".diagnostics", ".effects");

    /**
     * Files of one edit case directory, every one required.
     */
    private static final List<String> EDIT_FILES = List.of("case.json", "input.ini", "expected.saved");

    /**
     * Prevents instantiation of the layout checker.
     */
    private Ini1Layout() {
    }

    /**
     * Finds every structural, ownership and completeness violation in the three INI-1 roots.
     *
     * @param inputs frozen input, mapping and diagnostic-listing root
     * @param trees ordinary grammar-regression tree root
     * @param rendered ordinary human diagnostic root
     * @return sorted immutable descriptions of every layout violation
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a root cannot be walked
     */
    @NotNull
    @Unmodifiable
    static List<String> violations(@NotNull final Path inputs,
                                   @NotNull final Path trees,
                                   @NotNull final Path rendered) {
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(trees, "trees");
        Objects.requireNonNull(rendered, "rendered");
        final List<String> violations = new ArrayList<>();
        inspectInputs(inputs, violations);
        inspectTrees(inputs, trees, violations);
        inspectRendered(inputs, rendered, violations);
        violations.sort(String::compareTo);
        return List.copyOf(violations);
    }

    /**
     * Counts INI input files below the requested mark path.
     *
     * @param root INI-1 input root to inspect
     * @param mark mark path whose inputs are counted, such as {@code ok} or {@code bytes/ok}
     * @return number of {@code .ini} files below {@code mark}
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if the root cannot be walked
     */
    static int inputCount(@NotNull final Path root, @NotNull final String mark) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(mark, "mark");
        try (Stream<Path> paths = Files.walk(root.resolve(mark))) {
            return (int) paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".ini"))
                    .count();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect INI-1 fixtures " + root, exception);
        }
    }

    /**
     * Inspects frozen golden and byte-case files and then checks required sibling expectations.
     *
     * @param inputs frozen root
     * @param violations accumulator receiving findings
     * @throws UncheckedIOException if the root cannot be walked
     */
    private static void inspectInputs(@NotNull final Path inputs, @NotNull final List<String> violations) {
        try (Stream<Path> paths = Files.walk(inputs)) {
            final List<Path> all = paths.toList();
            for (final Path path : all) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                final String relative = relative(inputs, path);
                if (relative.endsWith(".tree")) {
                    violations.add(relative + ": tree snapshots belong in ini-1-trees");
                } else if (relative.endsWith(".human")) {
                    violations.add(relative + ": rendered snapshots belong in ini-1-human");
                } else if (relative.startsWith("bytes/")) {
                    inspectByteFile(relative, violations);
                } else if (relative.startsWith("inert/")) {
                    inspectInertFile(relative, violations);
                } else if (relative.startsWith("edit/")) {
                    inspectEditFile(relative, violations);
                } else {
                    inspectGoldenFile(relative, violations);
                }
            }
            checkGoldenCompleteness(inputs, all, violations);
            checkByteCompleteness(inputs, all, violations);
            checkInertCompleteness(inputs, all, violations);
            checkEditCompleteness(inputs, all, violations);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect INI-1 fixtures " + inputs, exception);
        }
    }

    /**
     * Validates one regular file of a golden input axis.
     *
     * @param relative slash-separated file path
     * @param violations accumulator receiving findings
     */
    private static void inspectGoldenFile(@NotNull final String relative,
                                          @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 3) {
            violations.add(relative + ": expected <mark>/<axis>/<file>");
            return;
        }
        final Set<String> axes = axes(segments[0], relative, violations);
        if (axes == null) {
            return;
        }
        if (!axes.contains(segments[1])) {
            violations.add(relative + ": unknown axis");
            return;
        }
        final String file = segments[2];
        final String stem = stem(file, List.of(".ini", ".model", ".diagnostics"));
        if (stem == null || !STEM.matcher(stem).matches()) {
            violations.add(relative + ": non-portable case file name");
            return;
        }
        if (segments[0].equals("err") && file.endsWith(".model")) {
            violations.add(relative + ": an error input has no frozen mapping");
        }
    }

    /**
     * Validates one regular file belonging to an exact-byte case directory.
     *
     * @param relative slash-separated file path
     * @param violations accumulator receiving findings
     */
    private static void inspectByteFile(@NotNull final String relative,
                                        @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 5) {
            violations.add(relative + ": expected bytes/<mark>/<axis>/<case>/<file>");
            return;
        }
        final boolean ok = segments[1].equals("ok");
        final boolean error = segments[1].equals("err");
        if (!ok && !error) {
            violations.add(relative + ": unknown mark directory");
            return;
        }
        final String requiredAxis = ok ? "byte-order-mark" : "encoding";
        if (!segments[2].equals(requiredAxis)) {
            violations.add(relative + ": unknown axis");
            return;
        }
        if (!STEM.matcher(segments[3]).matches()) {
            violations.add(relative + ": non-portable case file name");
            return;
        }
        final String file = segments[4];
        if (error && file.equals("expected.model")) {
            violations.add(relative + ": an error input has no frozen mapping");
            return;
        }
        final Set<String> allowed = ok
                ? Set.of("case.json", "input.ini", "expected.model", "expected.diagnostics")
                : Set.of("case.json", "input.ini", "expected.diagnostics");
        if (!allowed.contains(file)) {
            violations.add(relative + ": not a file of a byte case");
        }
    }

    /**
     * Validates one regular file of the inert root, {@code inert/<stem>} with one of the inert suffixes.
     *
     * @param relative slash-separated path below the frozen root
     * @param violations accumulator receiving findings
     */
    private static void inspectInertFile(@NotNull final String relative,
                                         @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 2) {
            violations.add(relative + ": expected inert/<file>");
            return;
        }
        final String stem = stem(segments[1], INERT_SUFFIXES);
        if (stem == null) {
            violations.add(relative + ": not a file of an inert case");
        } else if (!STEM.matcher(stem).matches()) {
            violations.add(relative + ": non-portable case file name");
        }
    }

    /**
     * Validates one regular file of an edit case, {@code edit/<case>/<file>} with a closed file list.
     *
     * @param relative slash-separated path below the frozen root
     * @param violations accumulator receiving findings
     */
    private static void inspectEditFile(@NotNull final String relative,
                                        @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 3) {
            violations.add(relative + ": expected edit/<case>/<file>");
            return;
        }
        if (!STEM.matcher(segments[1]).matches()) {
            violations.add(relative + ": non-portable case file name");
        } else if (!EDIT_FILES.contains(segments[2])) {
            violations.add(relative + ": not a file of an edit case");
        }
    }

    /**
     * Requires the three frozen expectations of every inert input and rejects orphaned expectations.
     *
     * @param inputs frozen root
     * @param all every path below the frozen root
     * @param violations accumulator receiving findings
     */
    private static void checkInertCompleteness(@NotNull final Path inputs,
                                               @NotNull final List<Path> all,
                                               @NotNull final List<String> violations) {
        for (final Path path : all) {
            if (!Files.isRegularFile(path)) {
                continue;
            }
            final String relative = relative(inputs, path);
            final String[] segments = relative.split("/", -1);
            if (segments.length != 2 || !segments[0].equals("inert")) {
                continue;
            }
            final String stem = stem(segments[1], INERT_SUFFIXES);
            if (stem == null || !STEM.matcher(stem).matches()) {
                continue;
            }
            final String base = "inert/" + stem;
            if (relative.endsWith(".ini")) {
                for (final String suffix : List.of(".diagnostics", ".effects", ".model")) {
                    if (!Files.isRegularFile(inputs.resolve(base + suffix))) {
                        violations.add(relative + ": missing frozen expectation " + suffix.substring(1));
                    }
                }
            } else if (!Files.isRegularFile(inputs.resolve(base + ".ini"))) {
                violations.add(relative + ": orphaned frozen expectation");
            }
        }
    }

    /**
     * Requires the manifest, input and saved expectation of every portable edit case directory.
     *
     * @param inputs frozen root
     * @param all every path below the frozen root
     * @param violations accumulator receiving findings
     */
    private static void checkEditCompleteness(@NotNull final Path inputs,
                                              @NotNull final List<Path> all,
                                              @NotNull final List<String> violations) {
        for (final Path path : all) {
            if (!Files.isDirectory(path)) {
                continue;
            }
            final String relative = relative(inputs, path);
            final String[] segments = relative.split("/", -1);
            if (segments.length != 2 || !segments[0].equals("edit") || !STEM.matcher(segments[1]).matches()) {
                continue;
            }
            for (final String file : EDIT_FILES) {
                requireByteFile(inputs, relative, file, violations);
            }
        }
    }

    /**
     * Checks frozen siblings of every golden input and rejects orphaned frozen expectations.
     *
     * @param inputs frozen root
     * @param all all paths visited below the root
     * @param violations accumulator receiving findings
     */
    private static void checkGoldenCompleteness(@NotNull final Path inputs,
                                                @NotNull final List<Path> all,
                                                @NotNull final List<String> violations) {
        for (final Path path : all) {
            if (!Files.isRegularFile(path)) {
                continue;
            }
            final String relative = relative(inputs, path);
            if (relative.startsWith("bytes/") || relative.startsWith("inert/") || relative.startsWith("edit/")) {
                continue;
            }
            if (relative.endsWith(".model") || relative.endsWith(".diagnostics")) {
                final int dot = relative.lastIndexOf('.');
                if (!Files.isRegularFile(inputs.resolve(relative.substring(0, dot) + ".ini"))) {
                    violations.add(relative + ": orphaned frozen expectation");
                }
            }
            if (!isValidGoldenInput(relative)) {
                continue;
            }
            final String stem = relative.substring(0, relative.length() - ".ini".length());
            if (relative.startsWith("ok/") && !Files.isRegularFile(inputs.resolve(stem + ".model"))) {
                violations.add(relative + ": missing frozen expectation model");
            }
            if ((relative.startsWith("ok/") || relative.startsWith("err/"))
                    && !Files.isRegularFile(inputs.resolve(stem + ".diagnostics"))) {
                violations.add(relative + ": missing frozen expectation diagnostics");
            }
        }
    }

    /**
     * Checks the required manifest, root and frozen expectations of every byte-case directory.
     *
     * @param inputs frozen root
     * @param all all paths visited below the root
     * @param violations accumulator receiving findings
     */
    private static void checkByteCompleteness(@NotNull final Path inputs,
                                              @NotNull final List<Path> all,
                                              @NotNull final List<String> violations) {
        for (final Path path : all) {
            if (!Files.isDirectory(path)) {
                continue;
            }
            final String relative = relative(inputs, path);
            final String[] segments = relative.split("/", -1);
            if (segments.length != 4 || !segments[0].equals("bytes")
                    || (!segments[1].equals("ok") && !segments[1].equals("err"))
                    || !segments[2].equals(segments[1].equals("ok") ? "byte-order-mark" : "encoding")
                    || !STEM.matcher(segments[3]).matches()) {
                continue;
            }
            requireByteFile(inputs, relative, "case.json", violations);
            requireByteFile(inputs, relative, "input.ini", violations);
            if (segments[1].equals("ok")) {
                requireByteFile(inputs, relative, "expected.model", violations);
            }
            requireByteFile(inputs, relative, "expected.diagnostics", violations);
        }
    }

    /**
     * Records one absent required file of a byte case.
     *
     * @param inputs frozen root
     * @param casePath slash-separated case directory
     * @param file required direct file name
     * @param violations accumulator receiving findings
     */
    private static void requireByteFile(@NotNull final Path inputs,
                                        @NotNull final String casePath,
                                        @NotNull final String file,
                                        @NotNull final List<String> violations) {
        if (!Files.isRegularFile(inputs.resolve(casePath).resolve(file))) {
            violations.add(casePath + ": missing frozen expectation " + file);
        }
    }

    /**
     * Inspects tree snapshots and verifies that each mirrors one golden input.
     *
     * @param inputs frozen input root
     * @param trees tree-snapshot root
     * @param violations accumulator receiving findings
     * @throws UncheckedIOException if the tree root cannot be walked
     */
    private static void inspectTrees(@NotNull final Path inputs,
                                     @NotNull final Path trees,
                                     @NotNull final List<String> violations) {
        try (Stream<Path> paths = Files.walk(trees)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                final String relative = relative(trees, path);
                if (inspectSnapshotPath(relative, ".tree", violations)) {
                    final String input = relative.substring(0, relative.length() - ".tree".length()) + ".ini";
                    if (!Files.isRegularFile(inputs.resolve(input))) {
                        violations.add(relative + ": orphaned tree expectation");
                    }
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect INI-1 tree snapshots " + trees, exception);
        }
    }

    /**
     * Inspects human snapshots and verifies that each mirrors a golden input or byte case.
     *
     * @param inputs frozen input root
     * @param rendered rendered-snapshot root
     * @param violations accumulator receiving findings
     * @throws UncheckedIOException if the rendered root cannot be walked
     */
    private static void inspectRendered(@NotNull final Path inputs,
                                        @NotNull final Path rendered,
                                        @NotNull final List<String> violations) {
        try (Stream<Path> paths = Files.walk(rendered)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                final String relative = relative(rendered, path);
                if (relative.startsWith("bytes/")) {
                    inspectRenderedByte(inputs, relative, violations);
                } else if (inspectSnapshotPath(relative, ".human", violations)) {
                    final String input = relative.substring(0, relative.length() - ".human".length()) + ".ini";
                    if (!Files.isRegularFile(inputs.resolve(input))) {
                        violations.add(relative + ": orphaned rendered snapshot");
                    }
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect INI-1 rendered snapshots " + rendered, exception);
        }
    }

    /**
     * Validates one rendered byte-case path and its manifest sibling.
     *
     * @param inputs frozen input root
     * @param relative slash-separated rendered path
     * @param violations accumulator receiving findings
     */
    private static void inspectRenderedByte(@NotNull final Path inputs,
                                            @NotNull final String relative,
                                            @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 4) {
            violations.add(relative + ": expected bytes/<mark>/<axis>/<case>.human");
            return;
        }
        final boolean ok = segments[1].equals("ok");
        final boolean error = segments[1].equals("err");
        if (!ok && !error) {
            violations.add(relative + ": unknown mark directory");
            return;
        }
        if (!segments[2].equals(ok ? "byte-order-mark" : "encoding")) {
            violations.add(relative + ": unknown axis");
            return;
        }
        final String caseName = stem(segments[3], List.of(".human"));
        if (caseName == null || !STEM.matcher(caseName).matches()) {
            violations.add(relative + ": non-portable case file name");
            return;
        }
        final Path manifest = inputs.resolve("bytes").resolve(segments[1]).resolve(segments[2])
                .resolve(caseName).resolve("case.json");
        if (!Files.isRegularFile(manifest)) {
            violations.add(relative + ": orphaned rendered snapshot");
        }
    }

    /**
     * Validates a three-segment golden snapshot path.
     *
     * @param relative slash-separated snapshot path
     * @param suffix required suffix
     * @param violations accumulator receiving findings
     * @return {@code true} when the path is structurally valid
     */
    private static boolean inspectSnapshotPath(@NotNull final String relative,
                                               @NotNull final String suffix,
                                               @NotNull final List<String> violations) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 3) {
            violations.add(relative + ": expected <mark>/<axis>/<file>");
            return false;
        }
        final Set<String> axes = axes(segments[0], relative, violations);
        if (axes == null) {
            return false;
        }
        if (!axes.contains(segments[1])) {
            violations.add(relative + ": unknown axis");
            return false;
        }
        final String caseStem = stem(segments[2], List.of(suffix));
        if (caseStem == null || !STEM.matcher(caseStem).matches()) {
            violations.add(relative + ": non-portable case file name");
            return false;
        }
        return true;
    }

    /**
     * Reports whether a path is a structurally valid golden INI input.
     *
     * @param relative slash-separated path
     * @return whether the path has a known mark and axis and a portable {@code .ini} name
     */
    private static boolean isValidGoldenInput(@NotNull final String relative) {
        final String[] segments = relative.split("/", -1);
        if (segments.length != 3) {
            return false;
        }
        final Set<String> allowedAxes;
        if (segments[0].equals("ok")) {
            allowedAxes = OK_AXES;
        } else if (segments[0].equals("err")) {
            allowedAxes = ERR_AXES;
        } else {
            return false;
        }
        final String caseStem = stem(segments[2], List.of(".ini"));
        return allowedAxes.contains(segments[1]) && caseStem != null && STEM.matcher(caseStem).matches();
    }

    /**
     * Selects the legal golden axis set for one mark or records an unknown mark.
     *
     * @param mark proposed mark directory
     * @param relative fixture path used in the finding
     * @param violations accumulator receiving findings
     * @return legal axes, or {@code null} when the mark is unknown
     */
    @Nullable
    private static Set<String> axes(@NotNull final String mark,
                                    @NotNull final String relative,
                                    @NotNull final List<String> violations) {
        if (mark.equals("ok")) {
            return OK_AXES;
        }
        if (mark.equals("err")) {
            return ERR_AXES;
        }
        violations.add(relative + ": unknown mark directory");
        return null;
    }

    /**
     * Removes the first matching allowed suffix from a portable file name.
     *
     * @param file direct file name
     * @param suffixes allowed suffixes
     * @return stem, or {@code null} when no suffix matches
     */
    @Nullable
    private static String stem(@NotNull final String file, @NotNull final List<String> suffixes) {
        for (final String suffix : suffixes) {
            if (file.endsWith(suffix)) {
                return file.substring(0, file.length() - suffix.length());
            }
        }
        return null;
    }

    /**
     * Converts a path below a fixture root to the platform-independent message form.
     *
     * @param root fixture root
     * @param path fixture path below the root
     * @return slash-separated relative path
     */
    @NotNull
    private static String relative(@NotNull final Path root, @NotNull final Path path) {
        return root.relativize(path).toString().replace(java.io.File.separatorChar, '/');
    }
}
