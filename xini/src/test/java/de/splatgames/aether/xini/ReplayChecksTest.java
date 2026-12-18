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

import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the checks of the files run on the changes a reload or a merging save applies again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ReplayChecksTest {

    /**
     * Pool with two checks over keys the application changes.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            [pool]
            volatile current: int = 0
            size: int = 10
            lo: int = 0
            hi: int = 10
            max: int = 64
            other: int = 1
            check bounds = self.current <= self.max
            check sized = self.size <= self.max
            check order = self.lo <= self.hi
            """;

    /**
     * Loads the pool from files in memory.
     *
     * @param files the files
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files) {
        return Xini.loader().scripts(ScriptPolicy.allow().build()).build().load(XiniSource.memory(files, "app.xini"));
    }

    /**
     * Returns the pool with another maximum.
     *
     * @param max the maximum
     * @return the text
     */
    @NotNull
    private static String withMax(final int max) {
        return POOL.replace("max: int = 64", "max: int = " + max);
    }

    @Test
    @DisplayName("a kept unsaved change that breaks a check of the new files is dropped with XINI4062, others stay")
    void pendingChangeBreakingACheckDropped() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.size", 50);
        config.set("pool.other", 2);
        files.put("app.xini", withMax(40));

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("pool.size"));
        assertThat(result.codes()).contains("XINI4062");
        assertThat(result.render()).contains("the check `pool.sized` fails with this change");
        assertThat(config.getInt("pool.max")).isEqualTo(40);
        assertThat(config.getInt("pool.size")).isEqualTo(10);
        assertThat(config.getInt("pool.other")).isEqualTo(2);
        assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("pool.other"));
    }

    @Test
    @DisplayName("a kept volatile change that breaks a check of the new files is dropped with XINI4062")
    void volatileChangeBreakingACheckDropped() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.current", 50);
        files.put("app.xini", withMax(40));

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepVolatile());

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("pool.current"));
        assertThat(result.codes()).contains("XINI4062");
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("changes that the new files accept are kept")
    void acceptedChangesKept() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.size", 50);
        config.set("pool.current", 50);
        files.put("app.xini", withMax(60));

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending().keepVolatile());

        assertThat(result.droppedChanges()).isEmpty();
        assertThat(result.codes()).doesNotContain("XINI4062");
        assertThat(config.getInt("pool.size")).isEqualTo(50);
        assertThat(config.getInt("pool.current")).isEqualTo(50);
    }

    @Test
    @DisplayName("the checks run once after the replay, so changes valid only together are kept together")
    void checksRunOnceAfterTheReplay() {
        final AtomicInteger evaluations = new AtomicInteger();
        final String file = """
                #xini 1
                #scripts allow
                script {
                  extern fn tick(n: long) -> long;
                }
                [pool]
                lo: long = 0
                hi: long = 10
                other: int = 1
                check ordered = host::tick(self.lo) <= self.hi
                """;
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", file);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().callerThread()
                        .function(HostSignature.of("tick", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                                call -> {
                                    evaluations.incrementAndGet();
                                    return HostResult.of(call.argument(0));
                                }).build())
                .build().load(XiniSource.memory(files, "app.xini"));
        config.set("pool.lo", 5);
        config.set("pool.hi", 100);
        config.set("pool.lo", 50);
        files.put("app.xini", file.replace("other: int = 1", "other: int = 3"));
        final int before = evaluations.get();

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(result.droppedChanges()).isEmpty();
        assertThat(config.getLong("pool.lo")).isEqualTo(50L);
        assertThat(config.getLong("pool.hi")).isEqualTo(100L);
        assertThat(config.getInt("pool.other")).isEqualTo(3);
        assertThat(evaluations.get() - before).as("one run for the new files, one for the whole replay").isEqualTo(2);
    }

    @Test
    @DisplayName("a change in what a failed check reads through a computed key is dropped as well")
    void changeReadThroughAComputedKeyDropped() {
        final String file = """
                #xini 1
                #scripts allow
                [pool]
                size: int = 10
                doubled: int = ${ self.size * 2 }
                max: int = 64
                other: int = 1
                check sized = self.doubled <= self.max
                """;
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", file);
        final XiniConfig config = load(files);
        config.set("pool.size", 30);
        config.set("pool.other", 2);
        files.put("app.xini", file.replace("max: int = 64", "max: int = 40"));

        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());

        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("pool.size"));
        assertThat(config.getInt("pool.doubled")).isEqualTo(20);
        assertThat(config.getInt("pool.other")).isEqualTo(2);
    }

    @Test
    @DisplayName("a merging save drops a replayed change that breaks a check, lists it and saves the rest")
    void mergeDropsTheChangeBreakingACheck() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.size", 50);
        config.set("pool.other", 2);
        files.put("app.xini", withMax(40));

        final XiniSaveResult result = config.trySave(
                XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.droppedChanges()).containsExactly(XiniPath.parse("pool.size"));
        assertThat(result.codes()).contains("XINI4062");
        assertThat(result.render()).contains("the check `pool.sized` fails with this change");
        assertThat(files.text("app.xini")).contains("max: int = 40").contains("size: int = 10")
                .contains("other: int = 2");
        assertThat(config.getInt("pool.size")).isEqualTo(10);
        assertThat(config.getInt("pool.other")).isEqualTo(2);
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("a save that drops nothing lists no dropped change")
    void saveWithoutDropsListsNone() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.other", 2);

        final XiniSaveResult result = config.trySave();

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.droppedChanges()).isEmpty();
    }

    @Test
    @DisplayName("a merging save whose replayed changes pass the checks is written")
    void mergeAcceptedByTheChecks() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL);
        final XiniConfig config = load(files);
        config.set("pool.size", 50);
        files.put("app.xini", withMax(60));

        config.save(XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));

        assertThat(files.text("app.xini")).contains("size: int = 50").contains("max: int = 60");
        assertThat(config.hasUnsavedChanges()).isFalse();
    }
}
