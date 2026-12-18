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

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies that a compiled read of a key asks the environment and charges nothing of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyReadTest {

    /**
     * Keys of the root section: one data key and three computed keys that read it.
     */
    @NotNull
    private static final String KEYS = """
            max: int = 5
            limit: int = ${ self.max }
            sum: int = ${ self.limit + self.max }
            twice: int = ${ self.limit + self.limit }
            deep: int = ${ self.sum }
            """;

    @Test
    @DisplayName("a data read charges nothing, a computed read one step and, when it evaluates, one call level")
    void chargesReads() {
        final Program program = Program.withKeys("", KEYS);
        final ClosureBackend backend = ClosureBackend.create(program);
        final CompiledScript limit = backend.compileBody(program.key("limit"), "limit", false, false);
        final CompiledScript sum = backend.compileBody(program.key("sum"), "sum", false, false);
        final CompiledScript twice = backend.compileBody(program.key("twice"), "twice", false, false);

        final ExecutionContext data = ExecutionContext.create();
        assertThat(limit.evaluate(data, keys(limit))).isEqualTo(XiniValue.of(5));
        assertThat(data.stepsUsed()).isZero();

        final ExecutionContext computed = context(1);
        assertThat(sum.evaluate(computed, keys(limit))).isEqualTo(XiniValue.of(10));
        assertThat(computed.stepsUsed()).isEqualTo(1L);
        assertThat(computed.depth()).isZero();

        final ExecutionContext hit = context(1);
        assertThat(twice.evaluate(hit, keys(limit))).isEqualTo(XiniValue.of(10));
        assertThat(hit.stepsUsed()).as("a kept value costs its step as well").isEqualTo(2L);

        final CompiledScript deep = backend.compileBody(program.key("deep"), "deep", false, false);
        assertThat(deep.evaluate(context(2), keys(limit).computed("sum", sum))).isEqualTo(XiniValue.of(10));
        assertThatExceptionOfType(CallDepthExceeded.class).as("two evaluations in each other take two levels")
                .isThrownBy(() -> deep.evaluate(context(1), keys(limit).computed("sum", sum)));
    }

    @Test
    @DisplayName("a read through m:: passes its defining file, a read of the winner none")
    void passesDefiningFile() {
        final ResourceId file = ResourceId.virtual("base.xini");
        final HirExpr winner = read("a", null, CheckType.INT);
        final HirExpr module = read("a", file, CheckType.INT);
        final CompiledScript script = CompileSupport.compile(CompileSupport.body(List.of(),
                new HirExpr.Binary(BinaryOperator.ADD, winner, module, CheckType.INT, CompileSupport.SPAN),
                CheckType.INT));
        final KeyEnvironment environment = new KeyEnvironment().data("a", XiniValue.of(4));

        assertThat(script.evaluate(ExecutionContext.create(), environment)).isEqualTo(XiniValue.of(8));
        assertThat(environment.reads()).containsExactly("a", "a@" + file);
    }

    @Test
    @DisplayName("an absent key of an optional type reads as None, of another type it traps with XINI3007")
    void readsAbsentKeys() {
        final CompiledScript optional = CompileSupport.compile(CompileSupport.body(List.of(),
                read("a", null, CheckType.optionalOf(CheckType.INT)), CheckType.optionalOf(CheckType.INT)));
        final CompiledScript required = CompileSupport.compile(CompileSupport.body(List.of(),
                read("a", null, CheckType.INT), CheckType.INT));

        assertThat(optional.evaluate(ExecutionContext.create(), new KeyEnvironment())).isNull();
        assertThat(optional.evaluate(ExecutionContext.create(), new KeyEnvironment().data("a", XiniValue.of(3))))
                .isEqualTo(XiniValue.of(3));
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> required.evaluate(ExecutionContext.create(),
                new KeyEnvironment())).satisfies(trap -> {
                    assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.ABSENT_VALUE);
                    assertThat(trap.trapMessage().toPlainString())
                            .isEqualTo("the read of the key `a` on an absent value");
                });
    }

    @Test
    @DisplayName("a read in every position of a value compiles: integer, real, boolean and object")
    void readsEveryCarrier() {
        final KeyEnvironment environment = new KeyEnvironment().data("i", XiniValue.of(2))
                .data("r", XiniValue.of(1.5f)).data("b", XiniValue.of(true)).data("s", XiniValue.of("x"));

        assertThat(evaluate(read("i", null, CheckType.INT), environment)).isEqualTo(XiniValue.of(2));
        assertThat(evaluate(read("r", null, CheckType.FLOAT), environment)).isEqualTo(XiniValue.of(1.5f));
        assertThat(evaluate(read("b", null, CheckType.BOOLEAN), environment)).isEqualTo(XiniValue.of(true));
        assertThat(evaluate(read("s", null, CheckType.STRING), environment)).isEqualTo(XiniValue.of("x"));
    }

    @Test
    @DisplayName("the read of a function key that the source does not supply is refused")
    void refusesFunctionKeys() {
        final HirExpr function = read("f", null, CheckType.functionOf(List.of(), CheckType.INT));
        final UnsupportedFormException refusal = assertThatExceptionOfType(UnsupportedFormException.class)
                .isThrownBy(() -> CompileSupport.compile(CompileSupport.body(List.of(),
                        new HirExpr.CallValue(function, List.of(), CheckType.INT, CompileSupport.SPAN),
                        CheckType.INT))).actual();

        assertThat(refusal.form()).isEqualTo("KeyRead");
    }

    /**
     * Creates the read of a key.
     *
     * @param path path of the key
     * @param file defining file of an {@code m::} read, or {@code null}
     * @param type type of the key
     * @return the node
     */
    @NotNull
    private static HirExpr read(@NotNull final String path, @Nullable final ResourceId file,
                                @NotNull final CheckType type) {
        return new HirExpr.KeyRead(new ConfigurationTarget.Key(XiniPath.parse(path), file), type,
                CompileSupport.SPAN);
    }

    /**
     * Compiles and evaluates a body that is one expression.
     *
     * @param tail the expression
     * @param environment environment of the run
     * @return the value
     */
    @Nullable
    private static XiniValue evaluate(@NotNull final HirExpr tail, @NotNull final KeyEnvironment environment) {
        return CompileSupport.compile(CompileSupport.body(List.of(), tail, tail.type()))
                .evaluate(ExecutionContext.create(), environment);
    }

    /**
     * Creates the keys of {@link #KEYS} for one evaluation.
     *
     * @param limit compiled body of {@code limit}
     * @return a fresh environment
     */
    @NotNull
    private static KeyEnvironment keys(@NotNull final CompiledScript limit) {
        return new KeyEnvironment().data("max", XiniValue.of(5)).computed("limit", limit);
    }

    /**
     * Creates a context with a call depth.
     *
     * @param depth greatest call depth
     * @return the context
     */
    @NotNull
    private static ExecutionContext context(final int depth) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(depth)).build();
    }
}
