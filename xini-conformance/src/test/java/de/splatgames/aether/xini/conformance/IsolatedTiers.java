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
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.isolation.XiniIsolation;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Isolated execution tier: loads a case through the facade and runs its scripts in a worker process.
 *
 * <p>Every case host gets an isolation of its own, because the policy of the worker is built from the host and does
 * not travel. A host is named by a canonical JSON key holding exactly the members a policy is made of: the ceiling,
 * the host functions with their bodies, the clock, the random numbers, the variables and the write grants. The last
 * few isolations stay open, each with one worker that starts on its first script; the rest are closed as soon as
 * another host needs one, and the open ones when the test process ends.
 *
 * <p>The executor of a state comes from a facade load of the same files with the isolation as executor factory. The
 * host settings the facade loader of a case does not take - a pinned platform, symbols, a required version marker
 * and an INI section separator - fail the run, so a case that needs them is listed as an exclusion of this tier
 * instead of passing unnoticed.
 *
 * <p>A host whose functions count their calls, or that grants random numbers, keeps state in its worker task. Such a
 * host gets a new isolation for every state, closed with the executor, so that each run starts at the first call and
 * the first random number as the closure tier does.
 *
 * <p>The worker evaluates every computed key of a state in the first round, and later reads take the kept answers.
 * That keeps a corpus line with many keys at two loads in the worker instead of one per key; the snapshots of this
 * tier are the same, since a kept answer is the one a single read would have given.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IsolatedTiers {

    /**
     * Reason of the case whose state has a failing check.
     */
    private static final String CHECKS = "the case has a failing check, so the facade load that makes the "
            + "executor of the isolated tier is refused with XINI3022 (a configuration with a failing check cannot be "
            + "loaded); the harness builds a state without enforcing checks";

    /**
     * Reason of the corpus lines with a dynamic cycle between two keys.
     */
    private static final String CYCLE = "the key read second of a dynamic cycle reports the trace of its own run, "
            + "[a.y > a.x], where the closure tier reports the trap kept from the first read, [a.y]";

    /**
     * Directory cases that run on the closure tier only, by case name, each with the reason it cannot agree.
     */
    static final @Unmodifiable Map<String, String> EXCLUSIONS = Map.of(
            "overrides/files/o8-checks-accumulate", CHECKS);

    /**
     * Corpus lines that run on the closure tier only, as corpus file and case name, each with the reason it cannot
     * agree.
     */
    static final @Unmodifiable Map<String, String> LINE_EXCLUSIONS = Map.of(
            "traps/traps.results.corpus#t10-dynamic-cycle", CYCLE,
            "evaluation/memo.memo.corpus#dynamic-cycle-trap-is-kept", CYCLE);

    /**
     * Most lines a corpus file of the exclusions may have.
     */
    private static final int MAX_CORPUS_LINES = 100_000;

    /**
     * Number of isolations that stay open.
     */
    private static final int KEPT = 4;

    /**
     * Kinds and inputs of corpus lines on which the tiers agreed, joined by a line feed.
     */
    @NotNull
    private static final Set<String> AGREED = ConcurrentHashMap.newKeySet();

    /**
     * Longest wait for a worker to start on a loaded machine.
     */
    private static final Duration START_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Longest wall time of one request on a loaded machine; the default of ten seconds ends a worker when other builds
     * share the processor.
     */
    private static final Duration WALL_TIME = Duration.ofSeconds(60);

    /**
     * Longest wait for the open isolations to close when the test process ends.
     */
    private static final long CLOSE_MILLIS = 30_000L;

    /**
     * Open isolations by host key, the least recently used first.
     */
    private static final Map<String, XiniIsolation> OPEN = new LinkedHashMap<>(16, 0.75f, true);

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(IsolatedTiers::closeAllBounded, "xini-isolated-tiers"));
    }

    /**
     * Not instantiable.
     */
    private IsolatedTiers() {
    }

    /**
     * Creates the executor of one state: loads the files of the state through the facade, its scripts run by the
     * isolation of the case host, and returns the executor that load created.
     *
     * @param input program, policy and case of the state
     * @return the isolated executor of the state, or one that fails every request when the load ran no script
     * @throws AssertionError if the host has a setting the facade loader of the case does not take, or the load fails
     */
    @NotNull
    static ScriptExecutor executor(@NotNull final TierInput input) {
        final CaseHost host = input.host();
        requireSupported(host);
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : input.files().entrySet()) {
            memory.putBytes(file.getKey(), file.getValue());
        }
        final Lease lease = lease(host);
        final Capture capture = new Capture(lease.factory());
        final XiniLoadResult result;
        try {
            XiniLoader.Builder builder = Xini.loader().files(memory).profile(input.profile()).executor(capture);
            if (host.forcedLevel() != null) {
                builder = builder.level(host.forcedLevel());
            }
            result = builder.build().tryLoad(XiniSource.memory(memory, input.root()));
        } catch (final RuntimeException | Error failed) {
            lease.close();
            throw failed;
        }
        if (result.hasErrors()) {
            lease.close();
            throw new AssertionError("the isolated tier could not load " + input.root() + ":\n" + result.render());
        }
        final ScriptExecutor made = capture.made();
        if (made == null) {
            lease.close();
            return new NoScripts(input.root());
        }
        return new Leased(made, lease);
    }

    /**
     * Returns the tiers a directory case runs on: every registered tier, or the first one alone for an exclusion.
     *
     * @param name case name
     * @return the tiers in order
     */
    @NotNull
    @Unmodifiable
    static List<ExecutionTier> tiersOfCase(@NotNull final String name) {
        return EXCLUSIONS.containsKey(name) ? List.of(ExecutionTier.registered().getFirst())
                : ExecutionTier.registered();
    }

    /**
     * Returns the tiers a corpus line runs on: every registered tier, or the first one alone for the input of an
     * excluded line and for a kind and input whose tiers already agreed in this test run.
     *
     * <p>The same line runs several times: in two test classes, twice per stability check and under other locales.
     * The worker's answer depends on none of that, since the worker is a process of its own with a fixed locale, so
     * its agreement is checked once and later runs check the stability of the first tier alone.
     *
     * @param kind execution kind
     * @param input text of the line
     * @return the tiers in order
     */
    @NotNull
    @Unmodifiable
    static List<ExecutionTier> tiersOfLine(@NotNull final String kind, @NotNull final String input) {
        return ExcludedLines.INPUTS.contains(input) || AGREED.contains(kind + '\n' + input)
                ? List.of(ExecutionTier.registered().getFirst()) : ExecutionTier.registered();
    }

    /**
     * Records that the tiers agreed on a kind and the input of a corpus line.
     *
     * @param kind execution kind
     * @param input text of the line
     */
    static void agreed(@NotNull final String kind, @NotNull final String input) {
        AGREED.add(kind + '\n' + input);
    }

    /**
     * Reads the input of a corpus line: the lines between its header and the expectation.
     *
     * @param line corpus file below the script root and case name, joined by {@code #}
     * @return the input text as the corpus hands it to a test: lines joined by line feeds, without a final one
     * @throws AssertionError if the corpus file or the case does not exist
     */
    @NotNull
    static String lineInput(@NotNull final String line) {
        final int hash = line.indexOf('#');
        final Path file = ScriptGroups.root().resolve(line.substring(0, hash));
        final List<String> lines;
        try (Stream<String> read = Files.lines(file, StandardCharsets.UTF_8)) {
            lines = read.limit(MAX_CORPUS_LINES).toList();
        } catch (final IOException | UncheckedIOException unreadable) {
            throw new AssertionError("the corpus of the excluded line " + line + " cannot be read", unreadable);
        }
        final String name = line.substring(hash + 1);
        for (int index = 0; index + 2 < lines.size(); index++) {
            if (lines.get(index).equals(name) && lines.get(index + 1).startsWith(":")
                    && lines.get(index + 2).equals("===")) {
                final List<String> input = new ArrayList<>();
                for (int body = index + 3; body < lines.size() && !lines.get(body).equals("---"); body++) {
                    input.add(lines.get(body));
                }
                return String.join("\n", input);
            }
        }
        throw new AssertionError("the excluded line " + line + " does not exist");
    }

    /**
     * Requires the snapshot of the isolated tier to equal the one of the closure tier.
     *
     * @param kind snapshot kind
     * @param closure snapshot of the closure tier, compared with the file
     * @param isolated snapshot of the isolated tier
     * @return the closure snapshot
     * @throws AssertionError if the snapshots differ
     */
    @NotNull
    static String agree(@NotNull final String kind, @NotNull final String closure, @NotNull final String isolated) {
        if (!closure.equals(isolated)) {
            throw new AssertionError("tiers closure and isolated differ in " + kind + ":\nclosure:\n" + closure
                    + "isolated:\n" + isolated);
        }
        return closure;
    }

    /**
     * Returns the executor factory of a case host for one state: the open isolation of the host, or a new one of
     * its own for a host whose worker keeps state between runs.
     *
     * @param host case host
     * @return the lease, whose close ends an isolation of its own
     */
    @NotNull
    static Lease lease(@NotNull final CaseHost host) {
        if (keepsState(host)) {
            final XiniIsolation own = open(key(host));
            return new Lease(own, own);
        }
        return new Lease(factory(host), null);
    }

    /**
     * Returns the open isolation of a case host, or opens one; the least recently used one closes when too many
     * are open.
     *
     * @param host case host
     * @return the isolation of the host
     */
    @NotNull
    static ScriptExecutorFactory factory(@NotNull final CaseHost host) {
        final String key = key(host);
        synchronized (OPEN) {
            final XiniIsolation open = OPEN.get(key);
            if (open != null) {
                return open;
            }
            while (OPEN.size() >= KEPT) {
                final Map.Entry<String, XiniIsolation> eldest = OPEN.entrySet().iterator().next();
                OPEN.remove(eldest.getKey());
                eldest.getValue().close();
            }
            final XiniIsolation isolation = open(key);
            OPEN.put(key, isolation);
            return isolation;
        }
    }

    /**
     * Tells whether the worker task of a host keeps state between runs: a function that counts its calls, or the
     * random numbers.
     *
     * @param host case host
     * @return whether every state needs an isolation of its own
     */
    static boolean keepsState(@NotNull final CaseHost host) {
        return host.grants().grantsRandom() || host.execution().impls().containsValue(HostImpl.COUNT);
    }

    /**
     * Opens an isolation for a host key, with one worker that starts on the first script.
     *
     * @param key host key
     * @return the isolation
     */
    @NotNull
    private static XiniIsolation open(@NotNull final String key) {
        final IsolationSettings settings = IsolationSettings.defaults()
                .withWorkers(1)
                .withStartTimeout(START_TIMEOUT)
                .withWallTime(WALL_TIME)
                .withWorkerSpec(spec -> spec.environment(ProcessEnvironment.minimal()
                        .with("LC_ALL", "C.UTF-8")
                        .with(CaseWorkerTask.HOST_VARIABLE, key)));
        return ScopedValue.where(CaseWorkerTask.HOST, key).call(() ->
                XiniIsolation.builder().task(CaseWorkerTask.class).settings(settings)
                        .evaluateAllAfterLoad(true).build());
    }

    /**
     * Returns the canonical key of a case host: a JSON host object with the members a policy is made of, in lexical
     * order and canonical spelling, that {@link CaseHost#parse} reads back to a host with the same policy.
     *
     * @param host case host
     * @return compact JSON text
     */
    @NotNull
    static String key(@NotNull final CaseHost host) {
        final JsonObject.Builder object = JsonObject.builder()
                .put("ceiling", host.ceiling().fallback().keyword());
        if (host.grants().grantsClock()) {
            object.put("clock", true);
        }
        final List<JsonValue> functions = new ArrayList<>();
        for (final HostSignature signature : host.grants().functions().all()) {
            final List<JsonValue> params = new ArrayList<>();
            for (final XiniType parameter : signature.parameters()) {
                params.add(new JsonString(CheckType.of(parameter).name()));
            }
            final HostImpl impl = host.execution().impls().get(signature.name());
            final JsonObject.Builder function = JsonObject.builder();
            if (impl != null) {
                function.put("impl", impl.spelling());
            }
            functions.add(function.put("name", signature.name())
                    .put("params", JsonArray.of(params))
                    .put("result", signature.result().name())
                    .build());
        }
        if (!functions.isEmpty()) {
            object.put("functions", JsonArray.of(functions));
        }
        if (host.grants().grantsRandom()) {
            object.put("random", true);
        }
        if (!host.execution().environment().isEmpty()) {
            final JsonObject.Builder variables = JsonObject.builder();
            for (final Map.Entry<String, String> variable : host.execution().environment().entrySet()) {
                variables.put(variable.getKey(), variable.getValue());
            }
            object.put("variables", variables.build());
        } else if (!host.grants().variables().isEmpty()) {
            final List<JsonValue> names = new ArrayList<>();
            for (final String name : host.grants().variables()) {
                names.add(new JsonString(name));
            }
            object.put("variables", JsonArray.of(names));
        }
        if (host.execution().allWrites()) {
            object.put("writes", true);
        } else if (!host.execution().writePrefixes().isEmpty()) {
            final List<JsonValue> prefixes = new ArrayList<>();
            for (final XiniPath prefix : host.execution().writePrefixes()) {
                prefixes.add(new JsonString(prefix.toString()));
            }
            object.put("writes", JsonArray.of(prefixes));
        }
        return Json.write(object.build());
    }

    /**
     * Returns the policy a worker of a case host runs with: the host's policy when it grants anything, otherwise the
     * plain policy of its ceiling.
     *
     * @param host case host
     * @return the policy
     */
    @NotNull
    static ScriptPolicy policy(@NotNull final CaseHost host) {
        final ScriptPolicy granted = host.policy();
        if (granted != null) {
            return granted;
        }
        return switch (host.ceiling().fallback()) {
            case DENY -> ScriptPolicy.deny();
            case TEXT -> ScriptPolicy.text();
            case ALLOW -> ScriptPolicy.allow().build();
        };
    }

    /**
     * Fails for a host setting that the facade load of this tier cannot reproduce.
     *
     * @param host case host
     * @throws AssertionError if the host pins a platform, defines symbols, requires a version marker or separates
     *                        INI sections
     */
    private static void requireSupported(@NotNull final CaseHost host) {
        if (!host.platform().equals(CaseHost.Platform.DEFAULT) || !host.symbols().isEmpty()
                || !host.overridable().isEmpty() || host.markerRequired()
                || host.iniSectionSeparator() != XiniLoadOptions.NO_INI_SECTION_SEPARATOR) {
            throw new AssertionError("the isolated tier does not reproduce the load settings of " + host);
        }
    }

    /**
     * Closes every open isolation, waiting at most {@link #CLOSE_MILLIS} in all.
     */
    private static void closeAllBounded() {
        final Thread closer = new Thread(() -> {
            synchronized (OPEN) {
                for (final XiniIsolation isolation : OPEN.values()) {
                    isolation.close();
                }
                OPEN.clear();
            }
        }, "xini-isolated-tiers-close");
        closer.setDaemon(true);
        closer.start();
        try {
            closer.join(CLOSE_MILLIS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Factory that forwards to an isolation and keeps the executor it created last.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Capture implements ScriptExecutorFactory {

        /**
         * Isolation that creates the executors.
         */
        @NotNull
        private final ScriptExecutorFactory delegate;

        /**
         * Executor created last, or {@code null} while none was created.
         */
        @Nullable
        private ScriptExecutor made;

        /**
         * Creates a capture around one isolation.
         *
         * @param delegate isolation that creates the executors
         */
        Capture(@NotNull final ScriptExecutorFactory delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        /**
         * Creates an executor through the isolation and keeps it.
         *
         * @param setup program and policy of the load
         * @return the isolated executor
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            final ScriptExecutor executor = this.delegate.create(setup);
            this.made = executor;
            return executor;
        }

        /**
         * Returns the policy of the isolation, which the loader adopts.
         *
         * @return the policy of the worker task
         */
        @Nullable
        @Override
        public ScriptPolicy policy() {
            return this.delegate.policy();
        }

        /**
         * Returns the executor created last.
         *
         * @return the executor, or {@code null} when the load ran no script
         */
        @Nullable
        ScriptExecutor made() {
            return this.made;
        }
    }

    /**
     * Executor factory of one state, with the isolation the state owns.
     *
     * @param factory factory of the executors
     * @param own isolation of this state alone, or {@code null} when the factory is a shared open one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Lease(@NotNull ScriptExecutorFactory factory, @Nullable XiniIsolation own) implements AutoCloseable {

        /**
         * Closes the isolation of this state; a shared one stays open.
         */
        @Override
        public void close() {
            if (this.own != null) {
                this.own.close();
            }
        }
    }

    /**
     * Isolated executor of a state that ends the lease of the state when it closes.
     *
     * @param executor isolated executor
     * @param lease lease of the state
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Leased(@NotNull ScriptExecutor executor, @NotNull Lease lease) implements ScriptExecutor {

        /**
         * Runs a request through the isolated executor.
         *
         * @param request the request
         * @return its response
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            return this.executor.execute(request);
        }

        /**
         * Returns the bound of the isolated executor.
         *
         * @return its bound
         */
        @NotNull
        @Override
        public Duration requestBoundOrNull() {
            return Objects.requireNonNull(this.executor.requestBoundOrNull(), "bound");
        }

        /**
         * Closes the executor and the lease.
         */
        @Override
        public void close() {
            try {
                this.executor.close();
            } finally {
                this.lease.close();
            }
        }
    }

    /**
     * Inputs of the excluded corpus lines, read once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExcludedLines {

        /**
         * Input texts of {@link #LINE_EXCLUSIONS}.
         */
        static final @Unmodifiable Set<String> INPUTS = inputs();

        /**
         * Not instantiable.
         */
        private ExcludedLines() {
        }

        /**
         * Reads the inputs of the excluded lines.
         *
         * @return the input texts
         */
        @NotNull
        @Unmodifiable
        private static Set<String> inputs() {
            final Set<String> inputs = new HashSet<>();
            for (final String line : LINE_EXCLUSIONS.keySet()) {
                inputs.add(lineInput(line));
            }
            return Set.copyOf(inputs);
        }
    }

    /**
     * Executor of a state whose facade load ran no script; any request is a failure of the tier.
     *
     * @param root root file of the state
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NoScripts(@NotNull String root) implements ScriptExecutor {

        /**
         * Fails: a request for a state whose load created no executor.
         *
         * @param request the request
         * @return never
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            throw new AssertionError("the facade load of " + this.root + " created no isolated executor, but the "
                    + "harness sent " + request);
        }

        /**
         * Does nothing.
         */
        @Override
        public void close() {
            // nothing to release
        }
    }
}
