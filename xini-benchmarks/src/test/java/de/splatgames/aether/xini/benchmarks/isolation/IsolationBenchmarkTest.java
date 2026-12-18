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

package de.splatgames.aether.xini.benchmarks.isolation;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the isolation benchmarks once outside JMH. The test class path holds class directories, so the managed cache
 * is refused here; the tests prepare it without the strict flag and assert values, never times.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IsolationBenchmarkTest {

    @ParameterizedTest
    @ValueSource(strings = {"none", "managed"})
    @DisplayName("a cold read answers 42 and leaves no worker behind")
    void coldReadReturnsTheAnswer(@NotNull final String aot) throws Exception {
        final IsolationBenchmark.Cold cold = cold(aot);
        try {
            final Set<Long> before = descendants();
            assertThat(new IsolationBenchmark().coldRead(cold)).isEqualTo(42L);
            awaitEnd(startedSince(before));
        } finally {
            cold.tearDown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "managed"})
    @DisplayName("a second read answers 42 on a worker that the teardown ends")
    void secondReadReturnsTheAnswer(@NotNull final String aot) throws Exception {
        final IsolationBenchmark.Cold cold = cold(aot);
        final IsolationBenchmark.Second state = new IsolationBenchmark.Second();
        try {
            final Set<Long> before = descendants();
            state.setUp(cold);
            final List<ProcessHandle> workers = startedSince(before);
            assertThat(workers).isNotEmpty();
            assertThat(new IsolationBenchmark().secondRead(state)).isEqualTo(42L);
            state.tearDown();
            awaitEnd(workers);
        } finally {
            state.tearDown();
            cold.tearDown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "managed"})
    @DisplayName("a warm read answers 42 for every fresh configuration until the teardown ends the worker")
    void warmReadReturnsTheAnswer(@NotNull final String aot) throws Exception {
        final IsolationBenchmark.Cold cold = cold(aot);
        final IsolationBenchmark.Pool state = new IsolationBenchmark.Pool();
        try {
            final Set<Long> before = descendants();
            state.setUp(cold);
            final List<ProcessHandle> workers = startedSince(before);
            assertThat(workers).isNotEmpty();
            for (int i = 0; i < 2; i++) {
                state.load();
                assertThat(new IsolationBenchmark().warmRead(state)).isEqualTo(42L);
            }
            state.tearDown();
            awaitEnd(workers);
        } finally {
            state.tearDown();
            cold.tearDown();
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    @DisplayName("sixteen reads sum to 456 and one read answers 36, with and without one round for all")
    void chattyReadsReturnTheValues(final boolean evaluateAll) {
        final IsolationBenchmark.Chatty state = new IsolationBenchmark.Chatty();
        state.evaluateAll = evaluateAll;
        try {
            state.setUp();
            final IsolationBenchmark benchmark = new IsolationBenchmark();
            state.load();
            assertThat(benchmark.readSixteen(state)).isEqualTo(456L);
            state.load();
            assertThat(benchmark.readOne(state)).isEqualTo(36L);
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("the strict setup of the benchmark refuses a cache that workers cannot use and removes its directory")
    void strictSetupRefusesAnUnusableCache() {
        final IsolationBenchmark.Cold cold = new IsolationBenchmark.Cold();
        cold.aot = "managed";
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(cold::setUp)
                        .withMessageContaining("workers start without the cache"),
                () -> assertThat(cold.directory()).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(cold::cache));
    }

    @Test
    @DisplayName("the teardown removes the cache directory")
    void teardownRemovesTheDirectory() throws IOException, InterruptedException {
        final IsolationBenchmark.Cold cold = cold("managed");
        final Path directory = cold.directory();
        assertThat(directory).isNotNull().isDirectory();
        cold.tearDown();
        assertThat(Files.exists(directory)).isFalse();
    }

    @Test
    @DisplayName("refuses an unknown cache name and tears down harmlessly before setup")
    void refusesUnknownCacheName() {
        final IsolationBenchmark.Second second = new IsolationBenchmark.Second();
        final IsolationBenchmark.Pool pool = new IsolationBenchmark.Pool();
        final IsolationBenchmark.Chatty chatty = new IsolationBenchmark.Chatty();
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> cold("other")),
                () -> assertThatCode(() -> new IsolationBenchmark.Cold().tearDown()).doesNotThrowAnyException(),
                () -> assertThatCode(second::tearDown).doesNotThrowAnyException(),
                () -> assertThatCode(pool::tearDown).doesNotThrowAnyException(),
                () -> assertThatCode(chatty::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(second::config),
                () -> assertThatIllegalStateException().isThrownBy(pool::load),
                () -> assertThatIllegalStateException().isThrownBy(chatty::load));
    }

    /**
     * Prepares the cache state without the strict flag.
     *
     * @param aot the cache name
     * @return the prepared state
     * @throws IOException if the cache directory cannot be created
     * @throws InterruptedException if the thread is interrupted
     */
    @NotNull
    private static IsolationBenchmark.Cold cold(@NotNull final String aot) throws IOException, InterruptedException {
        final IsolationBenchmark.Cold cold = new IsolationBenchmark.Cold();
        cold.aot = aot;
        cold.start(false);
        return cold;
    }

    /**
     * Collects the process ids below this JVM.
     *
     * @return the ids
     */
    @NotNull
    private static Set<Long> descendants() {
        return ProcessHandle.current().descendants().map(ProcessHandle::pid).collect(Collectors.toSet());
    }

    /**
     * Collects the processes below this JVM that an earlier look did not see.
     *
     * @param before the ids of the earlier look
     * @return the new processes
     */
    @NotNull
    private static List<ProcessHandle> startedSince(@NotNull final Set<Long> before) {
        return ProcessHandle.current().descendants().filter(process -> !before.contains(process.pid())).toList();
    }

    /**
     * Waits until every process has ended.
     *
     * @param processes the processes
     * @throws Exception if one does not end within 30 seconds
     */
    private static void awaitEnd(@NotNull final List<ProcessHandle> processes) throws Exception {
        for (final ProcessHandle process : processes) {
            process.onExit().get(60L, TimeUnit.SECONDS);
        }
    }
}
