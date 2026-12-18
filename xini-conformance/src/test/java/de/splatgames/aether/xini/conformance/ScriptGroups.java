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

import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Builds and inspects the script conformance groups below {@code script/}.
 *
 * <p>Every corpus below the root is run with the script and execution kinds and every directory case with
 * {@link ScriptCaseSubject}, so a group is added by adding data; a group runner adds only the checks of its own
 * group. A corpus input is one file, {@value ScriptLoad#CORPUS_FILE}, loaded with ceiling {@code allow} and no grants;
 * a file that needs a host, several files or exact bytes is a directory case below {@code files/} of its group.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptGroups {

    /**
     * Directory below a group that holds its directory cases.
     */
    static final String FILES = "files";

    /**
     * Portable lower-case spelling of a file stem and a case directory.
     */
    static final Pattern NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    /**
     * Corpus and case kinds that run scripts, in lexical order.
     */
    static final @Unmodifiable Set<String> EXECUTION_KINDS = Collections.unmodifiableSortedSet(new TreeSet<>(
            List.of(ExecutionSnapshots.COUNTS, ExecutionSnapshots.MEMO, ExecutionSnapshots.RESULTS)));

    /**
     * Directory cases below the script root whose expectation states the rule while the implementation still deviates,
     * by name relative to the root, with the deviation each one documents.
     */
    static final @Unmodifiable Map<String, String> KNOWN_DEFECTS = Map.of();

    /**
     * Start of one corpus case: separator, name line, optional mark lines, separator.
     */
    private static final Pattern CORPUS_CASE = Pattern.compile("(?m)^===\\n([^\\n]+)\\n(?::[^\\n]*\\n)*===\\n");

    /**
     * Maximum number of entries listed in one group directory.
     */
    private static final int MAX_ENTRIES = 10_000;

    /**
     * Parse options of every corpus input.
     */
    private static final XiniParseOptions OPTIONS = ScriptSnapshots.structured(XiniProfile.INI_1);

    /**
     * Prevents instantiation of the group utility.
     */
    private ScriptGroups() {
    }

    /**
     * Returns the resolved script group root.
     *
     * @return existing {@code script} resource directory
     */
    @NotNull
    static Path root() {
        return ConformanceLayout.resolved().resolve("script");
    }

    /**
     * Runs every corpus below a root with the four script kinds and the three execution kinds.
     *
     * <p>{@code tokens} and {@code tree} judge the error mark by the parse, {@code diagnostics}, {@code types},
     * {@code results}, {@code counts} and {@code memo} by the checked load. An execution kind runs the input once per
     * registered tier and fails a case with errors. Every case must round-trip through the tree, use only known
     * primary codes and yield well-formed parse diagnostics.
     *
     * @param root directory searched recursively for corpus files
     * @return group ordered by relative path
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static TestGroup corpora(@NotNull final Path root) {
        final Map<String, CorpusKind> kinds = Map.of(
                ScriptSnapshots.TOKENS, new CorpusKind(
                        ScriptSnapshots::tokens, input -> XiniSyntax.hasErrors(OPTIONS, input)),
                ScriptSnapshots.TREE, new CorpusKind(
                        ScriptSnapshots::tree, input -> XiniSyntax.hasErrors(OPTIONS, input)),
                ScriptSnapshots.DIAGNOSTICS, new CorpusKind(
                        input -> ScriptSnapshots.diagnostics(ScriptLoad.single(input)),
                        input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input))),
                ScriptSnapshots.TYPES, new CorpusKind(
                        input -> ScriptSnapshots.types(ScriptLoad.single(input)),
                        input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input))),
                ExecutionSnapshots.RESULTS, execution(ExecutionSnapshots.RESULTS),
                ExecutionSnapshots.COUNTS, execution(ExecutionSnapshots.COUNTS),
                ExecutionSnapshots.MEMO, execution(ExecutionSnapshots.MEMO));
        final CaseCheck syntax = (name, input) -> {
            final XiniParse parse = XiniSyntax.parse(OPTIONS, input);
            SyntaxChecks.lossless(name, parse, input);
            SyntaxChecks.primaryCodes(name, parse.diagnostics());
            SyntaxChecks.wellFormed(parse);
        };
        return CorpusGroups.ofKinds(Objects.requireNonNull(root, "root"), kinds, List.of(syntax));
    }

    /**
     * Builds the corpus kind of one execution snapshot over the corpus host and every registered tier.
     *
     * @param kind execution kind
     * @return snapshot function and error predicate of the checked load
     */
    @NotNull
    private static CorpusKind execution(@NotNull final String kind) {
        return new CorpusKind(input -> ExecutionSnapshots.single(kind, input),
                input -> ScriptSnapshots.hasErrors(ScriptLoad.single(input)));
    }

    /**
     * Runs every directory case below a root with {@link ScriptCaseSubject}, except the known defects.
     *
     * <p>A known defect is left out here and checked by {@link ScriptExecutionHarnessTest}, which requires that its
     * expectation still differs from what the runtime gives.
     *
     * @param root directory searched for case directories
     * @return group ordered by relative path
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static TestGroup directories(@NotNull final Path root) {
        final Path checked = Objects.requireNonNull(root, "root");
        final Set<String> skipped = new TreeSet<>();
        for (final String name : KNOWN_DEFECTS.keySet()) {
            final Path directory = root().resolve(name);
            if (directory.startsWith(checked)) {
                skipped.add(checked.relativize(directory).toString().replace(java.io.File.separatorChar, '/'));
            }
        }
        return CaseDirectories.of(checked, new ScriptCaseSubject(), CaseDirectories.MAX_DIRECTORIES, skipped);
    }

    /**
     * Checks the layout of one script group and returns its findings.
     *
     * <p>Every regular file directly in the group is a corpus {@code <stem>.<kind>.corpus} with a portable stem and an
     * allowed kind; the corpora together hold at least {@code minimumCorpusCases} cases. Every child of
     * {@value #FILES} is a portable case directory with a manifest, at least {@code minimumDirectories} of them.
     * Other subdirectories are left to the runner of the group.
     *
     * @param group group directory
     * @param minimumCorpusCases inclusive minimum of corpus cases in the direct corpora
     * @param minimumDirectories inclusive minimum of directory cases below {@value #FILES}
     * @param kinds corpus kinds the group may use
     * @return sorted one-line findings, empty when the layout holds
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a directory or a corpus cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> layout(@NotNull final Path group,
                               final int minimumCorpusCases,
                               final int minimumDirectories,
                               @NotNull final Set<String> kinds) {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(kinds, "kinds");
        final List<String> findings = new ArrayList<>();
        if (!Files.isDirectory(group)) {
            return List.of(group + ": group directory is missing");
        }
        int cases = 0;
        for (final Path child : list(group)) {
            final String fileName = child.getFileName().toString();
            if (!Files.isRegularFile(child)) {
                continue;
            }
            final String[] parts = fileName.split("\\.", -1);
            if (parts.length != 3 || !parts[2].equals("corpus") || !NAME.matcher(parts[0]).matches()
                    || !kinds.contains(parts[1])) {
                findings.add(fileName + ": not a <stem>.<kind>.corpus file of the kinds " + kinds);
                continue;
            }
            cases += countCases(read(child));
        }
        if (cases < minimumCorpusCases) {
            findings.add(group.getFileName() + ": " + cases + " corpus cases, at least " + minimumCorpusCases
                    + " required");
        }
        final Path files = group.resolve(FILES);
        int directories = 0;
        if (Files.isDirectory(files)) {
            for (final Path child : list(files)) {
                final String fileName = child.getFileName().toString();
                if (!Files.isDirectory(child) || !NAME.matcher(fileName).matches()
                        || !Files.isRegularFile(child.resolve(ConformanceLayout.MANIFEST))) {
                    findings.add(FILES + '/' + fileName + ": not a portable case directory with a manifest");
                } else {
                    directories++;
                }
            }
        }
        if (directories < minimumDirectories) {
            findings.add(group.getFileName() + ": " + directories + " directory cases, at least "
                    + minimumDirectories + " required");
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Counts the cases of one corpus text.
     *
     * @param text corpus text with LF or CRLF line ends
     * @return number of case headers
     */
    static int countCases(@NotNull final String text) {
        final Matcher matcher = CORPUS_CASE.matcher(Objects.requireNonNull(text, "text").replace("\r\n", "\n"));
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    /**
     * Scans one group for a secret marker: in the expectations it is a leak, in the inputs it marks a source.
     *
     * <p>Corpus cases are read through {@link SkippedCases#every(Path)}; below the group every other file is an
     * expectation when its name starts with {@code expected.} and an input otherwise.
     *
     * @param group group directory, searched recursively
     * @param marker secret marker
     * @return the expectations that show the marker and the inputs that hold it, each named relative to the group
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the group holds more than 10,000 files
     * @throws UncheckedIOException if a file cannot be read
     */
    @NotNull
    static MarkerScan scanMarker(@NotNull final Path group, @NotNull final String marker) {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(marker, "marker");
        final List<String> leaks = new ArrayList<>();
        final List<String> sources = new ArrayList<>();
        for (final SkippedCases.Skipped one : SkippedCases.every(group)) {
            if (one.expected().contains(marker)) {
                leaks.add(one.file() + ' ' + one.name());
            }
            if (one.input().contains(marker)) {
                sources.add(one.file() + ' ' + one.name());
            }
        }
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(group)) {
            files = walk.filter(Files::isRegularFile).limit(MAX_ENTRIES + 1L).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        if (files.size() > MAX_ENTRIES) {
            throw new IllegalStateException("too many files below " + group);
        }
        for (final Path file : files) {
            final String name = file.getFileName().toString();
            if (name.endsWith(".corpus")) {
                continue;
            }
            final String text;
            try {
                text = Files.readString(file, StandardCharsets.UTF_8);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
            if (text.contains(marker)) {
                (name.startsWith("expected.") ? leaks : sources)
                        .add(group.relativize(file).toString().replace('\\', '/'));
            }
        }
        return new MarkerScan(List.copyOf(leaks), List.copyOf(sources));
    }

    /**
     * Result of a marker scan.
     *
     * @param leaks expectations that show the marker
     * @param sources inputs that hold the marker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MarkerScan(@NotNull List<String> leaks, @NotNull List<String> sources) {
    }

    /**
     * Lists the entries of one directory in lexical order.
     *
     * @param directory existing directory
     * @return sorted entries
     * @throws IllegalStateException if the directory holds more than 10,000 entries
     * @throws UncheckedIOException if the directory cannot be listed
     */
    @NotNull
    private static List<Path> list(@NotNull final Path directory) {
        try (Stream<Path> children = Files.list(directory)) {
            final List<Path> result = new ArrayList<>(children.limit(MAX_ENTRIES + 1L).toList());
            if (result.size() > MAX_ENTRIES) {
                throw new IllegalStateException("more than " + MAX_ENTRIES + " entries in " + directory);
            }
            result.sort(Path::compareTo);
            return result;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + directory, exception);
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
}
