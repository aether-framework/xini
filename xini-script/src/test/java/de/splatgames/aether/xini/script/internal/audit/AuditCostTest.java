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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the audit grows linearly with the load, survives deep and long inputs, and stops when it is cancelled.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(90)
class AuditCostTest {

    /**
     * Cancels a token when the first file row of the audit is finished.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancelAfterFirstFile implements QueryListener {

        /**
         * The source that is cancelled.
         */
        @NotNull
        private final CancellationSource source;
        /**
         * When the source was cancelled, from {@link System#nanoTime()}, or zero.
         */
        private long cancelledAt;

        /**
         * Creates the listener.
         *
         * @param source the source to cancel
         */
        CancelAfterFirstFile(@NotNull final CancellationSource source) {
            this.source = source;
        }

        /**
         * Cancels the source after the first file row.
         *
         * @param frame executed frame
         * @param nanos execution time
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            if (frame.query() == AuditQueries.AUDIT_FILE && this.cancelledAt == 0L) {
                this.cancelledAt = System.nanoTime();
                this.source.cancel();
            }
        }
    }

    /**
     * Builds two files with {@code definitions} definitions in all: values and functions in the included file, and
     * overriding values, overriding functions and computed values in the root.
     *
     * @param definitions the number of definitions, a multiple of five
     * @return the names and texts of the files, the root first
     */
    @NotNull
    private static AuditLoads load(final int definitions) {
        final StringBuilder base = new StringBuilder(AuditLoads.ALLOW);
        final StringBuilder root = new StringBuilder(AuditLoads.ALLOW).append("#include 'base.xini'\n");
        for (int index = 0; index < definitions / 5; index++) {
            base.append("v").append(index).append(" = ").append(index).append('\n');
            base.append("fn f").append(index).append("() -> int = 1\n");
            root.append("v").append(index).append(" = 2\n");
            root.append("fn f").append(index).append("() -> int = 2\n");
            root.append("c").append(index).append(" = ${ self.v").append(index).append(" + ").append(index)
                    .append(" }\n");
        }
        return AuditLoads.files("root.xini", root.toString(), "base.xini", base.toString());
    }

    /**
     * Audits a fresh load and measures the processor time of the audit.
     *
     * @param definitions the number of definitions
     * @return the processor time in nanoseconds
     */
    private static long cost(final int definitions) {
        final AuditLoads loads = load(definitions);
        final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
        final XiniAuditReport report = loads.audit();
        final long spent = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started;
        assertThat(report.scripts()).hasSize(definitions / 5 * 3);
        return spent;
    }

    @Test
    @DisplayName("the rows of a load are linear in its definitions")
    void rowsAreLinear() {
        final XiniAuditReport few = load(1_250).audit();
        final XiniAuditReport many = load(10_000).audit();
        final String text = many.render();

        assertAll(
                () -> assertThat(few.scripts()).hasSize(750),
                () -> assertThat(few.overrides()).hasSize(500),
                () -> assertThat(many.scripts()).hasSize(6_000),
                () -> assertThat(many.overrides()).hasSize(4_000),
                () -> assertThat(many.scripts()).filteredOn(script -> script.kind() == AuditedScript.Kind.COMPUTED)
                        .hasSize(2_000),
                () -> assertThat(text.length()).isLessThanOrEqualTo(400 * (many.scripts().size()
                        + many.overrides().size() + many.includes().size() + 3 * many.files().size() + 2)));
    }

    @Test
    @DisplayName("eight times the definitions cost at most twenty-four times the processor time")
    void scales() {
        cost(1_250);

        final long few = Math.min(cost(1_250), cost(1_250));
        final long many = cost(10_000);
        assertThat((double) many).as("%d ms against %d ms", many / 1_000_000L, few / 1_000_000L)
                .isLessThan(24.0 * few);
    }

    @Test
    @DisplayName("a body with ten thousand host calls lists one name")
    void manyHostCalls() {
        final StringBuilder text = new StringBuilder(AuditLoads.ALLOW).append("script { extern fn f() -> int; }\n")
                .append("a = ${ [");
        for (int index = 0; index < 10_000; index++) {
            text.append(index == 0 ? "" : ", ").append("host::f()");
        }
        text.append("].len() }\n");

        assertThat(AuditLoads.files("root.xini", text.toString()).audit().scripts())
                .extracting(AuditedScript::path, AuditedScript::hostFunctions)
                .containsExactly(tuple(XiniPath.of("a"), List.of("f")));
    }

    @Test
    @DisplayName("two thousand nested conditions and a chain of ten thousand items do not overflow the stack")
    void deepAndLong() {
        final StringBuilder nested = new StringBuilder(AuditLoads.ALLOW);
        nested.append("#ifdef S\n".repeat(2_000)).append("k = ${ 1 }\n").append("#endif\n".repeat(2_000));
        final StringBuilder chain = new StringBuilder(AuditLoads.ALLOW).append("script {\n");
        for (int index = 0; index < 10_000; index++) {
            chain.append("fn f").append(index).append("() -> int = ").append(index == 9_999 ? "1" : "f" + (index + 1)
                    + "()").append(";\n");
        }
        chain.append("}\nv = ${ f0() }\n");

        final AuditedFile deep = AuditLoads.files("root.xini", nested.toString()).file("root.xini");
        final XiniAuditReport longChain = AuditLoads.files("root.xini", chain.toString()).audit();

        assertAll(
                () -> assertThat(deep.symbols()).extracting(AuditedFile.Symbol::name, AuditedFile.Symbol::condition)
                        .containsExactly(tuple("S", true)),
                () -> assertThat(longChain.scripts()).filteredOn(script -> script.kind()
                        == AuditedScript.Kind.ITEM_FUNCTION).hasSize(10_000),
                () -> assertThat(longChain.scripts()).filteredOn(script -> script.kind()
                        == AuditedScript.Kind.COMPUTED).hasSize(1));
    }

    @Test
    @DisplayName("a token cancelled before the request ends the audit with CancelledException")
    void cancelledBefore() {
        final AuditLoads loads = AuditLoads.files("root.xini", AuditLoads.ALLOW + "a = ${ 1 }\n");
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final QueryEvaluator evaluator = QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, loads.key(),
                Objects.requireNonNull(loads.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, loads.key()),
                        "options")).cancellation(source.token()).build();

        assertThatThrownBy(() -> evaluator.get(XiniScriptQueries.AUDIT, loads.key()))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("a token cancelled during the audit ends it within a second")
    void cancelledDuring() {
        final AuditLoads loads = load(1_250);
        final CancellationSource source = CancellationSource.create();
        final CancelAfterFirstFile listener = new CancelAfterFirstFile(source);
        final QueryEvaluator evaluator = QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, loads.key(),
                Objects.requireNonNull(loads.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, loads.key()),
                        "options")).cancellation(source.token()).listener(listener).build();

        assertThatThrownBy(() -> evaluator.get(XiniScriptQueries.AUDIT, loads.key()))
                .isInstanceOf(CancelledException.class);
        final long ended = System.nanoTime();
        assertThat(listener.cancelledAt).isPositive();
        assertThat(ended - listener.cancelledAt).isLessThan(1_000_000_000L);
    }
}
