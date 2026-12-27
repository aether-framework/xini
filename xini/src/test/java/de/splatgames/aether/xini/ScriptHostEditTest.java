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
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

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
}
