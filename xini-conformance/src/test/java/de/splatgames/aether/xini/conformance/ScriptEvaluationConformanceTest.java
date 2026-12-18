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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the layout of the trap, evaluation and budget groups, keeps secret markers out of their expectations, and
 * runs the limits that data cannot state: a deadline, a cancellation from another thread and an unresponsive host
 * function.
 *
 * <p>Time is never asserted on the wall clock; a run ends with its trap code, and every wait of the test is bounded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptEvaluationConformanceTest {

    /**
     * Marker every secret source of the groups holds and no expectation may show.
     */
    private static final String MARKER = "HUSH";

    /**
     * Groups this runner checks.
     */
    private static final List<String> GROUPS = List.of("traps", "evaluation", "budgets");

    /**
     * Kinds the groups may use.
     */
    private static final Set<String> KINDS = Set.of(ExecutionSnapshots.RESULTS, ExecutionSnapshots.COUNTS,
            ExecutionSnapshots.MEMO, ScriptSnapshots.DIAGNOSTICS);

    /**
     * Seconds every wait of a test is bounded by.
     */
    private static final long BOUND = 30L;

    /**
     * Path of the computed key of the Java cases.
     */
    private static final XiniPath V = XiniPath.parse("a.v");

    /**
     * Checks the trap group.
     */
    @Test
    @DisplayName("the trap group holds its corpora and directory cases")
    void trapsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("traps"), 22, 2, KINDS)).isEmpty();
    }

    /**
     * Checks the evaluation group.
     */
    @Test
    @DisplayName("the evaluation group holds its corpora and directory cases")
    void evaluationLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("evaluation"), 11, 6, KINDS)).isEmpty();
    }

    /**
     * Checks the budget group.
     */
    @Test
    @DisplayName("the budget group holds its corpora and a pair of directory cases per limit")
    void budgetsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("budgets"), 9, 8, KINDS)).isEmpty();
    }

    /**
     * Requires every case of the groups to run.
     */
    @Test
    @DisplayName("the trap, evaluation and budget groups have no skipped case")
    void noSkippedCase() {
        for (final String group : GROUPS) {
            assertThat(SkippedCases.below(ScriptGroups.root().resolve(group))).as(group).isEmpty();
        }
    }

    /**
     * Keeps the marker out of every expectation, and requires the trap group to carry it in a source.
     */
    @Test
    @DisplayName("no expectation of the groups shows the secret marker their sources hold")
    void secretsStayMasked() {
        final List<String> sources = new ArrayList<>();
        for (final String group : GROUPS) {
            final Path root = ScriptGroups.root().resolve(group);
            for (final SkippedCases.Skipped one : SkippedCases.every(root)) {
                assertThat(one.expected()).as(group + '/' + one.file() + ' ' + one.name()).doesNotContain(MARKER);
                if (one.input().contains(MARKER)) {
                    sources.add(group + '/' + one.name());
                }
            }
            for (final Path file : caseFiles(root.resolve(ScriptGroups.FILES))) {
                final String text = read(file);
                final String name = root.relativize(file).toString().replace('\\', '/');
                if (file.getFileName().toString().startsWith("expected.")) {
                    assertThat(text).as(name).doesNotContain(MARKER);
                } else if (text.contains(MARKER)) {
                    sources.add(group + '/' + name);
                }
            }
        }
        assertThat(sources).anyMatch(name -> name.startsWith("traps/files/"))
                .anyMatch(name -> name.startsWith("traps/") && !name.startsWith("traps/files/"));
    }

    /**
     * A deadline stops a run whose steps are unlimited.
     */
    @Test
    @DisplayName("a deadline with unlimited steps traps XINI3015")
    void deadline() {
        final String host = "{\"ceiling\":\"allow\","
                + "\"limits\":{\"steps\":9223372036854775807,\"deadlineMillis\":200}}";
        try (ScriptRun run = run("[a]\nv: int = ${ loop { } }\n", host)) {
            assertThat(ExecutionSnapshots.line("a.v", run.read(V))).isEqualTo("a.v ! XINI3015 [a.v]");
        }
    }

    /**
     * A cancellation fired by another thread stops a run without a deadline of its own.
     *
     * @throws Exception if the cancelling thread fails or does not end within the bound
     */
    @Test
    @DisplayName("a cancellation from another thread traps XINI3016")
    void cancellation() throws Exception {
        final String host = "{\"ceiling\":\"allow\","
                + "\"limits\":{\"steps\":9223372036854775807,\"deadlineMillis\":60000}}";
        final CancellationSource source = CancellationSource.create();
        final ExecutorService others = Executors.newSingleThreadExecutor();
        try (ScriptRun run = run("[a]\nv: int = ${ loop { } }\n", host)) {
            final Future<?> canceller = others.submit(() -> {
                TimeUnit.MILLISECONDS.sleep(100L);
                source.cancel();
                return null;
            });
            final String line = ExecutionSnapshots.line("a.v", run.read(V, source.token()));
            canceller.get(BOUND, TimeUnit.SECONDS);
            assertThat(line).isEqualTo("a.v ! XINI3016 [a.v]");
        } finally {
            others.shutdownNow();
            assertThat(others.awaitTermination(BOUND, TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * A host function that does not return when the deadline stops the run ends as unresponsive.
     */
    @Test
    @DisplayName("a block host function ends with XINI3023")
    void unresponsive() {
        final String host = "{\"ceiling\":\"allow\",\"limits\":{\"deadlineMillis\":200},"
                + "\"functions\":[{\"name\":\"wait\",\"params\":[],\"result\":\"int\",\"impl\":\"block\"}]}";
        final String body = "script {\n  extern fn wait() -> int;\n}\n[a]\nv: int = ${ host::wait() }\n";
        try (ScriptRun run = run(body, host)) {
            assertThat(ExecutionSnapshots.line("a.v", run.read(V))).isEqualTo("a.v ! XINI3023 [a.v]");
        }
    }

    /**
     * Builds the state of one file under a host given as JSON.
     *
     * @param body file text after the header
     * @param host host member of a case manifest
     * @return the state with new cells
     */
    @NotNull
    private static ScriptRun run(@NotNull final String body, @NotNull final String host) {
        final byte[] text = ("#xini 1\n#scripts allow\n" + body).getBytes(StandardCharsets.UTF_8);
        return ScriptRun.of(Map.of(ScriptLoad.CORPUS_FILE, text), ScriptLoad.CORPUS_FILE, XiniProfile.INI_1,
                CaseHost.parse(Json.parse(host), "fixture"), ExecutionTier.CLOSURE);
    }

    /**
     * Lists every regular file below a directory, or nothing when it is missing.
     *
     * @param directory directory of case directories
     * @return the files in path order
     * @throws UncheckedIOException if the directory cannot be walked
     */
    @NotNull
    private static List<Path> caseFiles(@NotNull final Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(directory)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads a UTF-8 file.
     *
     * @param file file
     * @return its text
     * @throws UncheckedIOException if it cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
