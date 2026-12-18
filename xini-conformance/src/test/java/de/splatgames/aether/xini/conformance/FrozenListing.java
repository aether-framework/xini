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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Checks the two lists that describe the corpus of the Windows profile: its frozen files and its provisional cases.
 *
 * <p>The frozen list pins the content of every input, mapping and diagnostic listing. It catches what a comparison
 * with the loader cannot see: an expectation that changes together with the code. A case that disappears together with
 * its lines leaves the frozen list consistent, so the names of the cases are compared with a list that the caller
 * keeps. Both lists are written by hand and no test run changes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrozenListing {

    /**
     * Name of the frozen list in the directory of the Windows group, in the format of {@code sha256sum}.
     */
    static final String DIGESTS = "frozen.sha256";

    /**
     * Name of the list of provisional cases in the directory of the Windows group.
     */
    static final String PROVISIONAL = "provisional.tsv";

    /**
     * Group that holds both lists and the cases of the Windows profile alone.
     */
    private static final String WINDOWS = "profile-windows";

    /**
     * Group whose inputs are read by every profile.
     */
    private static final String MATRIX = "profile-matrix";

    /**
     * One line of the frozen list: a lower-case digest, two blanks and a path relative to the resource root.
     */
    private static final Pattern DIGEST_LINE = Pattern.compile("([0-9a-f]{64}) {2}([a-z0-9./-]+)");

    /**
     * One row of the provisional list: a case, the position of its characters and the characters.
     */
    private static final Pattern PROVISIONAL_ROW = Pattern.compile(
            "([a-z0-9/-]+)\\t[^\\t]+\\tU\\+[0-9A-F]{4,6}(?:(?: |\\.\\.)U\\+[0-9A-F]{4,6})*");

    /**
     * A case that the README names by its path from the resource root, which it does for provisional cases only.
     */
    private static final Pattern README_CASE = Pattern.compile("`(profile-(?:windows|matrix)/[a-z0-9/-]+)`");

    /**
     * Prevents instantiation of the list checker.
     */
    private FrozenListing() {
    }

    /**
     * Finds frozen files that are changed, removed or not listed.
     *
     * @param root conformance resource root
     * @return immutable findings ordered by line for malformed rows and then by file name
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the list or a corpus file cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> violations(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final List<String> findings = new ArrayList<>();
        final Map<String, String> listed = new TreeMap<>();
        for (final String line : lines(root.resolve(WINDOWS).resolve(DIGESTS))) {
            final Matcher matcher = DIGEST_LINE.matcher(line);
            if (!matcher.matches()) {
                findings.add(DIGESTS + ": malformed line: " + line);
            } else if (listed.put(matcher.group(2), matcher.group(1)) != null) {
                findings.add(matcher.group(2) + ": listed twice in " + DIGESTS);
            }
        }
        final TreeSet<String> names = new TreeSet<>(listed.keySet());
        final List<String> present = frozenFiles(root);
        names.addAll(present);
        for (final String name : names) {
            final String expected = listed.get(name);
            if (!present.contains(name)) {
                findings.add(name + ": frozen file is missing");
                continue;
            }
            final String actual = digest(root.resolve(name));
            if (expected == null) {
                findings.add(name + ": not frozen yet; append this line to " + DIGESTS + ": " + actual + "  " + name);
            } else if (!expected.equals(actual)) {
                findings.add(name + ": frozen file is changed");
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Finds frozen cases that no longer exist.
     *
     * <p>A case exists when it has an input, either {@code <case>.ini} or, for exact bytes, {@code <case>/input.ini}.
     * Cases that are present but not named are no finding.
     *
     * @param root conformance resource root
     * @param cases slash-separated case names relative to the root
     * @return immutable findings in the order of {@code cases}
     * @throws NullPointerException if an argument or a name is {@code null}
     */
    @NotNull
    @Unmodifiable
    static List<String> missingCases(@NotNull final Path root, @NotNull final List<String> cases) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cases, "cases");
        return cases.stream()
                .filter(name -> !hasInput(root, name))
                .map(name -> name + ": frozen case is missing")
                .toList();
    }

    /**
     * Tells whether a case has an input in one of its two forms.
     *
     * @param root conformance resource root
     * @param name slash-separated case name relative to the root
     * @return whether {@code <name>.ini} or {@code <name>/input.ini} is a file
     */
    private static boolean hasInput(@NotNull final Path root, @NotNull final String name) {
        return Files.isRegularFile(root.resolve(name + ".ini"))
                || Files.isRegularFile(root.resolve(name).resolve("input.ini"));
    }

    /**
     * Finds differences between the provisional list, the README of the group and the cases.
     *
     * <p>A row that is malformed, names no case or is not explained in the README is a finding. So is a case that the
     * README names by its whole path and that has no row: the README writes whole paths for provisional cases only.
     *
     * @param root conformance resource root
     * @return immutable findings in row order, then the cases without a row ordered by name
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the list or the README cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> provisionalViolations(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final Path group = root.resolve(WINDOWS);
        final String readme = String.join("\n", lines(group.resolve("README.md")));
        final List<String> findings = new ArrayList<>();
        final TreeSet<String> listed = new TreeSet<>();
        for (final String line : lines(group.resolve(PROVISIONAL))) {
            if (line.startsWith("#")) {
                continue;
            }
            final Matcher matcher = PROVISIONAL_ROW.matcher(line);
            if (!matcher.matches()) {
                findings.add(PROVISIONAL + ": malformed row: " + line);
                continue;
            }
            final String name = matcher.group(1);
            listed.add(name);
            if (!hasInput(root, name)) {
                findings.add(name + ": provisional case has no input");
            }
            if (!readme.contains('`' + name + '`')) {
                findings.add(name + ": provisional case is not named in the README");
            }
        }
        README_CASE.matcher(readme).results()
                .map(result -> result.group(1))
                .filter(name -> !listed.contains(name))
                .distinct()
                .sorted()
                .forEach(name -> findings.add(name + ": named in the README but not listed in " + PROVISIONAL));
        return List.copyOf(findings);
    }

    /**
     * Lists the inputs and the model-level expectations of the Windows profile.
     *
     * <p>Trees are ordinary expectations of the grammar and stay out, as do the files that describe the group.
     *
     * @param root conformance resource root
     * @return slash-separated paths relative to the root
     * @throws UncheckedIOException if a group cannot be walked
     */
    @NotNull
    @Unmodifiable
    private static List<String> frozenFiles(@NotNull final Path root) {
        final List<String> files = new ArrayList<>();
        for (final String group : List.of(WINDOWS, MATRIX)) {
            try (Stream<Path> paths = Files.walk(root.resolve(group))) {
                for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                    final String name = root.relativize(path).toString().replace('\\', '/');
                    final boolean frozen = group.equals(WINDOWS)
                            ? name.indexOf('/') != name.lastIndexOf('/') && !name.endsWith("." + GoldenGroups.TREE)
                            : name.endsWith(".ini") || name.endsWith("-windows");
                    if (frozen) {
                        files.add(name);
                    }
                }
            } catch (final IOException exception) {
                throw new UncheckedIOException("cannot inspect frozen group " + group, exception);
            }
        }
        return List.copyOf(files);
    }

    /**
     * Reads the lines of one list.
     *
     * @param file list to read
     * @return lines without their terminators
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    @Unmodifiable
    private static List<String> lines(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).lines().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Computes the digest of one corpus file.
     *
     * @param file existing file
     * @return lower-case hexadecimal SHA-256 digest
     * @throws UncheckedIOException if the file cannot be read
     * @throws IllegalStateException if the platform has no SHA-256
     */
    @NotNull
    private static String digest(@NotNull final Path file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read frozen file " + file, exception);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
