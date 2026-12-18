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

import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.pool.RecyclePolicy;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Configures isolated worker JVM resources, capacity and recycling.
 *
 * <p>The ten-second wall-time default is a hard process backstop. It bounds a whole worker run,
 * the load of the files and the evaluation together, less a small margin the host needs to stop the worker. The script
 * deadline of the loader bounds the evaluation alone. Finite heap, metaspace and frame limits delegate
 * validation to the process framework.
 *
 * <p>A final worker-spec customiser supports host-specific class paths and launch details. It runs after these settings
 * install their limits and may deliberately replace them. Repeated calls to {@link #withWorkerSpec(Consumer)} replace,
 * rather than compose, the prior customiser.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=isolationSettings :
 * final IsolationSettings settings = IsolationSettings.defaults()
 *         .withWorkers(2)
 *         .withHeapBytes(512L * 1024 * 1024)
 *         .withWallTime(Duration.ofSeconds(30));
 * final long seconds = settings.wallTime().toSeconds();
 * return settings.workers() + " workers, " + seconds + " s";   // 2 workers, 30 s
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Equality</h2>
 * Limits and scalar settings compare structurally. The customiser compares by identity because arbitrary consumers have
 * no structural equality. It is excluded from the deterministic hash, so unequal settings may intentionally share a
 * hash.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. Thread safety of applying a customiser follows the supplied consumer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class IsolationSettings {

    /**
     * Greatest number of simultaneously active worker JVMs.
     */
    public static final int MAX_WORKERS = 1_024;

    /**
     * Greatest number of tasks waiting for a worker.
     */
    public static final int MAX_QUEUED = 1_000_000;

    /**
     * Default worker count.
     */
    private static final int DEFAULT_WORKERS = 1;

    /**
     * Default waiting task count.
     */
    private static final int DEFAULT_MAX_QUEUED = 1_024;

    /**
     * Default completed-task recycle count.
     */
    private static final int DEFAULT_RECYCLE_AFTER_TASKS = 1_000;

    /**
     * Shared no-op worker-spec customiser.
     */
    @NotNull
    private static final Consumer<WorkerSpec.Builder> NO_CUSTOMISER = IsolationSettings::ignoreCustomiser;

    /**
     * Implements the shared no-op worker customiser.
     *
     * @param ignored unused worker specification builder
     */
    private static void ignoreCustomiser(@NotNull final WorkerSpec.Builder ignored) {
        // Deliberately empty.
    }

    /**
     * Shared default settings.
     */
    @NotNull
    private static final IsolationSettings DEFAULTS = new IsolationSettings(
            IsolationLimits.defaults().withWallTime(Duration.ofSeconds(10)), DEFAULT_WORKERS, DEFAULT_MAX_QUEUED,
            DEFAULT_RECYCLE_AFTER_TASKS, NO_CUSTOMISER);

    /**
     * Process resource and timeout limits.
     */
    @NotNull
    private final IsolationLimits limits;

    /**
     * Maximum active workers.
     */
    private final int workers;

    /**
     * Maximum queued tasks.
     */
    private final int maxQueued;

    /**
     * Completed-task recycle threshold.
     */
    private final int recycleAfterTasks;

    /**
     * Host-specific worker builder customiser.
     */
    @NotNull
    private final Consumer<? super WorkerSpec.Builder> customiser;

    /**
     * Stores validated immutable settings.
     *
     * @param limits process limits
     * @param workers maximum workers
     * @param maxQueued maximum queued tasks
     * @param recycleAfterTasks completed-task recycle threshold
     * @param customiser worker builder customiser
     * @throws NullPointerException if {@code limits} or {@code customiser} is {@code null}
     */
    private IsolationSettings(@NotNull final IsolationLimits limits, final int workers, final int maxQueued,
                              final int recycleAfterTasks,
                              @NotNull final Consumer<? super WorkerSpec.Builder> customiser) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.workers = workers;
        this.maxQueued = maxQueued;
        this.recycleAfterTasks = recycleAfterTasks;
        this.customiser = Objects.requireNonNull(customiser, "customiser");
    }

    /**
     * Returns the shared defaults: one worker, 1,024 queued tasks, 256 MiB heap, 64 MiB metaspace, ten-second start and
     * wall timeouts, 16 MiB frames and recycling after 1,000 tasks, 30 minutes, or heap use above 75 percent.
     *
     * @return shared immutable defaults
     */
    @NotNull
    @Contract(pure = true)
    public static IsolationSettings defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the maximum active worker count.
     *
     * @return value from one through {@link #MAX_WORKERS}
     */
    public @Range(from = 1, to = MAX_WORKERS) int workers() {
        return this.workers;
    }

    /**
     * Returns a copy with another active-worker bound.
     *
     * @param workers value from one through {@link #MAX_WORKERS}
     * @return new settings
     * @throws IllegalArgumentException if {@code workers} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationSettings withWorkers(@Range(from = 1, to = MAX_WORKERS) final int workers) {
        if (workers < 1 || workers > MAX_WORKERS) {
            throw new IllegalArgumentException("workers must be in [1, 1024]");
        }
        return new IsolationSettings(this.limits, workers, this.maxQueued, this.recycleAfterTasks, this.customiser);
    }

    /**
     * Returns the maximum number of queued tasks.
     *
     * @return value from zero through {@link #MAX_QUEUED}
     */
    public @Range(from = 0, to = MAX_QUEUED) int maxQueued() {
        return this.maxQueued;
    }

    /**
     * Returns a copy with another waiting-task bound.
     *
     * @param tasks value from zero through {@link #MAX_QUEUED}
     * @return new settings
     * @throws IllegalArgumentException if {@code tasks} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationSettings withMaxQueued(@Range(from = 0, to = MAX_QUEUED) final int tasks) {
        if (tasks < 0 || tasks > MAX_QUEUED) {
            throw new IllegalArgumentException("maxQueued must be in [0, 1000000]");
        }
        return new IsolationSettings(this.limits, this.workers, tasks, this.recycleAfterTasks, this.customiser);
    }

    /**
     * Returns the worker heap bound in bytes.
     *
     * @return at least 16 MiB
     */
    public long heapBytes() {
        return this.limits.heapBytes();
    }

    /**
     * Returns a copy with another worker heap bound.
     *
     * @param bytes heap bytes, at least 16 MiB
     * @return new settings
     * @throws IllegalArgumentException if {@code bytes} lies outside the framework's range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationSettings withHeapBytes(final long bytes) {
        return this.withLimits(this.limits.withHeapBytes(bytes));
    }

    /**
     * Returns the worker metaspace bound in bytes.
     *
     * @return at least 16 MiB
     */
    public long metaspaceBytes() {
        return this.limits.metaspaceBytes();
    }

    /**
     * Returns a copy with another worker metaspace bound.
     *
     * @param bytes metaspace bytes, at least 16 MiB
     * @return new settings
     * @throws IllegalArgumentException if {@code bytes} lies outside the framework's range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationSettings withMetaspaceBytes(final long bytes) {
        return this.withLimits(this.limits.withMetaspaceBytes(bytes));
    }

    /**
     * Returns the hard wall-time backstop for one task, the load of the files included.
     *
     * @return positive finite duration
     */
    @NotNull
    public Duration wallTime() {
        return this.limits.wallTime();
    }

    /**
     * Returns a copy with another positive hard wall-time backstop.
     *
     * <p>It covers the load of the files in the worker as well as the evaluation, so leave room for both above the
     * script deadline of the loader.
     *
     * @param wallTime positive finite duration
     * @return new settings
     * @throws NullPointerException if {@code wallTime} is {@code null}
     * @throws IllegalArgumentException if {@code wallTime} lies outside the framework's range
     */
    @NotNull
    public IsolationSettings withWallTime(@NotNull final Duration wallTime) {
        return this.withLimits(this.limits.withWallTime(Objects.requireNonNull(wallTime, "wallTime")));
    }

    /**
     * Returns the worker start timeout.
     *
     * @return positive finite duration
     */
    @NotNull
    public Duration startTimeout() {
        return this.limits.startTimeout();
    }

    /**
     * Returns a copy with another positive worker start timeout.
     *
     * @param timeout positive finite duration
     * @return new settings
     * @throws NullPointerException if {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} lies outside the framework's range
     */
    @NotNull
    public IsolationSettings withStartTimeout(@NotNull final Duration timeout) {
        return this.withLimits(this.limits.withStartTimeout(Objects.requireNonNull(timeout, "timeout")));
    }

    /**
     * Returns the greatest framed transport payload in bytes.
     *
     * @return value from 1,024 bytes through 1 GiB
     */
    public int maxFrameBytes() {
        return this.limits.maxFrameBytes();
    }

    /**
     * Returns a copy with another framed transport payload bound.
     *
     * @param bytes value from 1,024 bytes through 1 GiB
     * @return new settings
     * @throws IllegalArgumentException if {@code bytes} lies outside the framework's range
     */
    @NotNull
    public IsolationSettings withMaxFrameBytes(final int bytes) {
        return this.withLimits(this.limits.withMaxFrameBytes(bytes));
    }

    /**
     * Returns the completed-task recycle threshold.
     *
     * @return positive threshold
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int recycleAfterTasks() {
        return this.recycleAfterTasks;
    }

    /**
     * Returns a copy with another positive completed-task recycle threshold.
     *
     * @param tasks positive threshold
     * @return new settings
     * @throws IllegalArgumentException if {@code tasks} is below one
     */
    @NotNull
    public IsolationSettings withRecycleAfterTasks(
            @Range(from = 1, to = Integer.MAX_VALUE) final int tasks) {
        if (tasks < 1) {
            throw new IllegalArgumentException("recycleAfterTasks must be positive");
        }
        return new IsolationSettings(this.limits, this.workers, this.maxQueued, tasks, this.customiser);
    }

    /**
     * Returns a copy whose final worker-spec customiser replaces the prior one.
     *
     * <p>A worker starts without an ahead-of-time cache unless the customiser sets one. A cache shortens the first read
     * of a new isolation: in a measurement on an Intel Core i5-13600K under Linux, loading a small file and reading one
     * computed key took 149 ms with a trained cache and 481 ms without. Reads of a running worker gain nothing.
     *
     * @param customiser consumer invoked after limits and host class path are installed
     * @return new settings
     * @throws NullPointerException if {@code customiser} is {@code null}
     */
    @NotNull
    public IsolationSettings withWorkerSpec(
            @NotNull final Consumer<? super WorkerSpec.Builder> customiser) {
        return new IsolationSettings(this.limits, this.workers, this.maxQueued, this.recycleAfterTasks,
                Objects.requireNonNull(customiser, "customiser"));
    }

    /**
     * Returns process limits for the sibling isolation facade.
     *
     * @return immutable process limits
     */
    @NotNull
    IsolationLimits limits() {
        return this.limits;
    }

    /**
     * Installs limits and then invokes the host customiser.
     *
     * @param builder worker specification builder
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    void customise(@NotNull final WorkerSpec.Builder builder) {
        final WorkerSpec.Builder checked = Objects.requireNonNull(builder, "builder");
        checked.limits(this.limits);
        this.customiser.accept(checked);
    }

    /**
     * Applies capacity and recycle policy to a worker-pool builder.
     *
     * <p>The task threshold comes from these settings. The age and heap triggers retain the framework defaults.
     *
     * @param builder worker-pool builder
     * @return the same builder, after mutation
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    @NotNull
    WorkerPool.Builder configure(@NotNull final WorkerPool.Builder builder) {
        final WorkerPool.Builder checked = Objects.requireNonNull(builder, "builder");
        return checked.maxWorkers(this.workers).maxQueued(this.maxQueued).recycle(this.recyclePolicy());
    }

    /**
     * Returns the configured task threshold with the framework's age and heap defaults.
     *
     * @return complete policy supplied to a worker-pool builder
     */
    @NotNull
    RecyclePolicy recyclePolicy() {
        return RecyclePolicy.afterTasks(this.recycleAfterTasks).orAge(Duration.ofMinutes(30))
                .orHeapAbove(RecyclePolicy.defaults().heapFraction().orElseThrow());
    }

    /**
     * Returns a copy retaining scalar settings and the customiser with another process limit value.
     *
     * @param limits replacement limits
     * @return new settings
     */
    @NotNull
    private IsolationSettings withLimits(@NotNull final IsolationLimits limits) {
        return new IsolationSettings(limits, this.workers, this.maxQueued, this.recycleAfterTasks, this.customiser);
    }

    /**
     * Compares limits and scalar settings structurally and the customiser by identity.
     *
     * @param other value to compare
     * @return whether all settings and the exact consumer are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final IsolationSettings that)) {
            return false;
        }
        return this.workers == that.workers && this.maxQueued == that.maxQueued
                && this.recycleAfterTasks == that.recycleAfterTasks && this.limits.equals(that.limits)
                && this.customiser == that.customiser;
    }

    /**
     * Hashes deterministic settings while deliberately excluding the identity-only customiser.
     *
     * @return deterministic hash of limits and scalar settings
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.limits, this.workers, this.maxQueued, this.recycleAfterTasks);
    }

    /**
     * Returns complete numeric settings and only whether a custom worker specification exists.
     *
     * @return bounded non-sensitive settings summary
     */
    @NotNull
    @Override
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        return "IsolationSettings[workers=" + this.workers + ", maxQueued=" + this.maxQueued + ", heapBytes="
                + this.heapBytes() + ", metaspaceBytes=" + this.metaspaceBytes() + ", wallTime=" + this.wallTime()
                + ", startTimeout=" + this.startTimeout() + ", maxFrameBytes=" + this.maxFrameBytes()
                + ", recycleAfterTasks=" + this.recycleAfterTasks + ", workerSpec="
                + (this.customiser == NO_CUSTOMISER ? "default" : "custom") + ']';
    }
}
