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

import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Checks inputs that are read under every loader profile, and the layout of the corpora of the single profiles.
 *
 * <p>A matrix input lies at {@code <axis>/<stem>.ini}. Beside it lie one {@code <stem>.diagnostics-<profile>} per
 * profile and one {@code <stem>.model-<profile>} for every profile whose listing contains no error. An input belongs
 * into the matrix only when the profiles read it differently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProfileMatrix {

    /**
     * Portable form of an axis directory and of a case stem.
     */
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]*");

    /**
     * Only file below a corpus root that is no part of a case.
     */
    private static final String README = "README.md";

    /**
     * Directory of the exact-byte cases of one profile, which have the directory form.
     */
    private static final String BYTES = "bytes/";

    /**
     * Extension of an input without its dot.
     */
    private static final String INPUT = "ini";

    /**
     * Prevents instantiation of the matrix utility.
     */
    private ProfileMatrix() {
    }

    /**
     * Returns the last part of the expectation-file names of one profile.
     *
     * <p>It differs from {@link XiniProfile#id()} for the reference profile only, which is written without its hyphen.
     *
     * @param profile loader profile
     * @return {@code ini1}, {@code windows} or {@code configparser}
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String suffix(@NotNull final XiniProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return switch (profile) {
            case INI_1 -> "ini1";
            case WINDOWS -> "windows";
            case CONFIGPARSER -> "configparser";
        };
    }

    /**
     * Finds misplaced, missing and orphaned files of a matrix root.
     *
     * @param root directory holding the axis directories
     * @return sorted immutable one-line findings
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the root cannot be walked or a listing cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> violations(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final Set<String> files = files(root);
        final Set<String> kinds = new HashSet<>(Set.of(INPUT));
        for (final XiniProfile profile : XiniProfile.values()) {
            kinds.add(diagnosticsKind(profile));
            kinds.add(modelKind(profile));
        }
        final List<String> findings = new ArrayList<>();
        for (final String input : inputs(files, 2, kinds, findings)) {
            for (final XiniProfile profile : XiniProfile.values()) {
                final String diagnostics = input + "." + diagnosticsKind(profile);
                if (files.contains(diagnostics)) {
                    final boolean expectErrors = listsError(root.resolve(diagnostics));
                    requireModel(files, input, modelKind(profile), !expectErrors, findings);
                } else {
                    findings.add(input + ".ini: missing expectation " + diagnosticsKind(profile));
                }
            }
        }
        return sorted(findings);
    }

    /**
     * Finds misplaced, missing and orphaned files of the corpus of one profile.
     *
     * <p>An input lies at {@code <mark>/<axis>/<stem>.ini} where the mark is {@code ok} or {@code err}. Every input has
     * a tree and a diagnostic listing beside it, and an input below {@code ok} also has a mapping. A directory
     * {@code bytes/<mark>/<axis>/<case>} holds a case with a manifest. The two lists that describe frozen and
     * provisional files may lie at the root.
     *
     * @param root directory holding the two mark directories
     * @return sorted immutable one-line findings
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    @Unmodifiable
    static List<String> groupViolations(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final Set<String> kinds = Set.of(
                INPUT, GoldenGroups.TREE, ModelSnapshots.MODEL, ModelSnapshots.DIAGNOSTICS);
        final List<String> findings = new ArrayList<>();
        final Set<String> files = new HashSet<>();
        final Set<String> all = files(root);
        for (final String file : all) {
            if (file.startsWith(BYTES)) {
                requireByteCase(all, file, findings);
            } else if (!file.equals(FrozenListing.DIGESTS) && !file.equals(FrozenListing.PROVISIONAL)) {
                files.add(file);
            }
        }
        for (final String input : inputs(files, 3, kinds, findings)) {
            final boolean ok = input.startsWith("ok/");
            if (!ok && !input.startsWith("err/")) {
                findings.add(input + ".ini: unknown mark directory");
                continue;
            }
            for (final String kind : List.of(GoldenGroups.TREE, ModelSnapshots.DIAGNOSTICS)) {
                if (!files.contains(input + "." + kind)) {
                    findings.add(input + ".ini: missing expectation " + kind);
                }
            }
            requireModel(files, input, ModelSnapshots.MODEL, ok, findings);
        }
        return sorted(findings);
    }

    /**
     * Loads one matrix input under every profile and compares each result with the files beside the input.
     *
     * <p>Every profile is checked even when an earlier one fails, so one run shows the complete row. The committed
     * diagnostic listing decides whether a profile has to report an error.
     *
     * @param input matrix input
     * @return immutable findings in profile order, followed by the finding that no profile reads the input differently
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws UncheckedIOException if the input or a listing cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> check(@NotNull final Path input) {
        Objects.requireNonNull(input, "input");
        final String file = input.getFileName().toString();
        final String stem = file.substring(0, file.length() - (INPUT.length() + 1));
        final byte[] bytes;
        try {
            bytes = Files.readAllBytes(input);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read matrix input " + input, exception);
        }
        final List<String> findings = new ArrayList<>();
        final Set<String> results = new HashSet<>();
        for (final XiniProfile profile : XiniProfile.values()) {
            final String name = stem + " under " + profile.id();
            final Path diagnostics = input.resolveSibling(stem + "." + diagnosticsKind(profile));
            final boolean expectErrors = Files.isRegularFile(diagnostics) && listsError(diagnostics);
            final IniLoad load = IniModel.load(bytes, options -> options.withProfile(profile));
            final String mapping = ModelSnapshots.mapping(load);
            final String listing = ModelSnapshots.diagnostics(load);
            results.add(mapping + listing);
            collect(findings, name, () -> ModelChecks.all(name, bytes, profile, expectErrors));
            collect(findings, name, () -> FrozenExpectations.assertMatches(diagnostics, listing));
            if (!expectErrors) {
                collect(findings, name, () -> FrozenExpectations.assertMatches(
                        input.resolveSibling(stem + "." + modelKind(profile)), mapping));
            }
        }
        if (results.size() == 1) {
            findings.add(stem + ": every profile reads the input alike");
        }
        return List.copyOf(findings);
    }

    /**
     * Returns the kind of the diagnostic listing of one profile.
     *
     * @param profile loader profile
     * @return file extension without its dot
     */
    @NotNull
    private static String diagnosticsKind(@NotNull final XiniProfile profile) {
        return ModelSnapshots.DIAGNOSTICS + "-" + suffix(profile);
    }

    /**
     * Returns the kind of the mapping of one profile.
     *
     * @param profile loader profile
     * @return file extension without its dot
     */
    @NotNull
    private static String modelKind(@NotNull final XiniProfile profile) {
        return ModelSnapshots.MODEL + "-" + suffix(profile);
    }

    /**
     * Records the message of a failed check and lets the next one run.
     *
     * @param findings accumulator receiving the message
     * @param name case and profile that begin the finding
     * @param check check to run
     */
    private static void collect(@NotNull final List<String> findings,
                                @NotNull final String name,
                                @NotNull final Runnable check) {
        try {
            check.run();
        } catch (final AssertionError failure) {
            final String message = String.valueOf(failure.getMessage());
            findings.add(message.startsWith(name + ": ") ? message : name + ": " + message);
        }
    }

    /**
     * Reports whether a committed diagnostic listing contains an error.
     *
     * @param listing existing diagnostic listing
     * @return {@code true} when a line has the severity {@code error}
     * @throws UncheckedIOException if the listing cannot be read
     */
    private static boolean listsError(@NotNull final Path listing) {
        try {
            return Files.readString(listing, StandardCharsets.UTF_8).lines()
                    .anyMatch(line -> line.startsWith("error "));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read expectation " + listing, exception);
        }
    }

    /**
     * Lists every regular file below a root except its README.
     *
     * @param root corpus root
     * @return slash-separated relative paths
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    @Unmodifiable
    private static Set<String> files(@NotNull final Path root) {
        final Set<String> files = new HashSet<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                final String relative = root.relativize(path).toString().replace('\\', '/');
                if (!relative.equals(README)) {
                    files.add(relative);
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot inspect profile corpus " + root, exception);
        }
        return Set.copyOf(files);
    }

    /**
     * Validates every path and selects the inputs, reporting a corpus without any.
     *
     * @param files relative paths of the corpus
     * @param depth required number of path segments
     * @param kinds permitted file extensions without their dot
     * @param findings accumulator receiving the path violations and the orphaned expectations
     * @return relative input paths without their extension
     */
    @NotNull
    @Unmodifiable
    private static List<String> inputs(@NotNull final Set<String> files,
                                       final int depth,
                                       @NotNull final Set<String> kinds,
                                       @NotNull final List<String> findings) {
        final List<String> inputs = new ArrayList<>();
        for (final String file : files) {
            final String[] segments = file.split("/", -1);
            if (segments.length != depth) {
                findings.add(file + ": expected " + depth + " path segments");
                continue;
            }
            final String last = segments[depth - 1];
            final int dot = last.indexOf('.');
            if (dot < 0 || !NAME.matcher(last.substring(0, dot)).matches()
                    || !NAME.matcher(segments[depth - 2]).matches()) {
                findings.add(file + ": non-portable case file name");
                continue;
            }
            final String kind = last.substring(dot + 1);
            final String stem = file.substring(0, file.length() - kind.length() - 1);
            if (!kinds.contains(kind)) {
                findings.add(file + ": unknown kind of file");
            } else if (kind.equals(INPUT)) {
                inputs.add(stem);
            } else if (!files.contains(stem + "." + INPUT)) {
                findings.add(file + ": orphaned expectation");
            }
        }
        if (inputs.isEmpty()) {
            findings.add("the corpus has no input");
        }
        return List.copyOf(inputs);
    }

    /**
     * Requires a mapping beside an input without an error and none beside an input with one.
     *
     * @param files relative paths of the corpus
     * @param input relative input path without its extension
     * @param kind file extension of the mapping without its dot
     * @param expected whether the input has a mapping
     * @param findings accumulator receiving the violation
     */
    private static void requireModel(@NotNull final Set<String> files,
                                     @NotNull final String input,
                                     @NotNull final String kind,
                                     final boolean expected,
                                     @NotNull final List<String> findings) {
        final boolean present = files.contains(input + "." + kind);
        if (expected && !present) {
            findings.add(input + ".ini: missing expectation " + kind);
        } else if (!expected && present) {
            findings.add(input + "." + kind + ": an input with an error has no mapping");
        }
    }

    /**
     * Requires a file of the exact-byte cases to lie in a directory with a manifest.
     *
     * @param files relative paths of the corpus
     * @param file relative path below the directory of the byte cases
     * @param findings accumulator receiving the violation
     */
    private static void requireByteCase(@NotNull final Set<String> files,
                                        @NotNull final String file,
                                        @NotNull final List<String> findings) {
        final String directory = file.substring(0, file.lastIndexOf('/') + 1);
        final String[] segments = file.split("/", -1);
        if (segments.length != 5 || !segments[1].equals("ok") && !segments[1].equals("err")) {
            findings.add(file + ": expected bytes/<mark>/<axis>/<case>/<file>");
        } else if (!files.contains(directory + ConformanceLayout.MANIFEST)) {
            findings.add(file + ": byte case without a manifest");
        }
    }

    /**
     * Orders findings independently of the directory walk.
     *
     * @param findings unordered findings
     * @return sorted immutable copy
     */
    @NotNull
    @Unmodifiable
    private static List<String> sorted(@NotNull final List<String> findings) {
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }
}
