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
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a call of a {@code mut fn} runs only when the host grants every key it can write, and is refused
 * before anything of it runs otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ExecutorWriteGrantTest {

    /**
     * Signature of a {@code mut fn} without parameters.
     */
    private static final FunctionSignature MUTATING =
            FunctionSignature.of("m", List.of(), CheckType.UNIT).withMutating(true);

    /**
     * Signature of a pure function without parameters.
     */
    private static final FunctionSignature PURE = FunctionSignature.of("p", List.of(), CheckType.INT);

    /**
     * Number of runs of the bodies of the current test.
     */
    private final AtomicInteger runs = new AtomicInteger();

    /**
     * Builds a program of one {@code mut fn} {@code pool.m}, which writes the given keys, and one pure function
     * {@code pool.p}; both count their runs.
     *
     * @param secret whether the results of the {@code mut fn} are secret
     * @param targets dotted names of the keys {@code pool.m} can write
     * @return the program
     */
    @NotNull
    private TestProgram program(final boolean secret, @NotNull final String... targets) {
        return new TestProgram()
                .function("pool.m", new TestProgram.HandWrittenFunction(MUTATING, () -> {
                    this.runs.incrementAndGet();
                    return CallOutcome.nothing();
                }), secret)
                .function("pool.p", new TestProgram.HandWrittenFunction(PURE, () -> {
                    this.runs.incrementAndGet();
                    return CallOutcome.value(XiniValue.of(7));
                }), false)
                .writes("pool.m", targets);
    }

    /**
     * Calls a function without arguments.
     *
     * @param program the program
     * @param policy the policy of the executor, or {@code null} for an executor without one
     * @param function dotted name of the function
     * @return the outcome
     */
    @NotNull
    private static ScriptOutcome call(@NotNull final TestProgram program, @Nullable final ScriptPolicy policy,
                                      @NotNull final String function) {
        try (InProcessExecutor executor = policy == null ? InProcessExecutor.create(program)
                : InProcessExecutor.create(program, policy)) {
            return executor.execute(ExecutionRequest.call(path(function), List.of())).single();
        }
    }

    /**
     * Asserts that a call was refused before its body ran.
     *
     * @param outcome the outcome
     * @param path dotted name of the key the message names
     */
    private void assertRefused(@NotNull final ScriptOutcome outcome, @NotNull final String path) {
        final ScriptFailure failure = failure(outcome);
        assertAll(
                () -> assertThat(failure.kind()).isSameAs(ScriptFailure.Kind.WRITE_NOT_GRANTED),
                () -> assertThat(failure.code()).isSameAs(XiniRuntimeCodes.WRITE_REFUSED),
                () -> assertThat(failure.message())
                        .isEqualTo("cannot write `" + path + "`: the host did not grant writing it"),
                () -> assertThat(failure.kind().isMemoisable()).isFalse(),
                () -> assertThat(outcome.stats()).isEqualTo(ScriptStats.none()),
                () -> assertThat(this.runs.get()).isZero());
    }

    @Test
    @DisplayName("an executor without a policy refuses every mut fn, also one that writes nothing")
    void noPolicyRefuses() {
        this.assertRefused(call(this.program(false, "pool.current"), null, "pool.m"), "pool.current");
        this.assertRefused(call(this.program(false), null, "pool.m"), "pool.m");
    }

    @Test
    @DisplayName("a policy that grants no write refuses a mut fn")
    void policyWithoutWritesRefuses() {
        this.assertRefused(call(this.program(false, "pool.current"), ScriptPolicy.allow().random(1L).build(),
                "pool.m"), "pool.current");
    }

    @Test
    @DisplayName("a prefix that does not cover a direct target refuses the call")
    void uncoveredDirectTargetRefuses() {
        this.assertRefused(call(this.program(false, "b.k"), ScriptPolicy.allow().allowWritesBelow("a").build(),
                "pool.m"), "b.k");
    }

    @Test
    @DisplayName("a prefix that covers the direct target but not that of a called mut fn refuses the call")
    void uncoveredCalledTargetRefuses() {
        this.assertRefused(call(this.program(false, "a.k", "b.k"),
                ScriptPolicy.allow().allowWritesBelow("a").build(), "pool.m"), "b.k");
    }

    @Test
    @DisplayName("a refused secret mut fn gives a redacted outcome that still says why")
    void refusedSecretCall() {
        final ScriptOutcome outcome = call(this.program(true, "b.k"),
                ScriptPolicy.allow().allowWritesBelow("a").build(), "pool.m");

        assertAll(
                () -> assertThat(outcome.isSecret()).isTrue(),
                () -> assertThat(failure(outcome).kind()).isSameAs(ScriptFailure.Kind.WRITE_NOT_GRANTED),
                () -> assertThat(failure(outcome).code()).isSameAs(XiniRuntimeCodes.WRITE_REFUSED),
                () -> assertThat(this.runs.get()).isZero());
    }

    @Test
    @DisplayName("a mut fn whose targets are all covered runs, under every prefix and under allowWrites")
    void coveredTargetsRun() {
        assertAll(
                () -> assertThat(show(call(this.program(false, "a.k", "a.b.c"),
                        ScriptPolicy.allow().allowWritesBelow("a").build(), "pool.m"))).isEqualTo("nothing"),
                () -> assertThat(show(call(this.program(false, "a.k", "b.k"),
                        ScriptPolicy.allow().allowWritesBelow("b").allowWritesBelow("a").build(), "pool.m")))
                        .isEqualTo("nothing"),
                () -> assertThat(show(call(this.program(false, "x.y"), ScriptPolicy.allow().allowWrites().build(),
                        "pool.m"))).isEqualTo("nothing"),
                () -> assertThat(show(call(this.program(false), ScriptPolicy.allow().allowWritesBelow("a").build(),
                        "pool.m"))).isEqualTo("nothing"),
                () -> assertThat(this.runs.get()).isEqualTo(4));
    }

    @Test
    @DisplayName("a pure function is never refused, with or without a policy")
    void pureCallsRun() {
        assertAll(
                () -> assertThat(show(call(this.program(false, "b.k"), null, "pool.p"))).isEqualTo("7"),
                () -> assertThat(show(call(this.program(false, "b.k"), ScriptPolicy.allow().build(), "pool.p")))
                        .isEqualTo("7"),
                () -> assertThat(this.runs.get()).isEqualTo(2));
    }

    @Test
    @DisplayName("a call with the wrong number of arguments throws before the grant is looked at")
    void arityFirst() {
        final TestProgram program = this.program(false, "b.k");

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(
                    ExecutionRequest.call(path("pool.m"), List.of(XiniValue.of(1)))));
        }
        assertThat(this.runs.get()).isZero();
    }
}
