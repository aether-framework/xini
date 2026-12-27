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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.edit.XiniTransaction;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests how a function handle of a transaction joins the edit it came from.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class ScriptHostEditTest {

    /**
     * Pool with a writing function, a failing writing function, a reading function and a check.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            [pool]
            max: int = 64
            size: int = 8
            mut fn resize(n: int) -> int {
                let old = self.size;
                self.size = n;
                old
            }
            mut fn broken(n: int) -> int {
                self.size = n;
                assert(n < 0, "refused");
                0
            }
            fn limit() -> int = self.max
            check bounds = self.size <= self.max
            """;

    /**
     * Loads the pool with a policy that grants writing below {@code pool}.
     *
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load() {
        return load(ScriptPolicy.allow().allowWritesBelow("pool").build());
    }

    /**
     * Loads the pool with a policy.
     *
     * @param policy the script policy
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final ScriptPolicy policy) {
        return Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini", POOL));
    }

    @Test
    @DisplayName("a mut fn called through tx.function joins the edit and publishes one change with cause EDIT")
    void joinsTransaction() {
        final XiniConfig config = load();
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        config.onChange(seen::add);
        final List<Integer> observed = new ArrayList<>();

        config.edit(tx -> {
            tx.set("pool.max", 100);
            observed.add(tx.function("pool.resize").call(Integer.class, 90));
            observed.add(tx.getInt("pool.size"));
            observed.add(config.getInt("pool.size"));
        });

        assertThat(observed).containsExactly(8, 90, 8);
        assertThat(config.getInt("pool.size")).isEqualTo(90);
        assertThat(config.getInt("pool.max")).isEqualTo(100);
        assertThat(seen).hasSize(1);
        assertThat(seen.getFirst().cause()).isEqualTo(XiniChange.Cause.EDIT);
    }

    @Test
    @DisplayName("a pure fn called through tx.function reads the transaction's earlier writes")
    void pureReadsCandidate() {
        final XiniConfig config = load();
        final List<Integer> observed = new ArrayList<>();

        config.edit(tx -> {
            tx.set("pool.max", 100);
            observed.add(tx.function("pool.limit").call(Integer.class));
        });

        assertThat(observed).containsExactly(100);
    }

    @Test
    @DisplayName("checks run once at commit: a broken check fails the edit with XINI4010 and nothing is published")
    void checksAtCommit() {
        final XiniConfig config = load();
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        config.onChange(seen::add);

        final XiniCheckFailedException refused = assertThatExceptionOfType(XiniCheckFailedException.class)
                .isThrownBy(() -> config.edit(tx -> tx.function("pool.resize").call(Integer.class, 99))).actual();

        assertThat(refused.code()).isEqualTo("XINI4010");
        assertThat(config.getInt("pool.size")).isEqualTo(8);
        assertThat(seen).isEmpty();
    }

    @Test
    @DisplayName("an intermediate state that breaks a check is repaired before the commit and passes")
    void repairedBeforeCommit() {
        final XiniConfig config = load();

        config.edit(tx -> {
            tx.function("pool.resize").call(Integer.class, 99);
            tx.set("pool.max", 128);
        });

        assertThat(config.getInt("pool.size")).isEqualTo(99);
        assertThat(config.getInt("pool.max")).isEqualTo(128);
    }

    @Test
    @DisplayName("a failing call leaves the transaction as before the call, and the callback can continue")
    void failedCallKeepsTransaction() {
        final XiniConfig config = load();
        final List<Object> observed = new ArrayList<>();

        config.edit(tx -> {
            tx.set("pool.max", 100);
            final XiniCallResult failed = tx.function("pool.broken").tryCall(50);
            observed.add(failed.hasErrors());
            observed.add(tx.getInt("pool.size"));
            tx.set("pool.size", 70);
        });

        assertThat(observed).containsExactly(true, 8);
        assertThat(config.getInt("pool.size")).isEqualTo(70);
        assertThat(config.getInt("pool.max")).isEqualTo(100);
    }

    @Test
    @DisplayName("rollback drops the writes of a joined call with the others")
    void rollbackDropsJoinedWrites() {
        final XiniConfig config = load();

        config.edit(tx -> {
            tx.set("pool.max", 100);
            tx.function("pool.resize").call(Integer.class, 90);
            tx.rollback();
        });

        assertThat(config.getInt("pool.size")).isEqualTo(8);
        assertThat(config.getInt("pool.max")).isEqualTo(64);
    }

    @Test
    @DisplayName("a joined call without the host's write grant is XINI5009 and writes nothing")
    void writeGrantPerCall() {
        final XiniConfig config = load(ScriptPolicy.allow().build());
        final List<String> codes = new ArrayList<>();

        config.edit(tx -> codes.add(tx.function("pool.resize").tryCall(9).diagnostics().getFirst().code()));

        assertThat(codes).containsExactly("XINI5009");
        assertThat(config.getInt("pool.size")).isEqualTo(8);
    }

    @Test
    @DisplayName("a handle of the configuration called inside edit is IllegalStateException naming tx.function")
    void outerHandleRefused() {
        final XiniConfig config = load();
        final XiniFunction resize = config.function("pool.resize");

        assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> config.edit(tx -> resize.call(Integer.class, 9)))
                .withMessageContaining("tx.function(path)");
        assertThat(config.getInt("pool.size")).isEqualTo(8);
    }

    /**
     * Pool whose writing function calls the host between a write and a trap.
     */
    @NotNull
    private static final String HOSTED = """
            #xini 1
            #scripts allow
            script {
                extern fn poke() -> long;
            }
            [pool]
            volatile size: int = 8
            label: string = small
            mut fn outer(n: int) -> long {
                self.size = 20;
                let r = host::poke();
                assert(n < 0, "refused");
                r
            }
            mut fn ok() -> long {
                self.size = 30;
                host::poke()
            }
            mut fn inner() -> int { self.size = 40; 0 }
            fn limit() -> int = self.size
            fn asks() -> long = host::poke()
            """;

    /**
     * Loads the hosted pool with the host function running on the calling thread.
     *
     * @param poke the host function
     * @return the configuration
     */
    @NotNull
    private static XiniConfig hosted(@NotNull final HostFunction poke) {
        return Xini.loader().scripts(ScriptPolicy.allow().callerThread().allowWritesBelow("pool")
                        .function(HostSignature.of("poke", FunctionResultType.of(XiniType.LONG)), poke)
                        .build()).build()
                .load(XiniSource.text("app.xini", HOSTED));
    }

    /**
     * Runs a joined call whose host function does something with the transaction, and records what was refused.
     *
     * @param name the function of the hosted pool to call with {@code arguments}
     * @param action what the host function does
     * @param arguments arguments of the call
     * @return the refusal inside the host function, the call's result and the label and size after the edit
     */
    @NotNull
    private static Observed poked(@NotNull final String name, @NotNull final Consumer<XiniTransaction> action,
                                  @NotNull final Object... arguments) {
        final AtomicReference<XiniTransaction> open = new AtomicReference<>();
        final AtomicReference<RuntimeException> refused = new AtomicReference<>();
        final XiniConfig config = hosted(call -> {
            try {
                action.accept(open.get());
            } catch (final RuntimeException failure) {
                refused.set(failure);
                throw failure;
            }
            return HostResult.of(XiniValue.of(1L));
        });
        final AtomicReference<XiniCallResult> result = new AtomicReference<>();
        config.edit(tx -> {
            open.set(tx);
            result.set(tx.function(name).tryCall(arguments));
        });
        return new Observed(refused.get(), result.get(), config.getString("pool.label"), config.getInt("pool.size"));
    }

    /**
     * What a poked call showed.
     *
     * @param refused the exception the host function got, or {@code null}
     * @param result the outcome of the call
     * @param label {@code pool.label} after the edit
     * @param size {@code pool.size} after the edit
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Observed(@Nullable RuntimeException refused, @NotNull XiniCallResult result, @NotNull String label,
                            int size) {
    }

    @Test
    @DisplayName("a host function cannot write through the transaction while a joined call runs, failed or not")
    void hostWriteRefused() {
        final Observed failed = poked("pool.outer", tx -> tx.set("pool.label", "hostwrote"), 1);
        assertThat(failed.label()).isEqualTo("small");
        assertThat(failed.size()).isEqualTo(8);
        assertThat(failed.refused()).isInstanceOf(IllegalStateException.class).hasMessageContaining("mut fn");

        final Observed returned = poked("pool.ok", tx -> tx.set("pool.label", "hostwrote"));
        assertThat(returned.result().hasErrors()).isTrue();
        assertThat(returned.label()).isEqualTo("small");
        assertThat(returned.size()).isEqualTo(8);
    }

    @Test
    @DisplayName("rollback from a host function during a joined call is refused as such, not as XINI3021")
    void hostRollbackRefused() {
        final Observed observed = poked("pool.ok", XiniTransaction::rollback);

        assertThat(observed.refused()).isInstanceOf(IllegalStateException.class);
        assertThat(observed.result().diagnostics().getFirst().code()).isEqualTo("XINI3018");
        assertThat(observed.size()).isEqualTo(8);
    }

    @Test
    @DisplayName("a nested call through the transaction from a host function is IllegalStateException, not a BUG")
    void nestedCallRefused() {
        final List<Consumer<XiniTransaction>> nested = List.of(
                tx -> tx.function("pool.limit").call(Integer.class),
                tx -> tx.function("pool.inner").call(Integer.class));
        for (final Consumer<XiniTransaction> call : nested) {
            final Observed observed = poked("pool.ok", call);
            assertThat(observed.refused()).isInstanceOf(IllegalStateException.class);
            assertThat(observed.result().diagnostics().getFirst().code()).isEqualTo("XINI3018");
            assertThat(observed.size()).isEqualTo(8);
            final Observed pure = poked("pool.asks", call);
            assertThat(pure.refused()).isInstanceOf(IllegalStateException.class);
            assertThat(pure.result().diagnostics().getFirst().code()).isEqualTo("XINI3018");
        }
    }

    @Test
    @DisplayName("a nested call of a configuration handle from a host function is IllegalStateException, not a BUG")
    void nestedConfigurationCallRefused() {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final AtomicReference<RuntimeException> refused = new AtomicReference<>();
        final XiniConfig config = hosted(call -> {
            try {
                target.get().function("pool.limit").call(Integer.class);
            } catch (final RuntimeException failure) {
                refused.set(failure);
                throw failure;
            }
            return HostResult.of(XiniValue.of(1L));
        });
        target.set(config);

        final XiniCallResult result = config.function("pool.asks").tryCall();

        assertThat(refused.get()).isInstanceOf(IllegalStateException.class);
        assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI3018");
    }

    @Test
    @DisplayName("a joined call whose writes the files refuse part-way leaves the transaction as before the call")
    void refusedWritesRestored() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", """
                #xini 1
                #scripts allow
                [pool]
                volatile size: int = 8
                volatile other: int = 0
                fixed: int = 1
                mut fn both(n: int) -> int {
                    self.size = n;
                    self.fixed = n;
                    0
                }
                """).writable("app.xini", false);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWritesBelow("pool").build()).build()
                .load(XiniSource.memory(files, "app.xini"));
        final List<Object> observed = new ArrayList<>();

        final XiniEditResult edited = config.tryEdit(tx -> {
            tx.set("pool.other", 5);
            observed.add(tx.function("pool.both").tryCall(9).diagnostics().getFirst().code());
            observed.add(tx.getInt("pool.size"));
            observed.add(tx.getInt("pool.other"));
        });

        assertThat(observed).containsExactly("XINI3021", 8, 5);
        assertThat(edited.hasErrors()).isFalse();
        assertThat(edited.changedPaths()).containsExactly(XiniPath.parse("pool.other"));
        assertThat(config.getInt("pool.size")).isEqualTo(8);
    }

    @Test
    @DisplayName("tryEdit returns the failure of a joined call that escaped the callback, writing or not")
    void tryEditReturnsJoinedFailure() {
        final XiniConfig config = load();

        final XiniEditResult writing = config.tryEdit(tx -> tx.function("pool.broken").call(Integer.class, 50));
        final XiniEditResult refused = config.tryEdit(tx -> tx.function("pool.limit").call(Integer.class, 1));

        assertThat(writing.hasErrors()).isTrue();
        assertThat(refused.hasErrors()).isTrue();
        assertThat(config.getInt("pool.size")).isEqualTo(8);
    }

    @Test
    @DisplayName("a transaction handle is confined: after the callback and on another thread it is refused")
    void transactionHandleConfined() throws InterruptedException {
        final XiniConfig config = load();
        final AtomicReference<XiniFunction> kept = new AtomicReference<>();
        final AtomicReference<Throwable> other = new AtomicReference<>();

        config.edit(tx -> {
            kept.set(tx.function("pool.limit"));
            final Thread thread = new Thread(() -> {
                try {
                    kept.get().call(Integer.class);
                } catch (final IllegalStateException refused) {
                    other.set(refused);
                }
            });
            thread.start();
            try {
                thread.join(30_000L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(other.get()).isInstanceOf(IllegalStateException.class);
        final XiniFunction late = kept.get();
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> late.call(Integer.class));
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(late::isCurrent);
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(late::renew);
    }

    @Test
    @DisplayName("a handle of a nested edit and a renewed handle write into the same transaction")
    void nestedEditAndRenew() {
        final XiniConfig config = load();
        final List<Integer> observed = new ArrayList<>();

        config.edit(tx -> config.edit(nested -> {
            tx.set("pool.max", 100);
            final XiniFunction resize = nested.function("pool.resize").renew();
            resize.call(Integer.class, 90);
            observed.add(tx.getInt("pool.size"));
            observed.add(config.getInt("pool.size"));
        }));

        assertThat(observed).containsExactly(90, 8);
        assertThat(config.getInt("pool.size")).isEqualTo(90);
    }

    @Test
    @DisplayName("a change waiting for a long edit is not failed by a short joined call")
    void waiterSurvivesShortJoinedCall() throws InterruptedException {
        final CountDownLatch waiting = new CountDownLatch(1);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().callerThread().allowWritesBelow("pool")
                        .function(HostSignature.of("poke", FunctionResultType.of(XiniType.LONG)), call -> {
                            sleep(200L);
                            return HostResult.of(XiniValue.of(1L));
                        }).build())
                .limits(XiniLimits.defaults().withScriptDeadline(Duration.ofSeconds(2L))).build()
                .load(XiniSource.text("app.xini", HOSTED));
        final AtomicReference<RuntimeException> failed = new AtomicReference<>();
        final Thread writer = new Thread(() -> {
            waiting.countDown();
            try {
                config.set("pool.label", "later");
            } catch (final RuntimeException refused) {
                failed.set(refused);
            }
        });

        config.edit(tx -> {
            writer.start();
            await(waiting);
            // the waiter gives up its first try 500 ms after it starts, which lands inside the 200 ms call
            sleep(400L);
            tx.function("pool.ok").call(Long.class);
        });
        writer.join(30_000L);

        assertThat(writer.isAlive()).isFalse();
        assertThat(failed.get()).isNull();
        assertThat(config.getString("pool.label")).isEqualTo("later");
    }

    /**
     * Sleeps, keeping an interrupt.
     *
     * @param millis how long
     */
    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Waits for a latch, keeping an interrupt.
     *
     * @param latch the latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(30L, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
