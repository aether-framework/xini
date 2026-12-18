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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies that the bodies of nested reads and the calls of one evaluation count their levels on one counter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActiveLevelsTest {

    /**
     * Levels the body {@code self.a} enters: its height of three, the block, its tail and the read, and the four
     * levels of an evaluation.
     */
    private static final int OUTER = 7;

    /**
     * Levels the body {@code self.b} enters, as many as {@link #OUTER}.
     */
    private static final int INNER = 7;

    @Test
    @DisplayName("a body evaluated for a read counts on top of the body that reads, and both give their levels back")
    void nestsOnOneCounter() {
        final List<Integer> seen = new ArrayList<>();
        final KeyEnvironment environment = chain().probe(seen::add);

        assertThat(outer().evaluate(ExecutionContext.create(), environment)).isEqualTo(XiniValue.of(1));
        assertThat(seen).containsExactly(OUTER, OUTER + INNER);
        assertThat(environment.levels().active()).isZero();
    }

    @Test
    @DisplayName("a nested body whose own height fits but whose sum with the outer one does not is refused")
    void refusesTheSum() {
        final int room = ClosureBackend.MAX_ACTIVE_LEVELS - OUTER - INNER;
        final KeyEnvironment fits = chain();
        assertThat(fits.levels().enter(room, ClosureBackend.MAX_ACTIVE_LEVELS)).isTrue();
        assertThat(outer().evaluate(ExecutionContext.create(), fits)).isEqualTo(XiniValue.of(1));
        assertThat(fits.levels().active()).isEqualTo(room);

        final List<Integer> seen = new ArrayList<>();
        final KeyEnvironment over = chain().probe(seen::add);
        assertThat(over.levels().enter(room + 1, ClosureBackend.MAX_ACTIVE_LEVELS)).isTrue();
        assertThatExceptionOfType(NestingLimitExceeded.class)
                .isThrownBy(() -> outer().evaluate(ExecutionContext.create(), over))
                .satisfies(stop -> assertThat(stop.limit()).isEqualTo(100_000L));
        assertThat(seen).as("the outer body runs, the inner one does not").containsExactly(room + 1 + OUTER);
        assertThat(over.levels().active()).as("the counter is back after the refusal").isEqualTo(room + 1);
    }

    @Test
    @DisplayName("a function called from the host counts on the counter of the evaluation")
    void countsCalls() {
        final Program program = Program.of("fn f() -> int { 1 }");
        final CompiledFunction function = ClosureBackend.create(program).compileFunction(program.item("f"));
        final KeyEnvironment environment = new KeyEnvironment();

        assertThat(function.call(ExecutionContext.create(), environment, List.of()))
                .isEqualTo(CallOutcome.value(XiniValue.of(1)));
        assertThat(environment.levels().enter(ClosureBackend.MAX_ACTIVE_LEVELS, ClosureBackend.MAX_ACTIVE_LEVELS))
                .isTrue();
        assertThatExceptionOfType(NestingLimitExceeded.class)
                .isThrownBy(() -> function.call(ExecutionContext.create(), environment, List.of()));
        assertThat(environment.levels().active()).isEqualTo(100_000);
    }

    @Test
    @DisplayName("a counter enters what fits, refuses the rest unchanged and never leaves more than it holds")
    void countsExactly() {
        final ActiveLevels levels = new ActiveLevels();

        assertThat(levels.enter(3, 5)).isTrue();
        assertThat(levels.enter(3, 5)).isFalse();
        assertThat(levels.active()).isEqualTo(3);
        assertThat(levels.enter(2, 5)).isTrue();
        levels.leave(5);
        assertThat(levels.active()).isZero();
        assertThatIllegalStateException().isThrownBy(() -> levels.leave(1));
        assertThatIllegalArgumentException().isThrownBy(() -> levels.enter(-1, 5));
        assertThat(levels).hasToString("ActiveLevels[0]");
    }

    /**
     * Compiles {@code self.a}.
     *
     * @return the body
     */
    @NotNull
    private static CompiledScript outer() {
        return read("a");
    }

    /**
     * Creates an environment in which {@code a} is computed as {@code self.b} and {@code b} is 1.
     *
     * @return the environment
     */
    @NotNull
    private static KeyEnvironment chain() {
        return new KeyEnvironment().computed("a", read("b")).data("b", XiniValue.of(1));
    }

    /**
     * Compiles a body that reads one integer key.
     *
     * @param path path of the key
     * @return the body
     */
    @NotNull
    private static CompiledScript read(@NotNull final String path) {
        return CompileSupport.compile(CompileSupport.body(List.of(), new HirExpr.KeyRead(
                new ConfigurationTarget.Key(XiniPath.parse(path), null), CheckType.INT, CompileSupport.SPAN),
                CheckType.INT));
    }
}
