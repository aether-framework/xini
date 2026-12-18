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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the compiled write of a key: its value, its compound form and what it charges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class WriteChargesTest {

    /**
     * The key every test writes.
     */
    @NotNull
    private static final ConfigurationTarget.Key KEY = new ConfigurationTarget.Key(XiniPath.parse("pool.current"),
            ResourceId.parse("mem:/app.xini"));

    /**
     * Environment that keeps its writes in a map and serves its reads from it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recording implements ScriptEnvironment {

        /**
         * Current values by path.
         */
        @NotNull
        private final Map<XiniPath, XiniValue> values = new HashMap<>();

        /**
         * Writes in their order.
         */
        @NotNull
        private final List<String> writes = new ArrayList<>();

        /**
         * Creates the environment with one value of the key.
         *
         * @param start value of the key
         */
        private Recording(final int start) {
            this.values.put(KEY.path(), XiniValue.of(start));
        }

        /**
         * Reads the current value.
         *
         * @param context context
         * @param path path
         * @param definingFile file, ignored
         * @return the value, or {@code null}
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            return this.values.get(path);
        }

        /**
         * Records a write.
         *
         * @param context context
         * @param key key
         * @param value value
         */
        @Override
        public void write(@NotNull final ExecutionContext context, @NotNull final XiniPath key,
                          @NotNull final XiniValue value) {
            this.values.put(key, value);
            this.writes.add(key + "=" + value.text());
        }

        /**
         * Returns a fresh counter.
         *
         * @return the counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return new ActiveLevels();
        }

        /**
         * Returns the length cap.
         *
         * @return the cap
         */
        @Override
        public int maxLength() {
            return CompileSupport.MAX_LENGTH;
        }

        /**
         * Lists no keys.
         *
         * @param context context
         * @param section section
         * @return nothing
         */
        @NotNull
        @Override
        public List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return List.of();
        }

        /**
         * Lists no sections.
         *
         * @param context context
         * @param section section
         * @return nothing
         */
        @NotNull
        @Override
        public List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return List.of();
        }

        /**
         * Answers by the map.
         *
         * @param context context
         * @param path path
         * @return whether the map holds the path
         */
        @Override
        public boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return this.values.containsKey(path);
        }

        /**
         * Reads by the map.
         *
         * @param context context
         * @param path path
         * @return the value, or {@code null}
         */
        @Nullable
        @Override
        public XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return this.values.get(path);
        }
    }

    /**
     * Builds a write of an integer literal.
     *
     * @param operator operator, or {@code null} for a plain write
     * @param value the literal
     * @return the statement
     */
    @NotNull
    private static HirStmt write(@Nullable final BinaryOperator operator, final int value) {
        return new HirStmt.WriteKey(KEY, CheckType.INT, operator,
                new HirExpr.Literal(XiniValue.of(value), CheckType.INT, CompileSupport.SPAN), CompileSupport.SPAN);
    }

    /**
     * Builds the list {@code [1, 2, 3]}.
     *
     * @return the expression
     */
    @NotNull
    private static HirExpr list() {
        final List<HirExpr> elements = new ArrayList<>();
        for (int value = 1; value <= 3; value++) {
            elements.add(new HirExpr.Literal(XiniValue.of(value), CheckType.INT, CompileSupport.SPAN));
        }
        return new HirExpr.ListOf(elements, CheckType.listOf(CheckType.INT), CompileSupport.SPAN);
    }

    /**
     * Builds a plain write of {@code [1, 2, 3]}.
     *
     * @return the statement
     */
    @NotNull
    private static HirStmt writeList() {
        return new HirStmt.WriteKey(KEY, CheckType.listOf(CheckType.INT), null, list(), CompileSupport.SPAN);
    }

    /**
     * Creates a context with exact limits.
     *
     * @param steps step limit
     * @param units allocation unit limit
     * @return the context
     */
    @NotNull
    private static ExecutionContext limited(final long steps, final long units) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxAllocationUnits(units)).build();
    }

    /**
     * Runs a body of statements with a unit result.
     *
     * @param environment environment
     * @param context context
     * @param statements statements
     */
    private static void run(@NotNull final Recording environment, @NotNull final ExecutionContext context,
                            @NotNull final List<HirStmt> statements) {
        final CheckedBody body = CompileSupport.body(statements, null, CheckType.UNIT);
        final XiniValue _ = CompileSupport.compile(body).evaluate(context, environment);
    }

    @Test
    @DisplayName("a plain write hands the value to the environment, and a later read sees it")
    void plainWrite() {
        final Recording environment = new Recording(1);

        run(environment, ExecutionContext.create(), List.of(write(null, 32)));

        assertThat(environment.writes).containsExactly("pool.current=32");
    }

    @Test
    @DisplayName("two compound writes of one key read the value the first one wrote")
    void compoundWritesAccumulate() {
        final Recording environment = new Recording(3);

        run(environment, ExecutionContext.create(),
                List.of(write(BinaryOperator.ADD, 1), write(BinaryOperator.ADD, 1)));

        assertThat(environment.writes).containsExactly("pool.current=4", "pool.current=5");
    }

    @Test
    @DisplayName("a write of an int costs one step and one allocation unit more than the body without it")
    void chargesOfAPlainWrite() {
        final ExecutionContext without = ExecutionContext.create();
        final ExecutionContext with = ExecutionContext.create();

        run(new Recording(1), without, List.of());
        run(new Recording(1), with, List.of(write(null, 32)));

        assertThat(with.stepsUsed() - without.stepsUsed()).isEqualTo(1L);
        assertThat(with.allocationUnitsUsed() - without.allocationUnitsUsed()).isEqualTo(1L);
    }

    @Test
    @DisplayName("a write of a list of three costs one step and its weight of four units more than the list alone")
    void chargesOfAListWrite() {
        final ExecutionContext without = ExecutionContext.create();
        final ExecutionContext with = ExecutionContext.create();

        run(new Recording(1), without, List.of(new HirStmt.Expr(list(), CompileSupport.SPAN)));
        run(new Recording(1), with, List.of(writeList()));

        assertThat(with.stepsUsed() - without.stepsUsed()).isEqualTo(1L);
        assertThat(with.allocationUnitsUsed() - without.allocationUnitsUsed()).isEqualTo(4L);
    }

    @Test
    @DisplayName("a write passes with exactly the steps and units it needs and logs nothing with one less")
    void limitsOfAWrite() {
        final ExecutionContext measured = ExecutionContext.create();
        run(new Recording(1), measured, List.of(writeList()));
        final long steps = measured.stepsUsed();
        final long units = measured.allocationUnitsUsed();
        final Recording exact = new Recording(1);
        final Recording fewerSteps = new Recording(1);
        final Recording fewerUnits = new Recording(1);

        run(exact, limited(steps, units), List.of(writeList()));

        assertThat(exact.writes).containsExactly("pool.current=[1, 2, 3]");
        assertThatExceptionOfType(StepLimitExceeded.class)
                .isThrownBy(() -> run(fewerSteps, limited(steps - 1, units), List.of(writeList())));
        assertThat(fewerSteps.writes).isEmpty();
        assertThatExceptionOfType(AllocationLimitExceeded.class)
                .isThrownBy(() -> run(fewerUnits, limited(steps, units - 1), List.of(writeList())));
        assertThat(fewerUnits.writes).isEmpty();
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("a value that shares its parts 60 levels deep is refused by its charge before anything is written")
    void refusesSharedValuesQuickly() {
        final StringBuilder type = new StringBuilder("List<int>");
        final StringBuilder body = new StringBuilder("let x0 = [1]; ");
        for (int level = 1; level <= 60; level++) {
            type.insert(0, "List<").append('>');
            body.append("let x").append(level).append(" = [x").append(level - 1).append(", x").append(level - 1)
                    .append("]; ");
        }
        final Program program = Program.withKeys("", "[pool]\ncurrent: " + type + " = []\nmut fn fill() { " + body
                + "self.current = x60; }\n");
        final Recording environment = new Recording(1);
        final CheckedBody fill = program.key("pool.fill");

        assertThatExceptionOfType(AllocationLimitExceeded.class).isThrownBy(() -> {
            final XiniValue _ = CompileSupport.compile(fill).evaluate(ExecutionContext.create(), environment);
        });
        assertThat(environment.writes).isEmpty();
    }
}
