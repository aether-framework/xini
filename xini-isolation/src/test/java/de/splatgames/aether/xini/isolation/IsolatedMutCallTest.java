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

import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Calls functions that write keys, with their scripts running in a worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IsolatedMutCallTest {

    /**
     * A pool with a writing function.
     */
    private static final String POOL = """
            #xini 1
            #scripts allow
            [pool]
            volatile current: int = 0
            max: int = 64
            mut fn resize(n: int) -> int {
                let old = self.current;
                self.current = n;
                old
            }
            """;

    /**
     * A writing call returns the old value, writes the key and publishes one change.
     */
    @Test
    void resizes() {
        try (XiniIsolation isolation = isolation(Writing.class)) {
            final XiniConfig config = load(isolation);
            final List<XiniChange> seen = new CopyOnWriteArrayList<>();
            config.onChange(seen::add);

            final XiniCallResult result = config.function("pool.resize").tryCall(32);

            assertThat(result.hasErrors()).as(result.render()).isFalse();
            assertThat(result.valueOrThrow()).isEqualTo(XiniValue.of(0));
            assertThat(result.writtenPaths()).containsExactly(XiniPath.parse("pool.current"));
            assertThat(config.getInt("pool.current")).isEqualTo(32);
            assertThat(seen).hasSize(1);
            assertThat(seen.getFirst().changedPaths()).containsExactly(XiniPath.parse("pool.current"));
            assertThat(config.function("pool.resize").call(Integer.class, 8)).isEqualTo(32);
        }
    }

    /**
     * A target outside the grant is refused before anything runs.
     */
    @Test
    void ungrantedTarget() {
        try (XiniIsolation isolation = isolation(Below.class)) {
            final XiniConfig config = load(isolation);

            final XiniScriptDeniedException denied = assertThatExceptionOfType(XiniScriptDeniedException.class)
                    .isThrownBy(() -> config.function("pool.resize").call(32)).actual();

            assertThat(denied.reason()).isEqualTo(XiniScriptDeniedException.Reason.WRITE_NOT_GRANTED);
            assertThat(config.getInt("pool.current")).isZero();
        }
    }

    /**
     * A call whose answer writes a key the function does not write is refused, and nothing changes.
     */
    @Test
    void strayWriteRefused() {
        try (XiniIsolation isolation = isolation(StrayWrite.class)) {
            final XiniConfig config = load(isolation);

            final XiniScriptFailedException failure = assertThatExceptionOfType(XiniScriptFailedException.class)
                    .isThrownBy(() -> config.function("pool.resize").call(32)).actual();

            assertThat(failure.failure().code().id()).isEqualTo("XINI6006");
            assertThat(config.getInt("pool.max")).isEqualTo(64);
            assertThat(config.getInt("pool.current")).isZero();
        }
    }

    /**
     * Creates an isolation with one worker.
     *
     * @param task the task class
     * @return the isolation
     */
    @NotNull
    private static XiniIsolation isolation(@NotNull final Class<? extends XiniWorkerTask> task) {
        return XiniIsolation.builder().task(task).settings(IsolationSettings.defaults().withWorkers(1)).build();
    }

    /**
     * Loads the pool; the loader adopts the task's policy.
     *
     * @param isolation the isolation
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniIsolation isolation) {
        return Xini.loader().executor(isolation).build().load(XiniSource.text("app.xini", POOL));
    }

    /**
     * A task that grants every write.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static class Writing extends XiniWorkerTask {

        /**
         * Creates the task.
         */
        public Writing() {
            super(ScriptPolicy.allow().allowWrites().build());
        }
    }

    /**
     * A task that grants writes below another section only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Below extends XiniWorkerTask {

        /**
         * Creates the task.
         */
        public Below() {
            super(ScriptPolicy.allow().allowWritesBelow("other").build());
        }
    }

    /**
     * A task that adds a write the function does not make.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class StrayWrite extends Writing {

        /**
         * Adds a write of {@code pool.max}.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            return TamperedWorkerTest.rewrite(super.run(request, context), outcome -> {
                final List<KeyWrite> writes = new ArrayList<>(outcome.writes());
                writes.add(new KeyWrite(XiniPath.parse("pool.max"), XiniValue.of(1), false));
                return outcome.withWrites(writes);
            });
        }
    }
}
