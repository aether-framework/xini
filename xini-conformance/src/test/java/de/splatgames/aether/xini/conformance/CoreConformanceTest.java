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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the XINI core language corpora and exact-byte cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreConformanceTest {

    /**
     * Snapshot functions and error predicates keyed by the corpus file-name kind.
     */
    private static final Map<String, CorpusKind> KINDS = Map.of(
            CoreSnapshots.ENTRIES, new CorpusKind(CoreSnapshots::entries, CoreConformanceTest::xiniHasErrors),
            CoreSnapshots.VALUES, new CorpusKind(CoreSnapshots::values, CoreConformanceTest::xiniHasErrors),
            CoreSnapshots.ACCESS, new CorpusKind(CoreSnapshots::access, CoreConformanceTest::xiniHasErrors),
            CoreSnapshots.DIAGNOSTICS, new CorpusKind(CoreSnapshots::diagnostics, CoreConformanceTest::xiniHasErrors),
            CoreSnapshots.INI, new CorpusKind(CoreSnapshots::ini, CoreConformanceTest::iniHasErrors),
            SharedLiterals.SHARED, new CorpusKind(SharedLiterals::snapshot, SharedLiterals::hasErrors));

    /**
     * Minimum committed corpus-case counts by owned core group.
     */
    private static final Map<String, Integer> MINIMUM_CASE_COUNTS = Map.ofEntries(
            Map.entry("lexical", 50),
            Map.entry("literals", 158),
            Map.entry("strings", 81),
            Map.entry("composites", 58),
            Map.entry("inference", 58),
            Map.entry("declared", 73),
            Map.entry("lattice", 49),
            Map.entry("lenient", 32),
            Map.entry("paths", 49),
            Map.entry("names", 56),
            Map.entry("reserved", 16),
            Map.entry("modifiers/syntax", 22),
            Map.entry("modifiers/matrix", 102),
            Map.entry("modifiers/sections", 14),
            Map.entry("quantity/declaration", 64),
            Map.entry("quantity/literals", 62),
            Map.entry("docs", 60),
            Map.entry(CoreLayout.SHARED_GROUP, 12));

    /**
     * Minimum manifest-bearing byte cases below the lexical group.
     */
    private static final long MINIMUM_LEXICAL_DIRECTORY_CASES = 15L;

    /**
     * Minimum manifest-bearing cases below the cross-file modifier group.
     */
    private static final long MINIMUM_MODIFIER_FILE_CASES = 7L;

    /**
     * Minimum manifest-bearing cases below the cross-file quantity group.
     */
    private static final long MINIMUM_QUANTITY_FILE_CASES = 22L;

    /**
     * Minimum manifest-bearing cases below the quantity round-trip group.
     */
    private static final long MINIMUM_QUANTITY_ROUNDTRIP_CASES = 4L;

    /**
     * Minimum manifest-bearing cases below the cross-file documentation group.
     */
    private static final long MINIMUM_DOCS_INCLUDE_CASES = 2L;

    @TestFactory
    @DisplayName("core corpus cases match their snapshots")
    @NotNull
    Stream<DynamicNode> core() {
        final Path root = ConformanceLayout.resolved().resolve("core");
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(root, KINDS, List.of(CoreChecks.all())));
    }

    @TestFactory
    @DisplayName("core exact-byte cases match their snapshots")
    @NotNull
    Stream<DynamicNode> caseDirectories() {
        final Path root = ConformanceLayout.resolved().resolve("core");
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(root, new CaseRouter()));
    }

    @Test
    @DisplayName("core resources have a closed layout and committed case-count bounds")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("core");
        assertThat(CoreLayout.violations(root)).isEmpty();
        for (final String group : CoreLayout.GROUPS) {
            final long minimum = MINIMUM_CASE_COUNTS.get(group).longValue();
            assertThat(corpusCases(root.resolve(group)))
                    .as("corpus cases in %s", group)
                    .isGreaterThanOrEqualTo(minimum);
        }
        assertThat(directoryCases(root.resolve("lexical")))
                .as("exact-byte lexical cases")
                .isGreaterThanOrEqualTo(MINIMUM_LEXICAL_DIRECTORY_CASES);
        assertThat(directoryCases(root.resolve("modifiers/files")))
                .as("cross-file modifier cases")
                .isGreaterThanOrEqualTo(MINIMUM_MODIFIER_FILE_CASES);
        assertThat(directoryCases(root.resolve("quantity/modes-and-files")))
                .as("cross-file quantity cases")
                .isGreaterThanOrEqualTo(MINIMUM_QUANTITY_FILE_CASES);
        assertThat(directoryCases(root.resolve("quantity/roundtrip")))
                .as("quantity round-trip cases")
                .isGreaterThanOrEqualTo(MINIMUM_QUANTITY_ROUNDTRIP_CASES);
        assertThat(directoryCases(root.resolve("docs/includes")))
                .as("cross-file documentation cases")
                .isGreaterThanOrEqualTo(MINIMUM_DOCS_INCLUDE_CASES);
    }

    @Test
    @DisplayName("a lexical directory case with a host ceiling is refused by the router")
    void routerRefusesHostForCoreGroup() {
        final CaseManifest manifest = CaseManifest.parse("{\"level\": \"xini\", \"expect\": \"ok\", "
                + "\"root\": \"input.xini\", \"host\": {\"ceiling\": \"allow\"}, \"snapshots\": [\"values\"]}",
                "lexical/x");
        final ConformanceCase subject = new ConformanceCase("lexical/x", Path.of("lexical/x"), manifest);
        assertThatThrownBy(() -> new CaseRouter().check(subject))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("lexical/x")
                .hasMessageContaining("'host'");
    }

    /**
     * Loads one XINI subject and reports whether it has effective errors.
     *
     * @param input exact corpus input
     * @return whether loading reports at least one error
     */
    private static boolean xiniHasErrors(@NotNull final String input) {
        return XiniModel.load(input).hasErrors();
    }

    /**
     * Loads one INI subject and reports whether it has effective errors.
     *
     * @param input exact corpus input
     * @return whether loading reports at least one error
     */
    private static boolean iniHasErrors(@NotNull final String input) {
        return IniModel.load(input.getBytes(StandardCharsets.UTF_8)).hasErrors();
    }

    /**
     * Counts marked corpus cases below one group with a bounded file walk.
     *
     * @param group group directory
     * @return number of case-header {@code :ok} and {@code :error} marks
     * @throws IllegalStateException if more than 10,000 corpus files are present
     * @throws UncheckedIOException if a corpus cannot be read or the directory cannot be walked
     */
    static long corpusCases(@NotNull final Path group) {
        try (Stream<Path> paths = Files.walk(group)) {
            final List<Path> corpora = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(ConformanceLayout.CORPUS_SUFFIX))
                    .limit(10_001L)
                    .toList();
            if (corpora.size() > 10_000) {
                throw new IllegalStateException("more than 10,000 corpus files below " + group);
            }
            long count = 0L;
            for (final Path corpus : corpora) {
                count += markedCases(corpus);
            }
            return count;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot count corpus cases below " + group, exception);
        }
    }

    /**
     * Counts only marks that occupy a corpus case header rather than arbitrary input or expectation lines.
     *
     * @param corpus readable corpus file
     * @return number of marked corpus cases
     * @throws IOException if the corpus cannot be read
     */
    private static long markedCases(@NotNull final Path corpus) throws IOException {
        final List<String> lines = Files.readAllLines(corpus, StandardCharsets.UTF_8);
        int index = 0;
        long count = 0L;
        while (index < lines.size()) {
            while (index < lines.size() && lines.get(index).isEmpty()) {
                index++;
            }
            if (index + 3 >= lines.size() || !lines.get(index).equals("===")
                    || (!lines.get(index + 2).equals(":ok") && !lines.get(index + 2).equals(":error"))
                    || !lines.get(index + 3).equals("===")) {
                return count;
            }
            count++;
            index += 4;
            while (index < lines.size() && !lines.get(index).equals("---")) {
                index++;
            }
            if (index >= lines.size()) {
                return count;
            }
            index++;
            while (index < lines.size() && !lines.get(index).equals("===")) {
                index++;
            }
        }
        return count;
    }

    /**
     * Counts manifest-bearing case directories below one group with a bounded walk.
     *
     * @param group group directory
     * @return number of case manifests
     * @throws IllegalStateException if more than 100,000 manifests are present
     * @throws UncheckedIOException if the directory cannot be walked
     */
    private static long directoryCases(@NotNull final Path group) {
        try (Stream<Path> paths = Files.walk(group)) {
            final List<Path> manifests = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .limit(100_001L)
                    .toList();
            if (manifests.size() > 100_000) {
                throw new IllegalStateException("more than 100,000 manifests below " + group);
            }
            return manifests.size();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot count directory cases below " + group, exception);
        }
    }

    /**
     * Routes quantity round-trip cases to the save subject, cross-file modifier and quantity cases to graph loading,
     * and every other directory to the core subject.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CaseRouter implements CaseSubject {

        /**
         * Group whose cases edit, save and compare raw bytes.
         */
        @NotNull
        private static final String ROUNDTRIP = "quantity/roundtrip";

        /**
         * Group whose cases edit, save, reload and read back modified keys.
         */
        @NotNull
        private static final String RUNTIME = "modifiers/runtime";

        /**
         * Subject for ordinary exact-byte core cases.
         */
        @NotNull
        private final CaseSubject core = CoreSubject.create();

        /**
         * Subject for cases that merge several files.
         */
        @NotNull
        private final CaseSubject graph = LoadGraphSubject.create();

        /**
         * Subject for cases that edit and save.
         */
        @NotNull
        private final CaseSubject save = SaveCaseSubject.create();

        /**
         * Subject for modifier cases that edit, save, reload and read back.
         */
        @NotNull
        private final CaseSubject runtime = RuntimeCaseSubject.create();

        /**
         * Reports that the router consumes host settings, because its graph subject does.
         *
         * <p>The directory harness asks once for the whole root. A case of the core subject is therefore checked when
         * it is routed.
         *
         * @return always {@code true}
         */
        @Override
        public boolean acceptsHost() {
            return true;
        }

        /**
         * Delegates snapshot creation according to the case's owned group.
         *
         * @param subject case and parsed manifest
         * @param kind requested snapshot kind
         * @return deterministic snapshot text
         * @throws Exception if subject processing cannot complete
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject,
                               @NotNull final String kind) throws Exception {
            return this.subject(subject).snapshot(subject, kind);
        }

        /**
         * Delegates byte kinds according to the case's owned group.
         *
         * @param subject case and parsed manifest
         * @param kind requested byte kind
         * @return exact bytes, or {@code null} when the selected subject does not produce the kind
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public byte @Nullable [] bytes(@NotNull final ConformanceCase subject,
                                       @NotNull final String kind) throws Exception {
            return this.subject(subject).bytes(subject, kind);
        }

        /**
         * Delegates effective error detection according to the case's owned group.
         *
         * @param subject case and parsed manifest
         * @return whether the selected subject emits an error
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) throws Exception {
            return this.subject(subject).hasErrors(subject);
        }

        /**
         * Delegates invariant checks according to the case's owned group.
         *
         * @param subject case and parsed manifest
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) throws Exception {
            this.subject(subject).check(subject);
        }

        /**
         * Selects the save subject for the round-trip group, the runtime subject for the modifier runtime group and the
         * graph subject for the other directory-only groups.
         *
         * @param subject case to route
         * @return selected reusable subject
         * @throws AssertionError if a case of the core subject carries host settings, which that subject ignores
         */
        @NotNull
        private CaseSubject subject(@NotNull final ConformanceCase subject) {
            if (subject.name().startsWith(ROUNDTRIP + '/')) {
                return this.save;
            }
            if (subject.name().startsWith(RUNTIME + '/')) {
                return this.runtime;
            }
            for (final String group : CoreLayout.DIRECTORY_GROUPS) {
                if (subject.name().startsWith(group + '/')) {
                    return this.graph;
                }
            }
            if (!subject.manifest().host().equals(CaseHost.NONE)) {
                throw new AssertionError(subject.name() + ": manifest member 'host' is not supported by this group");
            }
            return this.core;
        }
    }
}
