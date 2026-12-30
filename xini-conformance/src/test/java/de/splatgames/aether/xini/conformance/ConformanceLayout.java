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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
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
 * Defines the stable resource layout shared by conformance group runners.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConformanceLayout {

    /**
     * Resource root relative to the current Maven module.
     */
    static final Path ROOT = Path.of("src/test/resources/conformance");

    /**
     * Fixed manifest name of a directory-form case.
     */
    static final String MANIFEST = "case.json";

    /**
     * Prefix of expectation files in a directory-form case.
     */
    static final String EXPECTED_PREFIX = "expected.";

    /**
     * Suffix of every line-oriented corpus file.
     */
    static final String CORPUS_SUFFIX = ".corpus";

    /**
     * Sibling root holding grammar-regression tree snapshots for INI-1 inputs.
     */
    static final String INI_1_TREES = "ini-1-trees";

    /**
     * Sibling root holding human-readable diagnostic snapshots for INI-1 inputs.
     */
    static final String INI_1_HUMAN = "ini-1-human";

    /**
     * Recognizes the manifest name without depending on file-system case sensitivity.
     *
     * @param fileName candidate direct file name
     * @return {@code true} when the name is the fixed manifest name ignoring ASCII case
     * @throws NullPointerException if {@code fileName} is {@code null}
     */
    static boolean isManifestName(@NotNull final String fileName) {
        Objects.requireNonNull(fileName, "fileName");
        return fileName.equalsIgnoreCase(MANIFEST);
    }

    /**
     * Recognizes an expectation-file name without depending on file-system case sensitivity.
     *
     * @param fileName candidate direct file name
     * @return {@code true} when the name begins with the fixed expectation prefix ignoring ASCII case
     * @throws NullPointerException if {@code fileName} is {@code null}
     */
    static boolean isExpectationName(@NotNull final String fileName) {
        Objects.requireNonNull(fileName, "fileName");
        return fileName.length() >= EXPECTED_PREFIX.length()
                && fileName.regionMatches(true, 0, EXPECTED_PREFIX, 0, EXPECTED_PREFIX.length());
    }

    /**
     * Shape of a byte kind: {@code saved}, {@code saved-} followed by a portable lower-case stem, {@code formatted} or
     * {@code migrated}.
     */
    private static final Pattern BYTE_KIND = Pattern.compile("saved(-[a-z0-9-]+)?|formatted|migrated");

    /**
     * Recognizes a snapshot kind whose expectation is compared as raw bytes.
     *
     * <p>A byte kind names the exact bytes a save, the formatter or a migration writes. It never passes through the
     * golden-file comparison, which appends a final line feed and folds CRLF and would therefore hide the very
     * differences the kind exists to find.
     *
     * @param kind snapshot kind from a manifest
     * @return {@code true} for {@code saved}, {@code saved-<stem>} with a stem of {@code [a-z0-9-]+}, {@code formatted}
     * and {@code migrated}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    static boolean isByteKind(@NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        return BYTE_KIND.matcher(kind).matches();
    }

    /**
     * Top-level conformance groups in their stable presentation order.
     */
    static final @Unmodifiable List<String> GROUPS = List.of(
            "ini-1", "profile-windows", "profile-configparser", "profile-matrix", "level", "migrate", "core",
            "header", "include", "safety", "named", "override", "preprocess", "script", "prelude", "security",
            "limits", "diagnostics", "save", "export", "tooling", "lifecycle");

    /**
     * Groups that currently have an executable runner.
     */
    static final @Unmodifiable Set<String> RUNNABLE = Set.of(
            "ini-1", "profile-windows", "profile-configparser", "profile-matrix", "level", "migrate", "core", "header",
            "include", "safety", "named", "override", "preprocess", "script", "prelude", "security", "limits",
            "diagnostics", "save", "export", "tooling", "lifecycle");

    /**
     * Prevents instantiation of the resource-layout utility.
     */
    private ConformanceLayout() {
    }

    /**
     * Resolves a known group below the resource root without accessing the file system.
     *
     * @param name stable top-level group name
     * @return relative path of the group
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a known group
     */
    @NotNull
    @Contract(pure = true)
    static Path group(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (!GROUPS.contains(name)) {
            throw new IllegalArgumentException("unknown conformance group: " + name);
        }
        return ROOT.resolve(name);
    }

    /**
     * Returns the relative root of INI-1 tree snapshots without accessing the file system.
     *
     * @return tree-snapshot root with paths mirroring {@code ini-1}
     */
    @NotNull
    @Contract(pure = true)
    static Path ini1Trees() {
        return ROOT.resolve(INI_1_TREES);
    }

    /**
     * Returns the relative root of INI-1 human diagnostic snapshots without accessing the file system.
     *
     * @return rendered-snapshot root with paths mirroring {@code ini-1}
     */
    @NotNull
    @Contract(pure = true)
    static Path ini1Human() {
        return ROOT.resolve(INI_1_HUMAN);
    }

    /**
     * Resolves the resource root against Maven's base directory or the process working directory.
     *
     * @return absolute normalized resource-root path
     */
    @NotNull
    @Contract(pure = true)
    static Path resolved() {
        final String base = System.getProperty("basedir", System.getProperty("user.dir"));
        return Path.of(base).resolve(ROOT).toAbsolutePath().normalize();
    }

    /**
     * Finds unknown groups, unowned fixture files and populated groups without a runner.
     *
     * <p>The {@value #INI_1_TREES} and {@value #INI_1_HUMAN} siblings are snapshot roots rather than runnable groups;
     * their contents are validated by {@link Ini1Layout}.
     *
     * @param root conformance resource root to inspect
     * @param runnable known groups with an executable runner
     * @return sorted immutable one-line findings
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a directory cannot be listed
     */
    @NotNull
    static @Unmodifiable List<String> violations(@NotNull final Path root,
                                                  @NotNull final Set<String> runnable) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(runnable, "runnable");
        if (!Files.exists(root)) {
            return List.of("conformance root is missing: " + root);
        }
        final List<String> findings = new ArrayList<>();
        try (Stream<Path> children = Files.list(root)) {
            for (final Path child : children.toList()) {
                final String name = child.getFileName().toString();
                if (Files.isDirectory(child)) {
                    if (name.equals(INI_1_TREES) || name.equals(INI_1_HUMAN)) {
                        continue;
                    }
                    if (!GROUPS.contains(name)) {
                        findings.add(name + ": not a conformance group");
                    } else if (!runnable.contains(name) && containsRegularFile(child)) {
                        findings.add(name + ": group has no runner");
                    }
                } else if (Files.isRegularFile(child) && !name.equals("README.md")) {
                    findings.add(name + ": unexpected file at the corpus root");
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read conformance root " + root, exception);
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Reports whether a group contains at least one regular fixture file.
     *
     * @param group group directory
     * @return {@code true} when a regular file is encountered
     * @throws UncheckedIOException if the group cannot be walked
     */
    private static boolean containsRegularFile(@NotNull final Path group) {
        try (Stream<Path> paths = Files.walk(group)) {
            return paths.anyMatch(Files::isRegularFile);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read conformance group " + group, exception);
        }
    }
}
