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
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the layout of the write group, keeps the secret marker out of its expectations, and proves that readers
 * on other threads see a configuration before or after a {@code mut fn} call, never between.
 *
 * <p>The directory cases of {@code script/writes} run with every script group. They cover every static rule of a
 * key write with its diagnostic, the write capability granted, absent and restricted to path prefixes, volatile and
 * persistent targets, the commit of all writes of a call, the rollback on a trap, a limit, a returned {@code Err}
 * and a failed check, nested {@code mut fn} calls, reads of the writes inside the call, and the invalidation of
 * computed values after a commit but not after a rollback. Their kind {@code state} runs the calls of the case
 * through the facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptWritesConformanceTest {

    /**
     * Kinds the group may use.
     */
    private static final Set<String> KINDS = Set.of(ScriptSnapshots.DIAGNOSTICS, StateSnapshots.STATE);

    /**
     * Number of calls the writer makes while the readers read.
     */
    private static final int CALLS = 200;

    /**
     * Number of reading threads.
     */
    private static final int READERS = 3;

    /**
     * Bound of every wait of the concurrency test, far above the work it waits for.
     */
    private static final long WAIT_SECONDS = 60;

    /**
     * File whose writing function moves one unit from {@code x} to {@code y}, so the sum stays ten in every state.
     */
    private static final String SHIFT = """
            #xini 1
            #scripts allow
            [a]
            x: int = 1000
            y: int = -990
            sum: int = ${ self.x + self.y }
            mut fn shift() {
              self.x = self.x - 1;
              self.y = self.y + 1;
            }
            """;

    /**
     * Creates the test instance.
     */
    ScriptWritesConformanceTest() {
    }

    /**
     * Requires the write group to hold its directory cases.
     */
    @Test
    @DisplayName("the write group holds its directory cases")
    void writesLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("writes"), 0, 44, KINDS)).isEmpty();
    }

    /**
     * Keeps the marker out of every expectation, and requires the group to carry it in a source.
     */
    @Test
    @DisplayName("no expectation of the write group shows the secret marker its sources hold")
    void secretsStayMasked() {
        final ScriptGroups.MarkerScan scan = ScriptGroups.scanMarker(ScriptGroups.root().resolve("writes"),
                AuditLeaks.MARKER);
        assertThat(scan.leaks()).isEmpty();
        assertThat(scan.sources()).isNotEmpty();
    }

    /**
     * Two runs that differ only in the secret give the same state text.
     */
    @Test
    @DisplayName("the state of a secret write is the same whatever the secret holds")
    void stateMasksSecrets() {
        final CaseHost host = CaseHost.parse(Json.parse("""
                {"ceiling":"allow","writes":true,"calls":[{"function":"a.rotate","arguments":[]}]}
                """), "fixture");

        final String first = state(secretFile("old-one", "new-one"), host);
        final String second = state(secretFile("other-old", "other-new-value"), host);

        assertThat(first).isEqualTo("""
                call a.rotate() = none
                  a.pw = ***
                  unsaved a.pw
                """).isEqualTo(second);
    }

    /**
     * Readers on other threads see the state before or after each call: the sum of both written keys stays ten.
     *
     * @throws InterruptedException if the test thread is interrupted while it waits
     */
    @Test
    @DisplayName("readers on other threads see a state before or after a call, never between")
    void readersSeeBeforeOrAfter() throws InterruptedException {
        final CaseHost host = CaseHost.parse(Json.parse("{\"ceiling\":\"allow\",\"writes\":true}"), "fixture");
        final XiniConfig config = StateSnapshots.load(
                Map.of("input.xini", SHIFT.getBytes(StandardCharsets.UTF_8)), "input.xini", XiniLevel.XINI,
                XiniProfile.INI_1, host);
        assertThat(config).isNotNull();
        final XiniFunction shift = config.function("a.shift");
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicBoolean finished = new AtomicBoolean();
        final CountDownLatch started = new CountDownLatch(READERS);
        final CountDownLatch readAfter = new CountDownLatch(READERS);
        final ConcurrentLinkedQueue<String> seen = new ConcurrentLinkedQueue<>();
        final Set<Integer> distinct = ConcurrentHashMap.newKeySet();
        final List<Thread> readers = new ArrayList<>();
        for (int index = 0; index < READERS; index++) {
            final Thread reader = new Thread(() -> {
                boolean counted = false;
                try {
                    while (!done.get()) {
                        final boolean after = finished.get();
                        final XiniSnapshot snapshot = config.snapshot();
                        final int x = snapshot.getInt("a.x");
                        final int y = snapshot.getInt("a.y");
                        final int sum = config.getInt("a.sum");
                        distinct.add(x);
                        if (x + y != 10 || sum != 10) {
                            seen.add("x=" + x + " y=" + y + " sum=" + sum);
                        }
                        started.countDown();
                        if (after && !counted) {
                            counted = true;
                            readAfter.countDown();
                        }
                    }
                } catch (final Throwable thrown) {
                    seen.add(thrown.getClass().getSimpleName() + ": " + thrown.getMessage());
                }
            }, "writes-reader-" + index);
            reader.setDaemon(true);
            readers.add(reader);
            reader.start();
        }
        try {
            assertThat(started.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("readers started").isTrue();
            for (int call = 0; call < CALLS; call++) {
                assertThat(shift.tryCall().hasErrors()).as("call %s", call).isFalse();
            }
            finished.set(true);
            assertThat(readAfter.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("readers read after the last call")
                    .isTrue();
        } finally {
            done.set(true);
            for (final Thread reader : readers) {
                reader.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
            }
        }

        for (final Thread reader : readers) {
            assertThat(reader.isAlive()).as(reader.getName()).isFalse();
        }
        assertThat(seen).as("states between two writes or failures of a reader").isEmpty();
        assertThat(distinct).as("the readers saw the configuration before and after the calls")
                .contains(1000, 1000 - CALLS).hasSizeGreaterThan(1);
        assertThat(config.getInt("a.x")).isEqualTo(1000 - CALLS);
        assertThat(config.getInt("a.y")).isEqualTo(-990 + CALLS);
    }

    /**
     * Builds a file with a secret key and a secret function that replaces it.
     *
     * @param before secret text before the call, after the marker
     * @param after secret text the function writes, after the marker
     * @return file text
     */
    @NotNull
    private static String secretFile(@NotNull final String before, @NotNull final String after) {
        return "#xini 1\n#scripts allow\n[a]\nsecret pw = \"" + AuditLeaks.MARKER + before + "\"\n"
                + "secret mut fn rotate() {\n  self.pw = \"" + AuditLeaks.MARKER + after + "\";\n}\n";
    }

    /**
     * Renders the state snapshot of a one-file load.
     *
     * @param file file text
     * @param host case host
     * @return snapshot text
     */
    @NotNull
    private static String state(@NotNull final String file, @NotNull final CaseHost host) {
        return StateSnapshots.state(Map.of("input.xini", file.getBytes(StandardCharsets.UTF_8)), "input.xini",
                XiniLevel.XINI, XiniProfile.INI_1, host);
    }
}
