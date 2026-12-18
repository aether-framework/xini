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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fuzzes the mode lattice: generated include graphs of up to four files, each with a random header request, under a
 * random host ceiling.
 *
 * <p>The property: the computed key of a file yields its value through the facade if and only if the file requests
 * {@code allow} and the host grants {@code allow}; otherwise the typed getter throws
 * {@link XiniScriptDeniedException} with the reason the rule names, the script text is handed out from {@code text}
 * on, and a data key reads the same in every mode. The runtime twin of the same load runs exactly the keys the facade
 * answers with a value: reading the denied keys first leaves {@code EvaluationLog.total()} at zero. An includer never
 * raises or lowers the mode of a file it includes, so the files above a key do not take part in its outcome. The
 * loader's executor factory records its calls: it makes one executor for a load with a running key and is never
 * called for a load without one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModeLatticeFuzzTest {

    /**
     * Largest number of fuzz bytes the generator reads.
     */
    private static final int MAX_INPUT_BYTES = 64;

    /**
     * Largest number of files of a generated graph.
     */
    private static final int MAX_FILES = 4;

    /**
     * Request of a silent header, and ceiling of a silent host.
     */
    private static final String SILENT = "silent";

    /**
     * Outcome name of a key whose script runs.
     */
    private static final String VALUE = "value";

    /**
     * Requests a header may state, a silent header first; the same words name the host ceilings.
     */
    private static final List<String> REQUESTS = List.of(SILENT, "deny", "text", "allow");

    /**
     * Creates the test instance.
     */
    ModeLatticeFuzzTest() {
    }

    /**
     * Checks the lattice property on one generated graph.
     *
     * @param data fuzz bytes
     */
    @FuzzTest
    @DisplayName("a computed key yields a value iff its file and the host allow it, and runs nowhere else")
    void latticeHolds(@NotNull final byte[] data) {
        final Graph graph = generate(data);
        final List<String> outcomes = check(graph);
        assertThat(outcomes).hasSize(graph.requests().size());
    }

    /**
     * Requires the committed seeds to reach a value and each denial reason.
     *
     * @throws IOException if a seed cannot be read
     */
    @Test
    @DisplayName("committed seeds reach a value and every denial reason")
    void seedsReachEveryOutcome() throws IOException {
        final Set<String> reached = new TreeSet<>();
        for (final String seed : List.of("value", "silent", "deny", "text", "host-deny", "host-text", "graph")) {
            reached.addAll(check(generate(seed(seed))));
        }

        assertThat(reached).containsExactly("header-requests-deny", "header-requests-text", "header-silent",
                "host-grants-deny", "host-grants-text", VALUE);
        assertThat(generate(seed("graph")).requests()).hasSize(MAX_FILES);
    }

    /**
     * Proves that the property can fail: files that request {@code text} checked against an oracle of {@code allow}.
     */
    @Test
    @DisplayName("the property fails when the oracle and the files disagree on a request")
    void propertyCanFail() {
        final Graph allowed = new Graph(List.of("allow"), List.of(-1), "allow");
        final Graph text = new Graph(List.of("text"), List.of(-1), "allow");

        assertThat(check(allowed)).containsExactly(VALUE);
        assertThatThrownBy(() -> check(allowed, text.files())).isInstanceOf(AssertionError.class);
    }

    /**
     * Checks one graph against the files it generates.
     *
     * @param graph generated graph
     * @return the outcome of every file, {@value #VALUE} or the denial reason
     */
    @NotNull
    private static List<String> check(@NotNull final Graph graph) {
        return check(graph, graph.files());
    }

    /**
     * Loads files through the facade, with an executor factory that records its executors, and the runtime under the
     * ceiling of a graph and checks the property.
     *
     * @param graph graph whose requests and ceiling form the oracle
     * @param files files to load
     * @return the outcome of every file, {@value #VALUE} or the denial reason
     */
    @NotNull
    private static List<String> check(@NotNull final Graph graph, @NotNull final Map<String, byte[]> files) {
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            memory.putBytes(file.getKey(), file.getValue());
        }
        final List<ScriptExecutor> made = new ArrayList<>();
        final ScriptExecutorFactory recording = setup -> {
            final ScriptExecutor executor = ScriptExecutorFactory.inProcess().create(setup);
            synchronized (made) {
                made.add(executor);
            }
            return executor;
        };
        final XiniLoader.Builder silent = Xini.loader().files(memory).executor(recording);
        final XiniLoader loader = (graph.ceiling().equals(SILENT) ? silent
                : silent.scripts(ScriptMode.ofKeyword(graph.ceiling()))).build();
        try {
            return check(graph, files, loader.tryLoad(XiniSource.memory(memory, root())), made);
        } finally {
            synchronized (made) {
                for (final ScriptExecutor executor : made) {
                    executor.close();
                }
            }
        }
    }

    /**
     * Checks the property on the result of a load whose executor factory records the executors it makes.
     *
     * @param graph graph whose requests and ceiling form the oracle
     * @param files files of the load
     * @param result result of the load
     * @param made executors the factory made, guarded by itself
     * @return the outcome of every file, {@value #VALUE} or the denial reason
     */
    @NotNull
    private static List<String> check(@NotNull final Graph graph, @NotNull final Map<String, byte[]> files,
                                      @NotNull final XiniLoadResult result,
                                      @NotNull final List<ScriptExecutor> made) {
        assertThat(result.hasErrors()).as("load of %s", graph).isFalse();
        final XiniConfig config = result.configOrThrow();
        final List<String> outcomes = new ArrayList<>();
        final List<XiniPath> running = new ArrayList<>();
        final List<XiniPath> denied = new ArrayList<>();
        for (int index = 0; index < graph.requests().size(); index++) {
            final String key = "s" + index + ".v";
            final ScriptMode effective = effective(graph.requests().get(index), graph.ceiling());
            assertThat(config.getInt("s" + index + ".d")).as("data of file %s", index).isEqualTo(index);
            assertThat(config.isComputed(key)).isTrue();
            assertThat(textOf(config, key)).as("script text of %s in %s", key, graph)
                    .isEqualTo(effective == ScriptMode.DENY ? "XINI5004" : " " + index + " ");
            final String expected = reason(graph.requests().get(index), graph.ceiling());
            final String actual = typed(config, key, index);
            assertThat(actual).as("typed read of %s in %s", key, graph).isEqualTo(expected);
            outcomes.add(actual);
            (expected.equals(VALUE) ? running : denied).add(XiniPath.parse(key));
        }
        synchronized (made) {
            assertThat(made).as("executors made for %s", graph).hasSize(running.isEmpty() ? 0 : 1);
        }
        twin(graph, files, running, denied);
        return outcomes;
    }

    /**
     * Runs the runtime twin of a load and requires it to run exactly the keys the facade answers with a value.
     *
     * @param graph generated graph
     * @param files files to load
     * @param running keys that yield a value
     * @param denied keys that are denied
     */
    private static void twin(@NotNull final Graph graph, @NotNull final Map<String, byte[]> files,
                             @NotNull final List<XiniPath> running, @NotNull final List<XiniPath> denied) {
        final String host = graph.ceiling().equals(SILENT) ? "{}" : "{\"ceiling\":\"" + graph.ceiling() + "\"}";
        try (ScriptRun run = ScriptRun.of(files, root(), XiniProfile.INI_1, CaseHost.parse(Json.parse(host), "fuzz"),
                ExecutionTier.CLOSURE)) {
            assertThat(new TreeSet<>(run.computedKeys())).as("running keys of %s", graph)
                    .isEqualTo(new TreeSet<>(running));
            assertThat(new TreeSet<>(run.denied())).as("denied keys of %s", graph).isEqualTo(new TreeSet<>(denied));
            assertThat(run.log().total()).isZero();
            for (final XiniPath key : running) {
                final int index = Integer.parseInt(key.toString().substring(1, key.toString().indexOf('.')));
                assertThat(ExecutionSnapshots.line(key.toString(), run.read(key)))
                        .isEqualTo(key + " = int " + index);
            }
            assertThat(run.log().total()).as("evaluations of %s", graph).isEqualTo(running.size());
        }
    }

    /**
     * Reads the script text of a key.
     *
     * @param config loaded configuration
     * @param key key path
     * @return the source, or the code of the exception
     */
    @NotNull
    private static String textOf(@NotNull final XiniConfig config, @NotNull final String key) {
        try {
            return config.getScriptText(key).source();
        } catch (final XiniException exception) {
            return exception.code();
        }
    }

    /**
     * Reads a computed key through the typed getter.
     *
     * @param config loaded configuration
     * @param key key path
     * @param index index of the file, the value of its key
     * @return {@value #VALUE}, or the denial reason
     * @throws AssertionError if the value is wrong or the read fails in another way
     */
    @NotNull
    private static String typed(@NotNull final XiniConfig config, @NotNull final String key, final int index) {
        try {
            assertThat(config.getInt(key)).isEqualTo(index);
            return VALUE;
        } catch (final XiniScriptDeniedException exception) {
            assertThat(exception.code()).isEqualTo("XINI5004");
            return exception.reason().name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /**
     * Derives the effective mode by the rule: the stricter of request and ceiling, silence on either side is deny.
     *
     * @param request header request, {@value #SILENT} for a silent header
     * @param ceiling host ceiling, {@value #SILENT} for a silent host
     * @return effective mode
     */
    @NotNull
    private static ScriptMode effective(@NotNull final String request, @NotNull final String ceiling) {
        final int asked = REQUESTS.indexOf(request.equals(SILENT) ? "deny" : request);
        final int granted = REQUESTS.indexOf(ceiling.equals(SILENT) ? "deny" : ceiling);
        return ScriptMode.ofKeyword(REQUESTS.get(Math.min(asked, granted)));
    }

    /**
     * Derives the outcome by the rule: a value under {@code allow}, otherwise the side that set the mode.
     *
     * @param request header request, {@value #SILENT} for a silent header
     * @param ceiling host ceiling, {@value #SILENT} for a silent host
     * @return {@value #VALUE} or the denial reason
     */
    @NotNull
    private static String reason(@NotNull final String request, @NotNull final String ceiling) {
        if (request.equals(SILENT)) {
            return "header-silent";
        }
        final String effective = effective(request, ceiling).keyword();
        if (!effective.equals(request)) {
            return "host-grants-" + effective;
        }
        return request.equals("allow") ? VALUE : "header-requests-" + request;
    }

    /**
     * Builds a graph from fuzz bytes: the file count, the ceiling, then per file its request and its includer.
     *
     * @param data fuzz bytes
     * @return generated graph
     */
    @NotNull
    private static Graph generate(@NotNull final byte[] data) {
        final int[] cursor = {0};
        final int count = 1 + next(data, cursor) % MAX_FILES;
        final String ceiling = REQUESTS.get(next(data, cursor) % REQUESTS.size());
        final List<String> requests = new ArrayList<>();
        final List<Integer> parents = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            requests.add(REQUESTS.get(next(data, cursor) % REQUESTS.size()));
            parents.add(index == 0 ? -1 : next(data, cursor) % index);
        }
        return new Graph(requests, parents, ceiling);
    }

    /**
     * Reads the next unsigned byte, zero past the end or the bound.
     *
     * @param data fuzz bytes
     * @param cursor one-element offset holder
     * @return value from zero through 255
     */
    private static int next(@NotNull final byte[] data, @NotNull final int[] cursor) {
        final int offset = cursor[0]++;
        return offset < Math.min(data.length, MAX_INPUT_BYTES) ? data[offset] & 0xFF : 0;
    }

    /**
     * Reads a committed seed.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        try (InputStream input = ModeLatticeFuzzTest.class.getResourceAsStream(
                "ModeLatticeFuzzTestInputs/latticeHolds/" + name)) {
            if (input == null) {
                throw new AssertionError("missing fuzz seed " + name);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Names the root file of every graph.
     *
     * @return root file name
     */
    @NotNull
    private static String root() {
        return "f0.xini";
    }

    /**
     * One generated include graph.
     *
     * @param requests header request per file, {@value #SILENT} for a silent header
     * @param parents includer per file, {@code -1} for the root
     * @param ceiling host ceiling, {@value #SILENT} for a silent host
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Graph(@NotNull List<String> requests, @NotNull List<Integer> parents, @NotNull String ceiling) {

        /**
         * Renders the files: per file its request, its includes, a data key and a computed key in its own section.
         *
         * @return UTF-8 file bytes keyed by name
         */
        @NotNull
        Map<String, byte[]> files() {
            final Map<String, byte[]> files = new LinkedHashMap<>();
            for (int index = 0; index < this.requests.size(); index++) {
                final StringBuilder text = new StringBuilder("#xini 1\n");
                final String request = this.requests.get(index);
                if (!request.equals(SILENT)) {
                    text.append("#scripts ").append(request).append('\n');
                }
                for (int child = index + 1; child < this.requests.size(); child++) {
                    if (this.parents.get(child) == index) {
                        text.append("#include 'f").append(child).append(".xini'\n");
                    }
                }
                text.append("[s").append(index).append("]\nd = ").append(index)
                        .append("\nv: int = ${ ").append(index).append(" }\n");
                files.put("f" + index + ".xini", text.toString().getBytes(StandardCharsets.UTF_8));
            }
            return files;
        }
    }
}
