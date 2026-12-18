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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.corpus.SnapshotFunction;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Discovers kind-specific corpus files and converts them to runner-agnostic groups.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusGroups {

    /**
     * Maximum number of corpus files accepted below one root.
     */
    private static final int MAX_CORPUS_FILES = 10_000;

    /**
     * Prevents instantiation of the corpus-group factory.
     */
    private CorpusGroups() {
    }

    /**
     * Builds one flat ordered group from files named {@code <stem>.<kind>.corpus}.
     *
     * @param root root searched recursively for corpus files
     * @param kinds registered snapshot functions keyed by kind
     * @param hasErrors classifier used by {@code :ok} and {@code :error} marks
     * @param checks checks appended to every registered corpus
     * @return immutable group whose children are ordered by slash-separated relative path
     * @throws NullPointerException if an argument, map entry or check is {@code null}
     * @throws IllegalStateException if more than 10,000 corpus files are present
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    static TestGroup of(@NotNull final Path root,
                        @NotNull final Map<String, SnapshotFunction> kinds,
                        @NotNull final Predicate<String> hasErrors,
                        @NotNull final List<CaseCheck> checks) {
        return of(root, kinds, hasErrors, checks, MAX_CORPUS_FILES);
    }

    /**
     * Builds one flat ordered group with an injected corpus-file maximum for a boundary control.
     *
     * @param root root searched recursively for corpus files
     * @param kinds registered snapshot functions keyed by kind
     * @param hasErrors classifier used by {@code :ok} and {@code :error} marks
     * @param checks checks appended to every registered corpus
     * @param maximumFiles inclusive maximum number of corpus files
     * @return immutable group whose children are ordered by slash-separated relative path
     * @throws NullPointerException if an argument, map entry or check is {@code null}
     * @throws IllegalArgumentException if {@code maximumFiles} is negative
     * @throws IllegalStateException if more than {@code maximumFiles} corpus files are present
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    static TestGroup of(@NotNull final Path root,
                        @NotNull final Map<String, SnapshotFunction> kinds,
                        @NotNull final Predicate<String> hasErrors,
                        @NotNull final List<CaseCheck> checks,
                        final int maximumFiles) {
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(hasErrors, "hasErrors");
        final Map<String, CorpusKind> perKind = new LinkedHashMap<>();
        for (final Map.Entry<String, SnapshotFunction> entry : kinds.entrySet()) {
            perKind.put(Objects.requireNonNull(entry.getKey(), "kinds key"),
                    new CorpusKind(Objects.requireNonNull(entry.getValue(), "kinds value"), hasErrors));
        }
        return ofKinds(root, perKind, checks, maximumFiles);
    }

    /**
     * Builds one flat ordered group whose snapshot kinds classify errors independently.
     *
     * @param root root searched recursively for corpus files
     * @param kinds registered snapshot functions and error predicates keyed by kind
     * @param checks checks appended to every registered corpus
     * @return immutable group whose children are ordered by slash-separated relative path
     * @throws NullPointerException if an argument, map entry or check is {@code null}
     * @throws IllegalStateException if more than 10,000 corpus files are present
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    static TestGroup ofKinds(@NotNull final Path root,
                             @NotNull final Map<String, CorpusKind> kinds,
                             @NotNull final List<CaseCheck> checks) {
        return ofKinds(root, kinds, checks, MAX_CORPUS_FILES);
    }

    /**
     * Builds a per-kind group with an injected corpus-file maximum for a boundary control.
     *
     * @param root root searched recursively for corpus files
     * @param kinds registered snapshot functions and error predicates keyed by kind
     * @param checks checks appended to every registered corpus
     * @param maximumFiles inclusive maximum number of corpus files
     * @return immutable group whose children are ordered by slash-separated relative path
     * @throws NullPointerException if an argument, map entry or check is {@code null}
     * @throws IllegalArgumentException if {@code maximumFiles} is negative
     * @throws IllegalStateException if more than {@code maximumFiles} corpus files are present
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    static TestGroup ofKinds(@NotNull final Path root,
                             @NotNull final Map<String, CorpusKind> kinds,
                             @NotNull final List<CaseCheck> checks,
                             final int maximumFiles) {
        Objects.requireNonNull(root, "root");
        if (maximumFiles < 0) {
            throw new IllegalArgumentException("maximumFiles must not be negative: " + maximumFiles);
        }
        final Map<String, CorpusKind> ownedKinds = Map.copyOf(Objects.requireNonNull(kinds, "kinds"));
        final List<CaseCheck> ownedChecks = List.copyOf(Objects.requireNonNull(checks, "checks"));
        final String rootName = root.getFileName() == null ? root.toString() : root.getFileName().toString();
        if (!Files.exists(root)) {
            return new TestGroup(rootName, root.toUri(), List.of());
        }
        final List<String> files = corpusFiles(root, maximumFiles);
        final List<String> knownKinds = new ArrayList<>(ownedKinds.keySet());
        knownKinds.sort(String::compareTo);
        final List<TestNode> children = new ArrayList<>();
        for (final String relative : files) {
            final Path file = root.resolve(relative.replace('/', java.io.File.separatorChar));
            final String kind = kindOf(relative);
            final CorpusKind corpusKind = ownedKinds.get(kind);
            if (corpusKind == null) {
                final String failure = relative
                        + ": a corpus file is named <stem>.<kind>.corpus; unknown or missing kind '"
                        + kind + "' (known: " + knownKinds + ')';
                children.add(new TestCase(relative, file.toUri(), () -> {
                    throw new AssertionError(failure);
                }));
                continue;
            }
            final Corpus corpus = Corpus.of(file).expected(corpusKind.snapshot())
                    .errorPredicate(corpusKind.hasErrors());
            for (final CaseCheck check : ownedChecks) {
                corpus.check(check);
            }
            final TestGroup converted = corpus.toTests();
            children.add(new TestGroup(relative, file.toUri(), converted.children()));
        }
        return new TestGroup(rootName, root.toUri(), children);
    }

    /**
     * Collects sorted slash-separated corpus paths with an explicit file-count bound.
     *
     * @param root existing corpus root
     * @param maximumFiles inclusive maximum number of corpus files
     * @return sorted immutable relative paths
     * @throws IllegalStateException if the file count exceeds the bound
     * @throws UncheckedIOException if the root cannot be walked
     */
    @NotNull
    private static List<String> corpusFiles(@NotNull final Path root, final int maximumFiles) {
        final List<String> result = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> corpusPaths = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(ConformanceLayout.CORPUS_SUFFIX))
                    .limit((long) maximumFiles + 1L)
                    .toList();
            if (corpusPaths.size() > maximumFiles) {
                throw new IllegalStateException("more than " + maximumFiles + " corpus files below " + root);
            }
            for (final Path path : corpusPaths) {
                final String relative = root.relativize(path).toString().replace(java.io.File.separatorChar, '/');
                result.add(relative);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read corpus root " + root, exception);
        }
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    /**
     * Extracts the text between the last two dots, or an empty string when the kind infix is absent.
     *
     * @param relative slash-separated corpus path
     * @return extracted kind or the empty string
     */
    @NotNull
    private static String kindOf(@NotNull final String relative) {
        final String fileName = Path.of(relative).getFileName().toString();
        final String withoutSuffix = fileName.substring(0,
                fileName.length() - ConformanceLayout.CORPUS_SUFFIX.length());
        final int dot = withoutSuffix.lastIndexOf('.');
        return dot < 0 ? "" : withoutSuffix.substring(dot + 1);
    }
}
