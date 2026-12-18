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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the analysis of effects grows with the number of scripts and names, not faster.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(90)
class EffectCostTest {

    /**
     * Writes a load of one shape.
     *
     * @param shape the shape
     * @param count number of scripts
     * @return text of the root file
     */
    @NotNull
    private static String text(@NotNull final String shape, final int count) {
        final StringBuilder text = new StringBuilder("secret pw = \"x\"\nk = 0\n");
        final StringBuilder items = new StringBuilder("script {\n");
        for (int index = 0; index < count; index++) {
            final int next = (index + 1) % count;
            switch (shape) {
                case "keys" -> text.append("v").append(index).append(" = ${ self.pw + \"").append(index)
                        .append("\" }\n");
                case "section functions" -> text.append("fn f").append(index).append("() -> int = ")
                        .append(next == 0 ? "1" : "self.f" + next + "()").append('\n');
                case "item chain" -> {
                    items.append("fn f").append(index).append("() -> string = ")
                            .append(next == 0 ? "root.pw" : "f" + next + "()").append(";\n");
                    text.append("v").append(index).append(" = ${ f").append(index).append("() }\n");
                }
                case "one item for all" -> text.append("v").append(index).append(" = ${ g() }\n");
                case "one ring" -> {
                    items.append("fn f").append(index).append("(n: int) -> string = if n == 0 { root.pw } else { f")
                            .append(next).append("(n - 1) };\n");
                    text.append("v").append(index).append(" = ${ f").append(index).append("(3) }\n");
                }
                case "mut fn" -> text.append("mut fn m").append(index).append("() { ")
                        .append(next == 0 ? "self.k = 1;" : "self.m" + next + "();").append(" }\n");
                case "mut fn under a prefix" -> text.append("mut fn m").append(index).append("() { ")
                        .append(next == 0 ? "self.k = 1;" : "self.m" + next + "();").append(" self.m")
                        .append((index + 2) % count).append("(); }\n");
                default -> throw new IllegalArgumentException(shape);
            }
        }
        if (shape.equals("one item for all")) {
            items.append("fn g() -> string = root.pw;\n");
        }
        return items.append("}\n").append(text).toString();
    }

    /**
     * Measures the checking of a fresh load, with everything it demands.
     *
     * @param text text of the root file
     * @param grants grants of the host
     * @return processor time of the best of three runs
     */
    private static long cost(@NotNull final String text, @NotNull final HostGrants grants) {
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 3; run++) {
            final KeyLoads loads = grants.equals(HostGrants.NONE) ? KeyLoads.script(text)
                    : KeyLoads.of(ScriptLoads.files(Map.of("root.xini", KeyLoads.ALLOW + text), "root.xini",
                    XiniSymbols.platform(), Cancellation.NONE, ScriptCeiling.of(ScriptMode.ALLOW), grants));
            final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            loads.checked();
            best = Math.min(best, ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started);
        }
        return best;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("eight times the scripts cost about eight times the work")
    @CsvSource({"keys", "section functions", "item chain", "one item for all", "one ring", "mut fn",
            "mut fn under a prefix"})
    void scales(@NotNull final String shape) {
        final HostGrants grants = shape.endsWith("prefix")
                ? HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("x"))) : HostGrants.NONE;
        cost(text(shape, 1_250), grants);

        final long few = cost(text(shape, 1_250), grants);
        final long many = cost(text(shape, 10_000), grants);
        assertThat((double) many).as("%d ms against %d ms", many / 1_000_000L, few / 1_000_000L)
                .isLessThan(24.0 * few);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a chain of ten thousand items does not overflow")
    @CsvSource({"item chain"})
    void longChain(@NotNull final String shape) {
        final KeyLoads loads = KeyLoads.script(text(shape, 10_000));

        assertThat(loads.checked()).filteredOn(line -> line.startsWith("XINI2506")).hasSize(10_000)
                .allMatch(line -> line.contains("more step") || line.contains("reads the secret"));
        assertThat(loads.reportedBug()).isFalse();
    }
}
