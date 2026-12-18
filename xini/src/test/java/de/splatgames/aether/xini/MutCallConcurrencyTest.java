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
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests how a {@code mut fn} called from Java waits for the writer lock of its configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class MutCallConcurrencyTest {

    /**
     * Pool with one writing function.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            [pool]
            volatile current: int = 0
            mut fn resize(n: int) -> int {
                let old = self.current;
                self.current = n;
                old
            }
            """;

    /**
     * Pool whose writing function calls a function of the host after its first write.
     */
    @NotNull
    private static final String HOSTED = """
            #xini 1
            #scripts allow
            script {
              extern fn poke(n: long) -> long;
            }
            [pool]
            volatile current: int = 0
            volatile label: string = "small"
            mut fn resize(n: int) -> long {
                self.current = n;
                host::poke(1)
            }
            """;

    /**
     * Loads the hosted pool with every write granted and the given function of the host.
     *
     * @param policy the policy to add the function to
     * @param poke the function of the host
     * @return the configuration
     */
    @NotNull
    private static XiniConfig hosted(@NotNull final ScriptPolicy.Builder policy, @NotNull final HostFunction poke) {
        return Xini.loader().scripts(policy.allowWrites()
                        .function(HostSignature.of("poke", FunctionResultType.of(XiniType.LONG), XiniType.LONG), poke)
                        .build())
                .limits(XiniLimits.defaults().withScriptDeadline(Duration.ofMillis(300L))).build()
                .load(XiniSource.text("app.xini", HOSTED));
    }

    /**
     * Loads the pool with a short deadline and every write granted.
     *
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load() {
        return Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build())
                .limits(XiniLimits.defaults().withScriptDeadline(Duration.ofMillis(300L))).build()
                .load(XiniSource.text("app.xini", POOL));
    }

    /**
     * Holds the writer lock of a configuration on another thread until released.
     *
     * @param config the configuration
     * @param held counted down once the lock is held
     * @param release awaited before the lock is let go
     * @return the started thread
     */
    @NotNull
    private static Thread holder(@NotNull final XiniConfig config, @NotNull final CountDownLatch held,
                                 @NotNull final CountDownLatch release) {
        final Thread thread = new Thread(() -> config.edit(transaction -> {
            held.countDown();
            try {
                release.await(60L, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }), "writer-holder");
        thread.start();
        return thread;
    }

    @Test
    @DisplayName("a call that cannot take the writer lock by its deadline fails with XINI3015 and changes nothing")
    void lockBusy() throws InterruptedException {
        final XiniConfig config = load();
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread thread = holder(config, held, release);
        try {
            assertThat(held.await(60L, TimeUnit.SECONDS)).isTrue();

            final XiniCallResult result = config.function("pool.resize").tryCall(5);

            assertThat(result.hasErrors()).isTrue();
            assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI3015");
            assertThat(result.failure()).isNotNull();
            assertThat(result.failure().kind()).isEqualTo(ScriptFailure.Kind.DEADLINE);
        } finally {
            release.countDown();
            thread.join(60_000L);
        }
        assertThat(thread.isAlive()).isFalse();
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a call interrupted while it waits fails with XINI3016 and keeps the interrupt flag")
    void interrupted() throws InterruptedException {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build())
                .limits(XiniLimits.defaults().withScriptDeadline(Duration.ofSeconds(20L))).build()
                .load(XiniSource.text("app.xini", POOL));
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread thread = holder(config, held, release);
        final AtomicReference<XiniCallResult> result = new AtomicReference<>();
        final AtomicReference<Boolean> flag = new AtomicReference<>();
        final Thread caller = new Thread(() -> {
            result.set(config.function("pool.resize").tryCall(5));
            flag.set(Thread.currentThread().isInterrupted());
        }, "caller");
        try {
            assertThat(held.await(60L, TimeUnit.SECONDS)).isTrue();
            caller.start();
            caller.interrupt();
            caller.join(60_000L);
        } finally {
            release.countDown();
            thread.join(60_000L);
        }
        assertThat(caller.isAlive()).isFalse();
        assertThat(result.get().diagnostics().getFirst().code()).isEqualTo("XINI3016");
        assertThat(flag.get()).isTrue();
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("set and edit from a host function on the calling thread are refused and nothing commits mid-call")
    void nestedChangeOnCallingThreadRefused() {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final List<RuntimeException> refused = new CopyOnWriteArrayList<>();
        final AtomicReference<Integer> during = new AtomicReference<>();
        final XiniConfig config = hosted(ScriptPolicy.allow().callerThread(), call -> {
            final XiniConfig own = target.get();
            try {
                own.set("pool.label", "big");
            } catch (final IllegalStateException failure) {
                refused.add(failure);
            }
            try {
                own.edit(transaction -> transaction.set("pool.label", "huge"));
            } catch (final IllegalStateException failure) {
                refused.add(failure);
            }
            during.set(own.getInt("pool.current"));
            return HostResult.of(XiniValue.of(7L));
        });
        target.set(config);
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        config.onChange(seen::add);

        final XiniCallResult result = config.function("pool.resize").tryCall(5);

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.valueOrThrow()).isEqualTo(XiniValue.of(7L));
        assertThat(refused).hasSize(2);
        assertThat(during.get()).isZero();
        assertThat(config.getString("pool.label")).isEqualTo("small");
        assertThat(config.getInt("pool.current")).isEqualTo(5);
        assertThat(seen).hasSize(1);
        assertThat(seen.getFirst().cause()).isEqualTo(XiniChange.Cause.SCRIPT);
    }

    @Test
    @DisplayName("a refused nested set that the host function lets escape fails the call and nothing commits")
    void nestedChangeEscapes() {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final XiniConfig config = hosted(ScriptPolicy.allow().callerThread(), call -> {
            target.get().set("pool.label", "big");
            return HostResult.of(XiniValue.of(7L));
        });
        target.set(config);

        final XiniScriptFailedException failed = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("pool.resize").call(5)).actual();

        assertThat(failed.failure().cause()).isInstanceOf(IllegalStateException.class);
        assertThat(config.getString("pool.label")).isEqualTo("small");
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a set from a host function on a pool thread waits; the call ends by its deadline, uncommitted")
    void nestedChangeOnPoolThreadWaits() throws InterruptedException {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        final XiniConfig config = hosted(ScriptPolicy.allow(), call -> {
            try {
                target.get().set("pool.label", "big");
            } finally {
                done.countDown();
            }
            return HostResult.of(XiniValue.of(7L));
        });
        target.set(config);
        final AtomicReference<XiniCallResult> result = new AtomicReference<>();
        final Thread caller = new Thread(() -> result.set(config.function("pool.resize").tryCall(5)), "caller");

        caller.start();
        caller.join(60_000L);

        assertThat(caller.isAlive()).isFalse();
        assertThat(result.get().hasErrors()).isTrue();
        assertThat(result.get().writtenPaths()).isEmpty();
        assertThat(config.getInt("pool.current")).isZero();
        assertThat(done.await(60L, TimeUnit.SECONDS)).isTrue();
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a host function that hands a set to another thread and waits ends bounded, the set refused")
    void delegatedChangeEndsBounded() {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final AtomicReference<Throwable> delegated = new AtomicReference<>();
        final AtomicReference<Boolean> finished = new AtomicReference<>(Boolean.FALSE);
        final XiniConfig config = hosted(ScriptPolicy.allow().callerThread(), call -> {
            final Thread helper = new Thread(() -> {
                try {
                    target.get().set("pool.label", "big");
                } catch (final RuntimeException failure) {
                    delegated.set(failure);
                }
            }, "delegate");
            helper.start();
            try {
                helper.join(60_000L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            finished.set(!helper.isAlive());
            return HostResult.of(XiniValue.of(7L));
        });
        target.set(config);

        final XiniCallResult result = config.function("pool.resize").tryCall(5);

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(finished.get()).as("the delegated set ended while the call still ran").isTrue();
        assertThat(delegated.get()).isInstanceOf(IllegalStateException.class);
        assertThat(config.getString("pool.label")).isEqualTo("small");
        assertThat(config.getInt("pool.current")).isEqualTo(5);
    }
}
