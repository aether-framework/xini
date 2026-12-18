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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the work for the scripts of a load grows with the load and not with its square.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
class ConfigurationCostTest {

    /**
     * Measures the processor time for finding the script of every section function of a file.
     *
     * @param count number of sections, each with one function
     * @return nanoseconds of this thread, the least of three runs
     */
    private static long lookups(final int count) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append("[s").append(index).append("]\nfn f() -> int = 1\n");
        }
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 3; run++) {
            final KeyLoads loads = KeyLoads.script(text.toString());
            assertThat(loads.keyScript("root.xini", "s0.f").node()).isNotNull();
            final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            for (int index = 0; index < count; index++) {
                loads.keyScript("root.xini", "s" + index + ".f");
            }
            best = Math.min(best, ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started);
        }
        assertThat(KeyLoads.script(text.toString()).keyScript("root.xini", "s" + (count - 1) + ".f").section())
                .isEqualTo(XiniPath.of("s" + (count - 1)));
        return best;
    }

    @Test
    @DisplayName("eight times the sections cost about eight times the work")
    void sections() {
        lookups(500);

        assertThat((double) lookups(4_000)).isLessThan(24.0 * lookups(500));
    }

    /**
     * Measures the processor time for checking every body of a load.
     *
     * @param text the file
     * @return nanoseconds of this thread, the least of three runs
     */
    private static long checked(@NotNull final String text) {
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 3; run++) {
            final KeyLoads loads = KeyLoads.script(text);
            loads.table();
            final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            loads.dependencies();
            best = Math.min(best, ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started);
        }
        return best;
    }

    /**
     * Writes a {@code script} block with many items of one kind.
     *
     * @param kind what the block declares
     * @param count number of items
     * @return the block
     */
    @NotNull
    private static String items(@NotNull final String kind, final int count) {
        final StringBuilder text = new StringBuilder("script {\n");
        if (kind.equals("methods")) {
            text.append("struct S { x: int }\nimpl S {\n");
        }
        for (int index = 0; index < count; index++) {
            final int next = (index + 1) % count;
            text.append(switch (kind) {
                case "methods" -> "fn m" + index + "(self) -> int = self.x;";
                case "methods in blocks of their own" -> (index == 0 ? "struct S { x: int }\n" : "")
                        + "impl S { fn m" + index + "(self) -> int = self.x; }";
                case "functions" -> "fn f" + index + "() -> int = " + (next == 0 ? "1;" : "f" + next + "();");
                case "constants" -> "const C" + index + ": int = " + (next == 0 ? "1;" : "C" + next + ";");
                case "constants in a ring" -> "const C" + index + ": int = C" + next + ";";
                default -> throw new IllegalArgumentException(kind);
            }).append('\n');
        }
        return text.append(kind.equals("methods") ? "}\n}\n" : "}\n").toString();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("eight times the items of one file cost about eight times the work")
    @ValueSource(strings = {"methods", "methods in blocks of their own", "functions", "constants",
            "constants in a ring"})
    void items(@NotNull final String kind) {
        checked(items(kind, 1_000));

        final long few = checked(items(kind, 1_000));
        final long many = checked(items(kind, 8_000));
        assertThat((double) many).as("%d ms against %d ms", many / 1_000_000L, few / 1_000_000L)
                .isLessThan(24.0 * few);
    }

    /**
     * Writes a {@code script} block with many declarations for the host.
     *
     * @param kind what the block declares
     * @param count number of declarations and, where a struct is involved, of its fields
     * @return the block
     */
    @NotNull
    private static String externs(@NotNull final String kind, final int count) {
        final StringBuilder text = new StringBuilder("script {\n");
        if (kind.equals("one struct in every function") || kind.equals("one struct in every struct")) {
            text.append("struct S {\n");
            for (int index = 0; index < count; index++) {
                text.append("x").append(index).append(": int,\n");
            }
            text.append("}\n");
        }
        for (int index = 0; index < count; index++) {
            text.append(switch (kind) {
                case "functions" -> "extern fn f" + index + "(a: int) -> int;";
                case "variables" -> "extern env(\"A" + index + "\");";
                case "one struct in every function" -> "extern fn f" + index + "(a: S) -> S;";
                case "one struct in every struct" -> "struct T" + index + " { s: S } extern fn f" + index
                        + "(a: T" + index + ");";
                default -> throw new IllegalArgumentException(kind);
            }).append('\n');
        }
        return text.append("}\n").toString();
    }

    /**
     * Measures the processor time for matching the declarations of a file with what the host grants.
     *
     * @param kind what the file declares
     * @param count number of declarations
     * @return nanoseconds of this thread, the least of three runs
     */
    private static long bound(@NotNull final String kind, final int count) {
        final String text = externs(kind, count);
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 3; run++) {
            final KeyLoads loads = KeyLoads.script(text);
            assertThat(loads.table()).isNotNull();
            assertThat(loads.load().evaluator().get(XiniScriptQueries.EXTERN_DECLARATIONS, loads.file("root.xini")))
                    .isNotNull();
            final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            assertThat(loads.load().evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, loads.load().key()))
                    .isNotNull();
            best = Math.min(best, ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started);
        }
        return best;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("four times the declarations for the host cost about four times the work")
    @ValueSource(strings = {"functions", "variables", "one struct in every function", "one struct in every struct"})
    void externs(@NotNull final String kind) {
        bound(kind, 2_000);

        final long few = bound(kind, 2_000);
        final long many = bound(kind, 8_000);
        assertThat((double) many).as("%d us against %d us", many / 1_000L, few / 1_000L).isLessThan(8.0 * few);
    }

    /**
     * Resolves many misspelled names in a section with many keys.
     *
     * @param written the name that the script writes
     * @return the first suggestion, followed by the number of reports
     */
    @NotNull
    private static String misspelled(@NotNull final String written) {
        final StringBuilder text = new StringBuilder("[s]\n");
        for (int index = 0; index < 5_000; index++) {
            text.append("key").append(index).append(" = 1\n");
        }
        final KeyLoads loads = KeyLoads.script(text + "[t]\nv = ${ " + ("root.s." + written + " + ").repeat(400)
                + "1 }\n");
        final KeyScript script = loads.keyScript("root.xini", "t.v");
        final Diagnostics diagnostics = Diagnostics.create();
        final Budget budget = Budget.builder().build();
        new ReadCollector(loads.load().key().root(), XiniPath.of("t"), false, false, loads.table(),
                loads.scopes(), diagnostics, budget).collect(Objects.requireNonNull(script.node(), "node"));
        assertThat(budget.steps()).isLessThan(200_000L);
        return String.join(",", diagnostics.snapshot().iterator().next().notes().stream()
                .map(note -> note.message().toPlainString()).toList()) + " " + diagnostics.snapshot().size();
    }

    @Test
    @DisplayName("a suggestion examines a bounded number of names, and finds a name that differs in case among all")
    void suggestions() {
        assertThat(misspelled("KEY4999")).isEqualTo("`s.key4999` exists 400");
        assertThat(misspelled("kez100")).isEqualTo("`s.key100` exists 400");
    }
}
