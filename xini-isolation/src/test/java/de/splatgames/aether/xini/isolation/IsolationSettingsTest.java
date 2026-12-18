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
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.pool.RecyclePolicy;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable isolation settings and framework delegation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IsolationSettingsTest {

    /**
     * Pins deterministic default settings and their payload-free summary.
     */
    @Test
    void exposesDeterministicDefaults() {
        final IsolationSettings settings = IsolationSettings.defaults();

        assertThat(settings.workers()).isEqualTo(1);
        assertThat(settings.maxQueued()).isEqualTo(1_024);
        assertThat(settings.heapBytes()).isEqualTo(268_435_456L);
        assertThat(settings.metaspaceBytes()).isEqualTo(67_108_864L);
        assertThat(settings.wallTime()).isEqualTo(Duration.ofSeconds(10));
        assertThat(settings.startTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(settings.maxFrameBytes()).isEqualTo(16_777_216);
        assertThat(settings.recycleAfterTasks()).isEqualTo(1_000);
        assertThat(settings.limits().directMemoryBytes()).isEqualTo(16_777_216L);
        assertThat(settings.toString()).isEqualTo("IsolationSettings[workers=1, maxQueued=1024, "
                + "heapBytes=268435456, metaspaceBytes=67108864, wallTime=PT10S, startTimeout=PT10S, "
                + "maxFrameBytes=16777216, recycleAfterTasks=1000, workerSpec=default]");
    }

    /**
     * Accepts each XINI-owned bound and rejects the adjacent invalid value.
     */
    @Test
    void validatesCapacityBounds() {
        assertThat(IsolationSettings.defaults().withWorkers(1).workers()).isEqualTo(1);
        assertThat(IsolationSettings.defaults().withWorkers(1_024).workers()).isEqualTo(1_024);
        assertThatIllegalArgumentException().isThrownBy(() -> IsolationSettings.defaults().withWorkers(0));
        assertThatIllegalArgumentException().isThrownBy(() -> IsolationSettings.defaults().withWorkers(1_025));
        assertThat(IsolationSettings.defaults().withMaxQueued(0).maxQueued()).isZero();
        assertThat(IsolationSettings.defaults().withMaxQueued(1_000_000).maxQueued()).isEqualTo(1_000_000);
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withMaxQueued(1_000_001));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withRecycleAfterTasks(0));
    }

    /**
     * Delegates process limits to the framework and preserves all selected values.
     */
    @Test
    void delegatesFiniteProcessLimits() {
        final IsolationSettings settings = IsolationSettings.defaults()
                .withHeapBytes(16_777_216L)
                .withMetaspaceBytes(16_777_216L)
                .withWallTime(Duration.ofNanos(1))
                .withStartTimeout(Duration.ofNanos(1))
                .withMaxFrameBytes(1_024);

        assertThat(settings.limits().heapBytes()).isEqualTo(16_777_216L);
        assertThat(settings.limits().metaspaceBytes()).isEqualTo(16_777_216L);
        assertThat(settings.limits().wallTime()).isEqualTo(Duration.ofNanos(1));
        assertThat(settings.limits().startTimeout()).isEqualTo(Duration.ofNanos(1));
        assertThat(settings.limits().maxFrameBytes()).isEqualTo(1_024);
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withHeapBytes(16_777_215L));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withMetaspaceBytes(16_777_215L));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withWallTime(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withStartTimeout(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IsolationSettings.defaults().withMaxFrameBytes(1_023));
    }

    /**
     * Preserves the framework's age and heap recycling triggers with the XINI task threshold.
     */
    @Test
    void retainsDefaultAgeAndHeapRecyclingTriggers() {
        final RecyclePolicy policy = IsolationSettings.defaults().recyclePolicy();

        assertThat(policy.maxTasks()).isEqualTo(1_000);
        assertThat(policy.maxAge()).isEqualTo(Duration.ofMinutes(30));
        assertThat(policy.heapFraction()).hasValue(0.75D);
    }

    /**
     * Invokes a replacement customiser after installing settings and mutates the supplied pool builder in place.
     */
    @Test
    void appliesBuildersInDocumentedOrder() {
        final AtomicInteger calls = new AtomicInteger();
        final IsolationLimits customLimits = IsolationLimits.defaults().withHeapBytes(48L << 20);
        final IsolationSettings settings = IsolationSettings.defaults().withHeapBytes(32L << 20)
                .withWorkers(2).withMaxQueued(3).withWorkerSpec(builder -> {
                    assertThat(builder).isNotNull();
                    calls.incrementAndGet();
                    builder.limits(customLimits);
                });
        final WorkerSpec.Builder worker = WorkerSpec.java().classPath(ClassPath.current());
        settings.customise(worker);
        final WorkerPool.Builder pool = WorkerPool.builder(worker.build());

        assertThat(calls).hasValue(1);
        assertThat(worker.build().limits()).isEqualTo(customLimits);
        assertThat(settings.configure(pool)).isSameAs(pool);
    }

    /**
     * Compares customisers by identity while excluding them from the hash.
     */
    @Test
    void usesIdentityEqualityForCustomisers() {
        final Consumer<WorkerSpec.Builder> first = ignored -> {
        };
        final Consumer<WorkerSpec.Builder> second = ignored -> {
        };
        final IsolationSettings left = IsolationSettings.defaults().withWorkerSpec(first);
        final IsolationSettings same = IsolationSettings.defaults().withWorkerSpec(first);
        final IsolationSettings different = IsolationSettings.defaults().withWorkerSpec(second);

        assertThat(IsolationSettings.defaults()).isEqualTo(IsolationSettings.defaults());
        assertThat(left).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(left).isNotEqualTo(different);
        assertThat(left.hashCode()).isEqualTo(different.hashCode());
        assertThat(left.toString()).endsWith("workerSpec=custom]");
    }

    /**
     * Rejects null reference inputs at the public and package seams.
     */
    @Test
    void rejectsNullInputs() {
        assertThatNullPointerException().isThrownBy(() -> IsolationSettings.defaults().withWallTime(null));
        assertThatNullPointerException().isThrownBy(() -> IsolationSettings.defaults().withStartTimeout(null));
        assertThatNullPointerException().isThrownBy(() -> IsolationSettings.defaults().withWorkerSpec(null));
        assertThatNullPointerException().isThrownBy(() -> IsolationSettings.defaults().customise(null));
        assertThatNullPointerException().isThrownBy(() -> IsolationSettings.defaults().configure(null));
    }
}
