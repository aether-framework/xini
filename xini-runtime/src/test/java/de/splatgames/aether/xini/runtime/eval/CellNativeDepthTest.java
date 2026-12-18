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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.compile.Program;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a chain of nested key reads through the memo cells is stopped by the nesting bound before the stack of
 * an evaluation thread runs out.
 *
 * <p>Measured under {@code -Xint} on a 777,000 KiB stack, with the {@code Rss} of its mapping in
 * {@code /proc/self/smaps}: 2,000 nested reads through the cells take 2,992 KiB, 4,000 take 5,884 KiB, so about 1,481
 * bytes per nested read with the smallest body, below the four levels of 513 bytes each body adds for its read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CellNativeDepthTest {

    /**
     * Stack size of an evaluation thread.
     */
    private static final long STACK_BYTES = 64L * 1024L * 1024L;

    /**
     * Longest chain the nesting bound accepts: 100,000 levels, seven per nested read.
     */
    private static final int LONGEST = 14_285;

    @Test
    @DisplayName("the longest chain of nested reads gives its value, one more ends in XINI3017, on a 64 MiB stack")
    void boundsChainsOfCellReads() throws InterruptedException {
        assertThat(onWorker(LONGEST)).isEqualTo("1");
        assertThat(onWorker(LONGEST + 1)).isEqualTo("XINI3017");
    }

    /**
     * Reads the first key of a chain on a thread with the stack of an evaluation thread.
     *
     * @param computed number of computed keys, each reading the next; the last reads a data key of 1
     * @return the outcome, as {@link TestProgram#show} renders it
     * @throws InterruptedException if interrupted while waiting
     */
    @NotNull
    private static String onWorker(final int computed) throws InterruptedException {
        final AtomicReference<String> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try (CellsFixture fixture = new CellsFixture()) {
                MapView view = new MapView().data("k" + computed, XiniValue.of(1));
                for (int index = 0; index < computed; index++) {
                    fixture.program.key("k" + index, Program.readingKey("k" + (index + 1)));
                    view = view.computed("k" + index);
                }
                fixture.start(view);
                result.set(TestProgram.show(fixture.run(TestProgram.evaluate("k0").withLimits(ScriptLimits.defaults()
                        .withMaxSteps(Long.MAX_VALUE).withMaxCallDepth(100_000)))));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "cell-depth", STACK_BYTES);
        worker.start();
        worker.join(TimeUnit.SECONDS.toMillis(60L));
        assertThat(worker.isAlive()).as("the chain ended within its bound").isFalse();
        assertThat(failure.get()).isNull();
        return result.get();
    }
}
