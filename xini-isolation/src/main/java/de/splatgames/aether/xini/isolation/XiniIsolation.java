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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.isolation.internal.IsolatedExecutor;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.host.XiniCapabilities;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Runs the scripts of every load it serves in pooled worker processes.
 *
 * <p>A host hands an isolation to {@code Xini.loader().executor(...)}. Every script a load runs then runs in a
 * separate JVM, started from the class path with plain {@code java}: the worker receives the files of the load's
 * current state, its live values and its load settings, loads them again with the grants of its
 * {@linkplain Builder#task(Class) task}, answers, and the host checks every answer against its own state before it
 * reaches a cell. A worker that ends, hangs or exceeds a limit costs the request a trapped outcome, never the host.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=xiniIsolation :
 * try (XiniIsolation isolation = XiniIsolation.builder()
 *         .settings(IsolationSettings.defaults().withWorkers(1))
 *         .build()) {
 *     final XiniConfig config = Xini.loader()
 *             .executor(isolation)
 *             .build()
 *             .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nport: int = 8080\n"
 *                     + "next: int = ${ self.port + 1 }\n"));
 *     return config.getInt("next");   // 8081, computed in a worker process
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Policy</h2>
 * The task owns the policy, because a policy holds Java objects that do not travel. The isolation names it through
 * {@link #policy()}, and a loader adopts it; a loader given a policy of its own as well refuses to build unless both
 * grant the same. {@link #create(ExecutorSetup)} compares once more and refuses a load whose policy grants anything
 * else.
 *
 * <h2>Workers</h2>
 * The worker pool starts with the first script a load runs, not before: a load without scripts starts no JVM. All
 * executors of one isolation share its pool. {@link #close()} stops the pool; executors created before then answer
 * every later request with {@code XINI6004}. The worker's class path holds the task class, this module and the
 * facade first, then the host's own class path; {@link IsolationSettings#withWorkerSpec} replaces it.
 *
 * <h2>Time</h2>
 * The deadline of the loader's script limits bounds each evaluation in the worker as it does in process, from the start
 * of the evaluation and with the same codes, {@code XINI3015} and {@code XINI3023}. The time the worker needs to load
 * the files does not count. {@link IsolationSettings#wallTime()} bounds the whole request, load and evaluation
 * together; a worker that has not answered by then is ended, and the request fails with {@code XINI6005}. A script
 * deadline longer than the wall time therefore never takes effect.
 *
 * <p>The scripts of one configuration run one at a time. A read that waits for another thread's request waits as long
 * as such a request may take, {@link IsolationSettings#startTimeout()} included, and not for its own script deadline;
 * after that it fails with {@code XINI3027}.
 *
 * <h2>Where the result differs from in process</h2>
 * Values, codes, the failed checks of a refused change, the change events and what a read answers after a live edit are
 * the same in both tiers. Four things differ in 0.1.0. The first is wording. A trapped outcome carries the host's own
 * text for its code and never the worker's: its message is the summary of the code without the path, the numbers and
 * the text of the script, the worker's notes are missing, and only a failed check is named in its message. The text of
 * a {@code fail} inside a check is left out. The codes, the places and the names of the checks are the same.
 *
 * <p>The second is the trace of a dynamic cycle between two keys. The key read second reports the trace of its own run,
 * for example {@code [a.y > a.x]}, where the in-process executor reports the trace kept from the first read,
 * {@code [a.y]}; the code is the same.
 *
 * <p>The third difference is the order of reads in a chain deeper than the limit on nested evaluations. In process, a
 * key that was read before is kept, so reading the middle of such a chain first lets the end of it succeed. A worker
 * starts every request with nothing kept and refuses the end of the chain with {@code XINI3012}, whatever was read
 * before. A chain within the limit answers the same in any order.
 *
 * <p>The fourth is a reload that keeps the live changes although a check of the new files fails with one of them. In
 * process every kept change the failed check depends on is dropped. Under isolation only the changes the check names
 * itself are known; behind a computed key the configuration tries which change it is, and drops only a change without
 * which fewer checks fail. It may keep a change that the other tier drops, and drops two changes that are valid only
 * together if neither is accepted alone. Each try runs all checks. The tries end after 64, or after the time one
 * request may take, and what the checks have not accepted by then is dropped. The writer lock is held meanwhile. The
 * reload reports every dropped change in both tiers.
 *
 * <h2>What the host checks</h2>
 * The host trusts nothing a worker says. Every outcome is rebuilt against the host's own state: the values conform to
 * the declared types, secret keys stay secret, a check answers with a verdict, a call writes only the keys its
 * function may write, and a trapped outcome carries only a code of the script range with the host's own text for it;
 * the worker's messages, notes and label texts never reach a diagnostic of the host, and a failed worker run is named
 * by the host's code for it. A worker that answers for computed keys the request did not name is accepted only for
 * keys of the state, and each such answer is checked like an asked one.
 *
 * <p>The host cannot check, without running the script again, that the worker's value is the one the script computes. A
 * worker that lies can change a value within its declared type. It cannot make an answer outlive a change: the host
 * decides nothing from the reads a worker reports. That is the limit of this boundary: the worker is confined and
 * cannot reach the host's resources, but its answers are only as correct as the code that runs in it.
 *
 * <h2>State</h2>
 * Every request ships the state of the load: the files, the changed and the removed keys, the quantity types and the
 * load settings, the platform built-ins among them. A script in the worker finds a removed key as absent as one in the
 * process does, and a changed one, also one the files do not define, as part of its section. A state that cannot be
 * shipped answers every request with {@code XINI6007}: one with a live script value that was set, one with more than a
 * million keys and sections, or one with a file the worker's load would not read the same. The state is rebuilt from
 * the whole load for each change, so a change costs time in proportion to the number of keys.
 *
 * <h2>Cost of a change</h2>
 * The answers of a worker are kept for exactly one state of the configuration. Every accepted edit, reload and save
 * starts a new state, so the first read of a computed key after it asks a worker again. For the same reason every
 * check of the configuration runs again in every edit, one request to a worker for each, where the in-process executor
 * runs only the checks the edit reaches. A configuration with many checks that is edited often is cheaper in process;
 * edits made together in one {@code edit} call pay once. To give an order of magnitude: with 1,000 computed keys and
 * 100 checks one edit takes about 9 seconds. The edit holds the writer lock all the time, so other changes wait for it,
 * while reads go on with the state before it and take turns with the checks.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. Executors of one isolation may run requests side by side.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWorkerTask
 * @see IsolationSettings
 */
@ApiStatus.Experimental
public final class XiniIsolation implements ScriptExecutorFactory, AutoCloseable {

    /**
     * Extra time a caller waits beyond the run's own bounds before it gives up on a worker.
     */
    @NotNull
    private static final Duration GRACE = Duration.ofSeconds(1L);

    /**
     * Worker task class.
     */
    @NotNull
    private final Class<? extends XiniWorkerTask> task;

    /**
     * Policy of the task.
     */
    @NotNull
    private final ScriptPolicy policy;

    /**
     * Worker settings.
     */
    @NotNull
    private final IsolationSettings settings;

    /**
     * Whether the first evaluation of a state evaluates every computed key.
     */
    private final boolean evaluateAll;

    /**
     * The pool, once the first request started it.
     */
    @Nullable
    private WorkerPool pool;

    /**
     * Whether {@link #close()} ran.
     */
    private boolean closed;

    /**
     * Number of pools started so far.
     */
    private int starts;

    /**
     * Creates an isolation from its builder.
     *
     * @param builder the builder
     * @param policy the task's policy
     */
    private XiniIsolation(@NotNull final Builder builder, @NotNull final ScriptPolicy policy) {
        this.task = builder.task;
        this.settings = builder.settings;
        this.evaluateAll = builder.evaluateAll;
        this.policy = policy;
    }

    /**
     * Starts a builder with the default task, the default settings, and one round per request.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the policy of the task, which a loader adopts.
     *
     * @return the task's policy
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public ScriptPolicy policy() {
        return this.policy;
    }

    /**
     * Creates the executor of one load; starts no process.
     *
     * @param setup the load's program and policy
     * @return an executor that runs its requests in this isolation's workers
     * @throws NullPointerException if {@code setup} is {@code null}
     * @throws IllegalStateException if the load's policy grants other functions, capabilities or a ceiling than the
     *         task's
     */
    @NotNull
    @Override
    public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
        Objects.requireNonNull(setup, "setup");
        if (!samePolicy(this.policy, setup.policy())) {
            throw new IllegalStateException("the worker task grants differ from the loader's script policy");
        }
        final Duration wallTime = this.settings.wallTime();
        return new IsolatedExecutor(setup.program(), this::submit, wallTime,
                wallTime.plus(this.settings.startTimeout()).plus(GRACE), this.evaluateAll);
    }

    /**
     * Stops the worker pool, if it started. Calling it again does nothing.
     */
    @Override
    public void close() {
        final WorkerPool started;
        synchronized (this) {
            this.closed = true;
            started = this.pool;
            this.pool = null;
        }
        if (started != null) {
            started.close();
        }
    }

    /**
     * Names the task class and the settings, never a path.
     *
     * @return for example {@code XiniIsolation[task=XiniWorkerTask, workers=4, evaluateAll=false]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniIsolation[task=" + this.task.getSimpleName() + ", workers=" + this.settings.workers()
                + ", wallTime=" + this.settings.wallTime() + ", evaluateAll=" + this.evaluateAll + ']';
    }

    /**
     * Counts the worker pools this isolation started.
     *
     * @return {@code 0} before the first script ran, {@code 1} after
     */
    @VisibleForTesting
    synchronized int starts() {
        return this.starts;
    }

    /**
     * Submits one request to the pool, starting it first if needed.
     *
     * @param request the request
     * @param options its options
     * @param sources the map of its sources
     * @param cancellation the caller's cancellation
     * @return the pending result
     * @throws IllegalStateException if the isolation is closed
     */
    @NotNull
    private CompletableFuture<IsolationResult<WorkerResponse>> submit(@NotNull final WorkerRequest request,
                                                                      @NotNull final TaskOptions options,
                                                                      @NotNull final SourceMap sources,
                                                                      @NotNull final Cancellation cancellation) {
        return this.pool().submit(this.task, request, options, sources, cancellation);
    }

    /**
     * Returns the pool, starting it on first use.
     *
     * @return the pool
     * @throws IllegalStateException if the isolation is closed
     */
    @NotNull
    private synchronized WorkerPool pool() {
        if (this.closed) {
            throw new IllegalStateException("the isolation is closed");
        }
        WorkerPool current = this.pool;
        if (current == null) {
            final WorkerSpec.Builder spec = WorkerSpec.java().classPath(classPath(this.task));
            this.settings.customise(spec);
            current = this.settings.configure(WorkerPool.builder(spec.build())).build();
            this.pool = current;
            this.starts++;
        }
        return current;
    }

    /**
     * Builds the default class path of a worker: the task, this module and the facade first, then the host's.
     *
     * @param task the task class
     * @return the class path
     */
    @NotNull
    static ClassPath classPath(@NotNull final Class<?> task) {
        try {
            return ClassPath.containing(task, XiniWorkerTask.class, Xini.class).concat(ClassPath.current());
        } catch (final IllegalArgumentException notOnFiles) {
            // A class that does not come from a file or a jar still loads in the worker if the host's path has it.
            return ClassPath.current();
        }
    }

    /**
     * Compares two policies by what they grant, independent of the order functions were added in.
     *
     * @param task the task's policy
     * @param load the load's policy
     * @return whether both grant the same
     */
    static boolean samePolicy(@NotNull final ScriptPolicy task, @NotNull final ScriptPolicy load) {
        if (task == load) {
            return true;
        }
        if (task.ceiling() != load.ceiling()) {
            return false;
        }
        final Set<?> taskFunctions = Set.copyOf(task.functions().signatures().all());
        final Set<?> loadFunctions = Set.copyOf(load.functions().signatures().all());
        return taskFunctions.equals(loadFunctions) && XiniCapabilities.grants(task)
                .withFunctions(XiniCapabilities.grants(load).functions()).equals(XiniCapabilities.grants(load));
    }

    /**
     * Collects the task, the settings and the round policy of an isolation.
     *
     * <h2>Thread safety</h2>
     * Not thread-safe; a builder belongs to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Worker task class.
         */
        @NotNull
        private Class<? extends XiniWorkerTask> task = XiniWorkerTask.class;

        /**
         * Worker settings.
         */
        @NotNull
        private IsolationSettings settings = IsolationSettings.defaults();

        /**
         * Whether the first evaluation of a state evaluates every computed key.
         */
        private boolean evaluateAll;

        /**
         * Creates a builder with the defaults.
         */
        private Builder() {
        }

        /**
         * Sets the task class the workers run; its policy becomes the policy of every load.
         *
         * @param task a public, concrete subclass with a public no-argument constructor
         * @return this builder
         * @throws NullPointerException if {@code task} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder task(@NotNull final Class<? extends XiniWorkerTask> task) {
            this.task = Objects.requireNonNull(task, "task");
            return this;
        }

        /**
         * Sets the worker settings.
         *
         * @param settings the settings
         * @return this builder
         * @throws NullPointerException if {@code settings} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder settings(@NotNull final IsolationSettings settings) {
            this.settings = Objects.requireNonNull(settings, "settings");
            return this;
        }

        /**
         * Sets whether the first evaluation of a state evaluates every computed key of it in the same round.
         *
         * <p>A configuration that reads many computed keys then needs one round trip instead of one per key; the
         * answers are kept until the state changes. The read that starts the round waits for it, which takes up to one
         * wall time more than the read alone. A key that is not finished by then, or takes longer than an eighth of the
         * wall time, is evaluated when it is read.
         *
         * @param all whether to evaluate every computed key at once; {@code false} by default
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder evaluateAllAfterLoad(final boolean all) {
            this.evaluateAll = all;
            return this;
        }

        /**
         * Builds the isolation and creates one task instance in the host to read its policy.
         *
         * @return a new isolation whose pool has not started
         * @throws IllegalArgumentException if the task class is abstract, not public, or has no public no-argument
         *         constructor, or if its constructor fails
         */
        @NotNull
        public XiniIsolation build() {
            final Class<? extends XiniWorkerTask> type = this.task;
            if (Modifier.isAbstract(type.getModifiers()) || !Modifier.isPublic(type.getModifiers())
                    || (type.getEnclosingClass() != null && !Modifier.isStatic(type.getModifiers()))) {
                throw new IllegalArgumentException("the worker task " + type.getName()
                        + " must be a public, concrete, top-level or static class");
            }
            final XiniWorkerTask instance;
            try {
                instance = type.getConstructor().newInstance();
            } catch (final NoSuchMethodException missing) {
                throw new IllegalArgumentException("the worker task " + type.getName()
                        + " has no public no-argument constructor", missing);
            } catch (final InstantiationException | IllegalAccessException | InvocationTargetException failed) {
                throw new IllegalArgumentException("the worker task " + type.getName() + " cannot be created",
                        failed);
            }
            return new XiniIsolation(this, instance.policy());
        }
    }
}
