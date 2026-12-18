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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the isolated execution tier: the host keys that carry a case host into a worker, and the loads that start no
 * worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IsolatedTierTest {

    /**
     * Most case manifests the walk of the script corpus reads.
     */
    private static final int MAX_MANIFESTS = 10_000;

    /**
     * A host with every member a policy is made of, in manifest order.
     */
    private static final String FULL = "{\"ceiling\": \"allow\", \"writes\": [\"a.w\"], \"random\": true, "
            + "\"clock\": true, \"variables\": {\"HOME_DIR\": \"/home/x\"}, \"functions\": [{\"name\": \"tick\", "
            + "\"params\": [\"List<int>\", \"string\"], \"result\": \"Result<int, string>\", \"impl\": \"count\"}, "
            + "{\"name\": \"plain\", \"params\": [], \"result\": \"()\"}]}";

    @Test
    @DisplayName("the key of a host lists the policy members in lexical order, every function with its body, and "
            + "reads back to the same key")
    void everyHostHasAKey() {
        final CaseHost host = CaseHost.parse(Json.parse(FULL), "fixture");
        final String key = IsolatedTiers.key(host);
        assertThat(key).isEqualTo("{\"ceiling\":\"allow\",\"clock\":true,\"functions\":[{\"impl\":\"count\","
                + "\"name\":\"tick\",\"params\":[\"List<int>\",\"string\"],\"result\":\"Result<int, string>\"},"
                + "{\"impl\":\"fail\",\"name\":\"plain\",\"params\":[],\"result\":\"()\"}],\"random\":true,"
                + "\"variables\":{\"HOME_DIR\":\"/home/x\"},\"writes\":[\"a.w\"]}");
        final CaseHost back = CaseHost.parse(Json.parse(key), "key");
        assertThat(IsolatedTiers.key(back)).isEqualTo(key);
        assertThat(back.grants()).isEqualTo(host.grants());
        assertThat(back.execution().impls()).isEqualTo(host.execution().impls());
        assertThat(IsolatedTiers.key(CaseHost.parse(Json.parse("{\"ceiling\": \"text\"}"), "fixture")))
                .isEqualTo("{\"ceiling\":\"text\"}");
        assertThat(IsolatedTiers.key(CaseHost.parse(Json.parse("{}"), "fixture")))
                .isEqualTo("{\"ceiling\":\"deny\"}");
    }

    @Test
    @DisplayName("every case host of the script corpus has a key whose worker policy grants what the host grants")
    void everyCaseHostHasAKey() throws IOException {
        final Path root = ScriptGroups.root();
        final List<Path> manifests;
        try (Stream<Path> paths = Files.walk(root)) {
            manifests = paths.filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .limit(MAX_MANIFESTS + 1L).sorted().toList();
        }
        assertThat(manifests).hasSizeBetween(1, MAX_MANIFESTS);
        int granting = 0;
        for (final Path file : manifests) {
            final String name = root.relativize(file.getParent()).toString();
            final CaseHost host = CaseManifest.parse(CaseDirectories.readManifest(file, name), name).host();
            final CaseHost back = CaseHost.parse(Json.parse(IsolatedTiers.key(host)), name);
            assertThat(IsolatedTiers.key(back)).as(name).isEqualTo(IsolatedTiers.key(host));
            assertThat(back.ceiling().fallback()).as(name).isEqualTo(host.ceiling().fallback());
            assertThat(back.grants()).as(name).isEqualTo(host.grants());
            assertThat(back.execution().impls()).as(name).isEqualTo(host.execution().impls());
            assertThat(back.execution().environment()).as(name).isEqualTo(host.execution().environment());
            assertThat(back.execution().allWrites()).as(name).isEqualTo(host.execution().allWrites());
            assertThat(back.execution().writePrefixes()).as(name).isEqualTo(host.execution().writePrefixes());
            final ScriptPolicy policy = host.policy();
            if (policy != null) {
                granting++;
                assertThat(XiniCapabilities.grants(IsolatedTiers.policy(back))).as(name)
                        .isEqualTo(XiniCapabilities.grants(policy));
            }
        }
        assertThat(granting).isPositive();
    }

    @Test
    @DisplayName("a host without grants runs under the plain policy of its ceiling")
    void policyOfCeiling() {
        assertThat(IsolatedTiers.policy(CaseHost.parse(Json.parse("{}"), "fixture")).ceiling().keyword())
                .isEqualTo("deny");
        assertThat(IsolatedTiers.policy(CaseHost.parse(Json.parse("{\"ceiling\": \"text\"}"), "fixture"))
                .ceiling().keyword()).isEqualTo("text");
        assertThat(IsolatedTiers.policy(CaseHost.parse(Json.parse("{\"ceiling\": \"allow\"}"), "fixture"))
                .ceiling().keyword()).isEqualTo("allow");
    }

    @Test
    @Timeout(120)
    @DisplayName("a host setting the facade load cannot reproduce fails the isolated tier")
    void unsupportedSettingFails() {
        final CaseHost host = CaseHost.parse(Json.parse("{\"ceiling\": \"allow\", \"markerRequired\": true}"),
                "fixture");
        final String file = "#xini 1\n#scripts allow\n[a]\nx: int = ${ 2 }\n";
        assertThatThrownBy(() -> ExecutionSnapshots.execution(ExecutionSnapshots.RESULTS,
                Map.of("input.xini", file.getBytes(StandardCharsets.UTF_8)), "input.xini", XiniProfile.INI_1, host,
                ExecutionTier.registered()))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("the isolated tier does not reproduce the load settings of ");
    }

    @Test
    @Timeout(120)
    @DisplayName("a data-only load never asks the isolation for an executor")
    void dataOnlyCaseStartsNoWorker() {
        final CaseHost host = CaseHost.parse(Json.parse("{\"ceiling\": \"allow\"}"), "fixture");
        final Counting counting = new Counting(IsolatedTiers.factory(host));
        final XiniMemoryFiles memory = XiniMemoryFiles.create().put("input.xini", "#xini 1\n[a]\nx: int = 2\n");
        final XiniConfig config = Xini.loader().files(memory).executor(counting).build()
                .tryLoad(XiniSource.memory(memory, "input.xini")).configOrThrow();
        assertThat(config.getString("a.x")).isEqualTo("2");
        assertThat(counting.created()).isZero();
    }

    @Test
    @DisplayName("a host that counts calls or grants random numbers keeps state in its worker, others do not")
    void statefulHosts() {
        assertThat(IsolatedTiers.keepsState(CaseHost.parse(Json.parse(FULL), "fixture"))).isTrue();
        assertThat(IsolatedTiers.keepsState(CaseHost.parse(Json.parse("{\"ceiling\": \"allow\", \"random\": true}"),
                "fixture"))).isTrue();
        assertThat(IsolatedTiers.keepsState(CaseHost.parse(Json.parse("{\"ceiling\": \"allow\", \"clock\": true, "
                + "\"functions\": [{\"name\": \"echo\", \"params\": [\"int\"], \"result\": \"int\", "
                + "\"impl\": \"echo\"}]}"), "fixture"))).isFalse();
    }

    @Test
    @Timeout(240)
    @DisplayName("every excluded case and corpus line exists and still differs between the tiers")
    void exclusionsAreExact() {
        final Path root = ScriptGroups.root();
        assertThat(IsolatedTiers.EXCLUSIONS).containsOnlyKeys("overrides/files/o8-checks-accumulate");
        for (final Map.Entry<String, String> exclusion : IsolatedTiers.EXCLUSIONS.entrySet()) {
            final String name = exclusion.getKey();
            final Path directory = root.resolve(name);
            final Path file = directory.resolve(ConformanceLayout.MANIFEST);
            assertThat(file).as(name).isRegularFile();
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(file, name), name);
            final ConformanceCase subject = new ConformanceCase(name, directory, manifest);
            boolean differs = false;
            for (final String kind : manifest.snapshots()) {
                if (kind.equals(FacadeSnapshots.FACADE)) {
                    differs |= differs(() -> FacadeSnapshots.ofCase(subject, true), "XINI3022");
                } else if (kind.equals(StateSnapshots.STATE)) {
                    differs |= differs(() -> StateSnapshots.ofCase(subject, true), "XINI3022");
                } else if (ScriptGroups.EXECUTION_KINDS.contains(kind)) {
                    differs |= differs(() -> ExecutionSnapshots.ofCase(subject, kind, ExecutionTier.registered()),
                            "XINI3022");
                }
            }
            assertThat(differs).as("%s: %s; remove it from the exclusions once the tiers agree", name,
                    exclusion.getValue()).isTrue();
        }
        assertThat(IsolatedTiers.LINE_EXCLUSIONS).containsOnlyKeys("traps/traps.results.corpus#t10-dynamic-cycle",
                "evaluation/memo.memo.corpus#dynamic-cycle-trap-is-kept");
        for (final Map.Entry<String, String> exclusion : IsolatedTiers.LINE_EXCLUSIONS.entrySet()) {
            final String line = exclusion.getKey();
            final String corpus = line.substring(line.lastIndexOf('/') + 1, line.indexOf('#'));
            final String kind = corpus.split("\\.", -1)[1];
            final byte[] input = IsolatedTiers.lineInput(line).getBytes(StandardCharsets.UTF_8);
            assertThat(differs(() -> ExecutionSnapshots.execution(kind, Map.of(ScriptLoad.CORPUS_FILE, input),
                    ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST, ExecutionTier.registered()),
                    "[a.y > a.x]", "[a.y]"))
                    .as("%s: %s; remove it from the exclusions once the tiers agree", line, exclusion.getValue())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("the input of a corpus line is the text between its header and its expectation")
    void lineInputIsTheCaseText() {
        assertThat(IsolatedTiers.lineInput("traps/traps.results.corpus#t10-dynamic-cycle")).isEqualTo(
                "#xini 1\n#scripts allow\n[a]\nx = ${ match root.get(\"a.y\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "y: long = ${ match root.get(\"a.x\") { Some(Value::Int(v)) => v + 1, _ => 0L } }");
        assertThatThrownBy(() -> IsolatedTiers.lineInput("traps/traps.results.corpus#no-such-line"))
                .isInstanceOf(AssertionError.class).hasMessage("the excluded line "
                        + "traps/traps.results.corpus#no-such-line does not exist");
    }

    /**
     * Computes a snapshot on both tiers and tells whether they disagree.
     *
     * @param snapshot computation that compares the tiers
     * @param expected the texts the difference must show: the code the isolated load refuses with, or the two traces
     *                 the tiers report
     * @return whether the tiers differ or the isolated tier could not load the case
     */
    private static boolean differs(@NotNull final Supplier<String> snapshot, @NotNull final String... expected) {
        try {
            assertThat(snapshot.get()).isNotNull();
            return false;
        } catch (final AssertionError differ) {
            assertThat(differ.getMessage()).containsAnyOf("tiers closure and isolated differ in ",
                    "the isolated tier could not load ");
            assertThat(differ.getMessage()).contains(expected);
            return true;
        }
    }

    /**
     * Factory that forwards to another and counts the executors it creates.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counting implements ScriptExecutorFactory {

        /**
         * Factory that creates the executors.
         */
        @NotNull
        private final ScriptExecutorFactory delegate;

        /**
         * Number of executors created.
         */
        @NotNull
        private final AtomicInteger made = new AtomicInteger();

        /**
         * Creates a counter around a factory.
         *
         * @param delegate factory that creates the executors
         */
        Counting(@NotNull final ScriptExecutorFactory delegate) {
            this.delegate = delegate;
        }

        /**
         * Counts and forwards one request for an executor.
         *
         * @param setup program and policy of the load
         * @return the executor of the delegate
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            this.made.incrementAndGet();
            return this.delegate.create(setup);
        }

        /**
         * Returns the policy of the delegate.
         *
         * @return the policy, or {@code null}
         */
        @Nullable
        @Override
        public ScriptPolicy policy() {
            return this.delegate.policy();
        }

        /**
         * Returns the number of executors created.
         *
         * @return the count
         */
        int created() {
            return this.made.get();
        }
    }
}
