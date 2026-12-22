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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Validates ownership, snapshot kinds and mandatory marks below the core conformance root.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreLayout {

    /**
     * Group of the differential corpus that reads each literal in the value layer and in a script; the only group of
     * the kind {@code shared}.
     */
    static final String SHARED_GROUP = "shared-literals";

    /**
     * Core groups owned by the runner in stable presentation order.
     */
    static final @Unmodifiable List<String> GROUPS = List.of(
            "lexical", "literals", "strings", "composites", "inference", "declared", "lattice", "lenient",
            "paths", "names", "reserved", "modifiers/syntax", "modifiers/matrix", "modifiers/sections",
            "quantity/declaration", "quantity/literals", "docs", SHARED_GROUP);

    /**
     * Core groups that contain directory-form cases and no corpora.
     */
    static final @Unmodifiable List<String> DIRECTORY_GROUPS = List.of(
            "modifiers/files", "modifiers/runtime", "quantity/modes-and-files", "quantity/roundtrip", "docs/includes");

    /**
     * Snapshot kinds accepted in a core corpus file name.
     */
    private static final @Unmodifiable Set<String> KINDS = Set.of(
            CoreSnapshots.ENTRIES, CoreSnapshots.VALUES, CoreSnapshots.ACCESS,
            CoreSnapshots.DIAGNOSTICS, CoreSnapshots.INI, SharedLiterals.SHARED);

    /**
     * Maximum regular files inspected by one layout pass.
     */
    private static final int MAX_FILES = 100_000;

    /**
     * Recognises one condition modifier in the modifier region before an entry delimiter.
     */
    private static final Pattern CONDITION_MODIFIER = Pattern.compile("(?<!\\S)(?:override|required)(?!\\S)");

    /**
     * Prevents instantiation of the core-layout utility.
     */
    private CoreLayout() {
    }

    /**
     * Finds files outside an owned group, unknown kinds, orphan files and corpus cases without marks.
     *
     * @param coreRoot core conformance root to inspect
     * @return sorted immutable one-line findings
     * @throws NullPointerException if {@code coreRoot} is {@code null}
     * @throws IllegalStateException if more than 100,000 regular files are present
     * @throws UncheckedIOException if the root cannot be walked or a corpus cannot be read
     */
    @NotNull
    static @Unmodifiable List<String> violations(@NotNull final Path coreRoot) {
        Objects.requireNonNull(coreRoot, "coreRoot");
        if (!Files.exists(coreRoot)) {
            return List.of("core root is missing: " + coreRoot);
        }
        final List<Path> files = regularFiles(coreRoot);
        final List<Path> caseDirectories = files.stream()
                .filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                .map(Path::getParent)
                .sorted(Comparator.comparing(Path::toString))
                .toList();
        final List<String> findings = new ArrayList<>();
        for (final Path file : files) {
            final String relative = relative(coreRoot, file);
            final String group = groupOf(relative);
            if (group == null) {
                final String first = relative.contains("/") ? relative.substring(0, relative.indexOf('/')) : relative;
                if (relative.contains("/")) {
                    findings.add(relative + ": group '" + first + "' belongs to later coverage");
                } else {
                    findings.add(relative + ": file is outside a core group");
                }
                continue;
            }
            final boolean inCase = insideCase(file, caseDirectories);
            if (DIRECTORY_GROUPS.contains(group)) {
                if (!inCase) {
                    findings.add(relative + ": " + group + " holds case directories only");
                }
                continue;
            }
            if (inCase) {
                continue;
            }
            if (!relative.endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                findings.add(relative + ": file is not a corpus or part of a case directory");
                continue;
            }
            final String kind = kindOf(file.getFileName().toString());
            if (!KINDS.contains(kind)) {
                findings.add(relative + ": unknown core snapshot kind '" + kind + "'");
                continue;
            }
            if (kind.equals(SharedLiterals.SHARED) != group.equals(SHARED_GROUP)) {
                findings.add(group.equals(SHARED_GROUP)
                        ? relative + ": " + SHARED_GROUP + " holds the kind '" + SharedLiterals.SHARED + "' only"
                        : relative + ": the kind '" + SharedLiterals.SHARED + "' belongs to " + SHARED_GROUP);
                continue;
            }
            checkMarks(file, relative, findings);
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Collects regular files in deterministic order with an explicit count bound.
     *
     * @param root existing core root
     * @return sorted regular files
     * @throws IllegalStateException if the count exceeds the bound
     * @throws UncheckedIOException if walking fails
     */
    @NotNull
    private static List<Path> regularFiles(@NotNull final Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> files = paths.filter(Files::isRegularFile).limit((long) MAX_FILES + 1L).toList();
            if (files.size() > MAX_FILES) {
                throw new IllegalStateException("more than " + MAX_FILES + " files below " + root);
            }
            return files.stream().sorted(Comparator.comparing(path -> relative(root, path))).toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read core conformance root " + root, exception);
        }
    }

    /**
     * Reports whether a file belongs to a manifest-bearing directory.
     *
     * @param file regular file
     * @param caseDirectories discovered case directories
     * @return whether one case directory contains the file
     */
    private static boolean insideCase(@NotNull final Path file, @NotNull final List<Path> caseDirectories) {
        for (final Path directory : caseDirectories) {
            if (file.startsWith(directory)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the longest known group prefix of one relative file path.
     *
     * @param relative slash-separated relative file path
     * @return known group, or {@code null}
     */
    @Nullable
    private static String groupOf(@NotNull final String relative) {
        String found = null;
        for (final String group : GROUPS) {
            if (relative.startsWith(group + '/') && (found == null || group.length() > found.length())) {
                found = group;
            }
        }
        for (final String group : DIRECTORY_GROUPS) {
            if (relative.startsWith(group + '/') && (found == null || group.length() > found.length())) {
                found = group;
            }
        }
        return found;
    }

    /**
     * Extracts a corpus kind from one file name.
     *
     * @param fileName direct corpus file name
     * @return kind infix, or an empty string
     */
    @NotNull
    private static String kindOf(@NotNull final String fileName) {
        final String stem = fileName.substring(0, fileName.length() - ConformanceLayout.CORPUS_SUFFIX.length());
        final int dot = stem.lastIndexOf('.');
        return dot < 0 ? "" : stem.substring(dot + 1);
    }

    /**
     * Requires one mark directly after every corpus case name.
     *
     * @param file corpus file
     * @param relative slash-separated display path
     * @param findings mutable finding sink
     * @throws UncheckedIOException if reading fails
     */
    private static void checkMarks(@NotNull final Path file,
                                   @NotNull final String relative,
                                   @NotNull final List<String> findings) {
        final String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read core corpus " + file, exception);
        }
        if (text.indexOf('\r') >= 0) {
            findings.add(relative + ": corpus files use LF line endings only");
            return;
        }
        if (!allowsConditionModifiers(relative) && containsConditionModifier(text)) {
            findings.add(relative + ": condition modifier belongs in a dedicated corpus");
        }
        final String[] lines = text.split("\n", -1);
        int index = 0;
        while (index < lines.length) {
            while (index < lines.length && lines[index].isEmpty()) {
                index++;
            }
            if (index >= lines.length) {
                break;
            }
            if (!lines[index].equals("===") || index + 3 >= lines.length) {
                findings.add(relative + ": malformed corpus case header at line " + (index + 1));
                return;
            }
            final String name = lines[index + 1];
            final String mark = lines[index + 2];
            final int headerEnd;
            if (!mark.equals(":ok") && !mark.equals(":error")) {
                findings.add(relative + ": case '" + name + "' has no :ok or :error mark");
                if (!mark.equals("===")) {
                    return;
                }
                headerEnd = index + 2;
            } else {
                headerEnd = index + 3;
                if (!lines[headerEnd].equals("===")) {
                    findings.add(relative + ": malformed corpus case header for '" + name + "'");
                    return;
                }
            }
            index = headerEnd + 1;
            while (index < lines.length && !lines[index].equals("---")) {
                index++;
            }
            if (index >= lines.length) {
                findings.add(relative + ": case '" + name + "' has no expectation separator");
                return;
            }
            index++;
            while (index < lines.length && !lines[index].equals("===")) {
                index++;
            }
        }
    }

    /**
     * Reports whether one corpus is dedicated to modifier conditions.
     *
     * @param relative slash-separated corpus path
     * @return whether condition modifiers are permitted in the corpus
     */
    private static boolean allowsConditionModifiers(@NotNull final String relative) {
        return relative.startsWith("modifiers/matrix/override.")
                || relative.startsWith("modifiers/matrix/required.")
                || relative.startsWith("modifiers/sections/conditions.");
    }

    /**
     * Finds condition modifiers in corpus inputs, excluding their expectation sections.
     *
     * @param text complete LF-only corpus text
     * @return whether an input uses {@code override} or {@code required} in its modifier region
     */
    private static boolean containsConditionModifier(@NotNull final String text) {
        final String[] lines = text.split("\n", -1);
        int index = 0;
        while (index < lines.length) {
            while (index < lines.length && lines[index].isEmpty()) {
                index++;
            }
            if (index + 3 >= lines.length || !lines[index].equals("===") || !lines[index + 3].equals("===")) {
                return false;
            }
            index += 4;
            while (index < lines.length && !lines[index].equals("---")) {
                final int delimiter = lines[index].indexOf('=');
                final String modifierRegion = delimiter < 0 ? lines[index] : lines[index].substring(0, delimiter);
                if (CONDITION_MODIFIER.matcher(modifierRegion).find()) {
                    return true;
                }
                index++;
            }
            if (index >= lines.length) {
                return false;
            }
            index++;
            while (index < lines.length && !lines[index].equals("===")) {
                index++;
            }
        }
        return false;
    }

    /**
     * Converts one descendant path to slash-separated form.
     *
     * @param root ancestor root
     * @param path descendant path
     * @return slash-separated relative path
     */
    @NotNull
    private static String relative(@NotNull final Path root, @NotNull final Path path) {
        return root.relativize(path).toString().replace(java.io.File.separatorChar, '/');
    }
}
