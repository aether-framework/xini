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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no query execution of the check records or reports more than the framework accepts, however large the
 * load is.
 *
 * <p>The framework does not tell how many dependencies one execution recorded. So the bound is proved by its cause: a
 * query of the whole load demands slices of {@link EffectNodes#SLICE} scripts and a fixed number of other queries, and
 * only the slices look at single scripts. The tests count the executions of each query at two sizes of a load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class LargeLoadTest {

    /**
     * Counts the executions of each query.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter implements QueryListener {
        /**
         * Executions by query.
         */
        @NotNull private final Map<QueryDef<?, ?>, AtomicInteger> counts = new HashMap<>();

        @Override
        public synchronized void executed(@NotNull final QueryFrame frame, final long nanos) {
            this.counts.computeIfAbsent(frame.query(), ignored -> new AtomicInteger()).incrementAndGet();
        }

        /**
         * Tells how often a query ran.
         *
         * @param query the query
         * @return the number of executions
         */
        synchronized int of(@NotNull final QueryDef<?, ?> query) {
            final AtomicInteger count = this.counts.get(query);
            return count == null ? 0 : count.get();
        }
    }

    /**
     * Writes one file of values, every third of which reads the one before.
     *
     * @param values number of values
     * @return name and text
     */
    @NotNull
    private static String[] chain(final int values) {
        final StringBuilder text = new StringBuilder(KeyLoads.ALLOW).append("a = 1\n");
        for (int index = 0; index < values; index++) {
            text.append('v').append(index).append(" = ${ self.a + ")
                    .append(index % 3 == 0 && index > 0 ? "self.v" + (index - 1) : "1").append(" }\n");
        }
        return new String[] {"root.xini", text.toString()};
    }

    @ParameterizedTest(name = "{0} values")
    @DisplayName("the load queries demand slices, and no query runs twice or once per script")
    @ValueSource(ints = {2_000, 8_000})
    void slices(final int values) {
        final Counter counter = new Counter();
        final KeyLoads loads = KeyLoads.watched(counter, chain(values));
        final int slices = (values + EffectNodes.SLICE - 1) / EffectNodes.SLICE;

        assertThat(loads.checked()).isEmpty();
        assertThat(counter.of(KeyQueries.GRAPH_NODES)).isEqualTo(1);
        assertThat(counter.of(KeyQueries.EFFECT_NODES)).isEqualTo(1);
        assertThat(counter.of(XiniScriptQueries.KEY_DEPENDENCIES)).isEqualTo(1);
        assertThat(counter.of(XiniScriptQueries.SCRIPT_EFFECTS)).isEqualTo(1);
        assertThat(counter.of(KeyQueries.WRITE_GRANTS)).isEqualTo(1);
        assertThat(counter.of(XiniScriptQueries.SCRIPT_CHECK)).isEqualTo(1);
        assertThat(counter.of(KeyQueries.GRAPH_SLICE)).isEqualTo(slices);
        assertThat(counter.of(KeyQueries.EFFECT_SLICE)).isEqualTo(slices);
        assertThat(counter.of(XiniScriptQueries.CHECKED_KEY)).isEqualTo(values);
        assertThat(slices).isLessThanOrEqualTo(2);
    }

    @Test
    @DisplayName("a value that reads six hundred thousand keys is checked")
    void manySites() {
        final KeyLoads loads = KeyLoads.script("a = 1\nv = ${ [" + "self.a, ".repeat(600_000) + "].len() }\n");

        assertThat(loads.checked()).isEmpty();
        assertThat(loads.reportedBug()).isFalse();
    }

    @Test
    @DisplayName("writes of one key in one function give one report that counts them")
    void oneFunction() {
        final KeyLoads loads = KeyLoads.script("k = 0\nsecret mut fn m() { " + "self.k=1; ".repeat(3_000) + "}\n");

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2607")).hasSize(1).first().asString()
                .contains("and 2999 more writes");
    }

    @Test
    @DisplayName("two functions that write one key each give two reports")
    void twoFunctions() {
        final KeyLoads loads = KeyLoads.script("k = 0\nsecret mut fn m() { self.k=1; self.k=2; }\n"
                + "secret mut fn n() { self.k=1; }\n");

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2607")).hasSize(2);
    }
}
