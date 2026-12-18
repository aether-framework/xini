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
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads the exemption ledger {@code diagnostics/exempt.tsv}: the codes that have no case of their own.
 *
 * <p>Each row is {@code <CODE>\t<module|none>\t<text>}. A {@code module} row names the module test that triggers the
 * code as {@code <module-dir>/src/test/java/<path>.java#<method>}; the file must exist below the project directory
 * and declare {@code void <method>(}. A {@code none} row gives the reason why no input can reach the code, in at
 * least 20 characters; a {@code see Class#member} in it must name a source below the project that mentions the
 * member. A line that starts with {@code #} is a comment; blank lines are not allowed, and a ledger
 * without a row is an error, so an empty file cannot pass for a covered range.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticExemptions {

    /**
     * Shape of a code column.
     */
    private static final Pattern CODE = Pattern.compile("XINI\\d{4}");

    /**
     * Shape of a module reference: module directory, test source path and method name.
     */
    private static final Pattern REFERENCE = Pattern.compile(
            "(xini(?:-[a-z]+)*)/src/test/java/((?:[a-z][a-z0-9]*/)+[A-Z][A-Za-z0-9]*)\\.java#([a-z][A-Za-z0-9]*)");

    /**
     * Shape of a reference to a test or a class member inside a reason: {@code see Class#member}.
     */
    private static final Pattern SEE = Pattern.compile("\\bsee ([A-Z][A-Za-z0-9]*)#([A-Za-z][A-Za-z0-9]*)");

    /**
     * Shortest accepted reason of a {@code none} row.
     */
    static final int MINIMUM_REASON = 20;

    /**
     * Largest accepted ledger, in bytes.
     */
    private static final long MAX_BYTES = 1_048_576L;

    /**
     * Prevents instantiation of the static helper.
     */
    private DiagnosticExemptions() {
    }

    /**
     * Reads and validates a ledger file.
     *
     * @param file ledger file
     * @param project project directory that module references are resolved against
     * @return immutable rows in file order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the ledger is malformed, empty, repeats a code or names a missing test
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<Exemption> read(@NotNull final Path file, @NotNull final Path project) {
        Objects.requireNonNull(file, "file");
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new IllegalArgumentException(file + " has more than " + MAX_BYTES + " bytes");
            }
            return parse(Files.readString(file, StandardCharsets.UTF_8), project);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read the exemption ledger " + file, exception);
        }
    }

    /**
     * Parses and validates ledger text.
     *
     * @param text ledger text with LF line ends
     * @param project project directory that module references are resolved against
     * @return immutable rows in text order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a row is malformed, the text holds no row, a code repeats or a module
     *                                  reference names a missing file or method
     */
    @NotNull
    @Unmodifiable
    static List<Exemption> parse(@NotNull final String text, @NotNull final Path project) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(project, "project");
        final List<Exemption> rows = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final String[] lines = text.split("\n", -1);
        final int count = text.isEmpty() ? 0 : text.endsWith("\n") ? lines.length - 1 : lines.length;
        for (int index = 0; index < count; index++) {
            final String line = lines[index];
            final String where = "exempt.tsv:" + (index + 1) + ": ";
            if (line.startsWith("#")) {
                continue;
            }
            final String[] fields = line.split("\t", -1);
            if (fields.length != 3) {
                throw new IllegalArgumentException(where + "a row has three tab-separated fields");
            }
            if (!CODE.matcher(fields[0]).matches()) {
                throw new IllegalArgumentException(where + "'" + fields[0] + "' is no XINI code");
            }
            if (!seen.add(fields[0])) {
                throw new IllegalArgumentException(where + fields[0] + " is exempted twice");
            }
            final boolean module = switch (fields[1]) {
                case "module" -> true;
                case "none" -> false;
                default -> throw new IllegalArgumentException(where + "the kind is 'module' or 'none', not '"
                        + fields[1] + "'");
            };
            if (module) {
                checkReference(where, fields[2], project);
            } else {
                if (fields[2].strip().length() < MINIMUM_REASON) {
                    throw new IllegalArgumentException(where + "a 'none' row gives a reason of at least "
                            + MINIMUM_REASON + " characters");
                }
                checkSeeReferences(where, fields[2], project);
            }
            rows.add(new Exemption(fields[0], module, fields[2]));
        }
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("exempt.tsv holds no row");
        }
        return List.copyOf(rows);
    }

    /**
     * Requires that a module reference names an existing test method.
     *
     * @param where line prefix for failures
     * @param reference module reference text
     * @param project project directory
     * @throws IllegalArgumentException if the reference is malformed, the file is missing or lacks the method
     */
    private static void checkReference(@NotNull final String where,
                                       @NotNull final String reference,
                                       @NotNull final Path project) {
        final Matcher matcher = REFERENCE.matcher(reference);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(where + "a 'module' row names <module>/src/test/java/<path>.java"
                    + "#<method>, not '" + reference + "'");
        }
        final Path file = project.resolve(reference.substring(0, reference.indexOf('#')));
        final String source;
        try {
            if (!Files.isRegularFile(file)) {
                throw new IllegalArgumentException(where + "no test source " + relative(project, file));
            }
            source = Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
        if (!source.contains("void " + matcher.group(3) + "(")) {
            throw new IllegalArgumentException(where + relative(project, file) + " declares no method "
                    + matcher.group(3));
        }
    }

    /**
     * Requires that every {@code see Class#member} in the reason of a {@code none} row names a Java source below the
     * project that declares the member, so a reference cannot go stale.
     *
     * @param where line prefix for failures
     * @param reason reason text
     * @param project project directory
     * @throws IllegalArgumentException if no source of the class exists or the member does not occur in it
     * @throws UncheckedIOException if a source cannot be read
     */
    private static void checkSeeReferences(@NotNull final String where,
                                           @NotNull final String reason,
                                           @NotNull final Path project) {
        final Matcher matcher = SEE.matcher(reason);
        while (matcher.find()) {
            final String type = matcher.group(1);
            final String member = matcher.group(2);
            final Path source = find(project, type + ".java");
            if (source == null) {
                throw new IllegalArgumentException(where + "no source of the class " + type + " below the project");
            }
            try {
                final String text = Files.readString(source, StandardCharsets.UTF_8);
                if (!Pattern.compile("\\b" + Pattern.quote(member) + "\\(").matcher(text).find()) {
                    throw new IllegalArgumentException(where + relative(project, source) + " declares no member "
                            + member);
                }
            } catch (final IOException exception) {
                throw new UncheckedIOException("cannot read " + source, exception);
            }
        }
    }

    /**
     * Names a file below the project with forward slashes on every platform.
     *
     * @param project project directory
     * @param file file below the project
     * @return the relative name
     */
    @NotNull
    private static String relative(@NotNull final Path project, @NotNull final Path file) {
        return project.relativize(file).toString().replace(java.io.File.separatorChar, '/');
    }

    /**
     * Finds a source file by name below the project, leaving out build output and hidden directories.
     *
     * @param project project directory
     * @param name file name
     * @return the first match in path order, or {@code null} when none exists
     * @throws UncheckedIOException if the tree cannot be walked
     */
    @Nullable
    private static Path find(@NotNull final Path project, @NotNull final String name) {
        try (Stream<Path> files = Files.walk(project)) {
            return files.filter(path -> path.getFileName().toString().equals(name))
                    .filter(path -> {
                        for (final Path part : project.relativize(path)) {
                            final String text = part.toString();
                            if (text.equals("target") || text.startsWith(".") || text.equals("node_modules")) {
                                return false;
                            }
                        }
                        return true;
                    }).sorted().findFirst().orElse(null);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + project, exception);
        }
    }

    /**
     * One row of the ledger.
     *
     * @param code exempted XINI code
     * @param module whether a module test triggers the code; {@code false} when no input can
     * @param text module reference, or the reason why no input reaches the code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Exemption(@NotNull String code, boolean module, @NotNull String text) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Exemption {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(text, "text");
        }
    }
}
