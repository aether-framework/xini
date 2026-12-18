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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises the trap-to-outcome seam inside a caller-thread framework evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SeamScenarioTest {

    @Test
    @DisplayName("a language trap caught inside evaluation completes with a trapped outcome")
    @SuppressWarnings("CheckReturnValue")
    void convertsTrapInsideEvaluation() {
        final CompiledScript script = new TrappingScript();
        final ScriptEnvironment environment = new EmptyEnvironment();

        try (Evaluator evaluator = Evaluator.builder().callerThread().build()) {
            final EvaluationResult<ScriptOutcome> result = evaluator.run(context -> {
                try {
                    script.evaluate(context, environment);
                    throw new AssertionError("the fake script must trap");
                } catch (final XiniTrap trap) {
                    final Diagnostic.Builder builder = Diagnostic.builder(trap.code(), trap.trapMessage());
                    if (trap.location() != null) {
                        builder.primary(trap.location(), null);
                    }
                    for (final TraceFrame frame : trap.guestStack().toTraceFrames()) {
                        builder.trace(frame);
                    }
                    final ScriptFailure failure = ScriptFailure.of(trap.code(), builder.build());
                    return ScriptOutcome.trapped(failure, ScriptStats.none());
                }
            });

            assertThat(result).isInstanceOf(EvaluationResult.Completed.class);
            final ScriptOutcome outcome = result.valueOrThrow();
            assertThat(outcome).isInstanceOf(ScriptOutcome.Trapped.class);
            final ScriptOutcome.Trapped trapped = (ScriptOutcome.Trapped) outcome;
            assertAll(
                    () -> assertThat(trapped.failure().code())
                            .isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO),
                    () -> assertThat(trapped.failure().kind()).isSameAs(ScriptFailure.Kind.TRAP),
                    () -> assertThat(trapped.isMemoisable()).isTrue(),
                    () -> assertThat(trapped.failure().message()).isEqualTo("division by zero"),
                    () -> assertThat(trapped.failure().guestStack()).containsExactly("`<main>`"),
                    () -> assertThat(trapped.failure().cause()).isNull(),
                    () -> assertThat(trapped.stats()).isSameAs(ScriptStats.none()));
        }
    }

    @Test
    @DisplayName("a language trap escaping evaluation becomes a failed result")
    void failsWhenTrapEscapesEvaluation() {
        final CompiledScript script = new TrappingScript();
        final ScriptEnvironment environment = new EmptyEnvironment();

        try (Evaluator evaluator = Evaluator.builder().callerThread().build()) {
            final EvaluationResult<XiniValue> result = evaluator.run(context -> script.evaluate(context, environment));

            assertThat(result).isInstanceOf(EvaluationResult.Failed.class);
            final EvaluationResult.Failed<?> failed = (EvaluationResult.Failed<?>) result;
            assertAll(
                    () -> assertThat(failed.failure()).isInstanceOf(XiniTrap.class),
                    () -> assertThat(((XiniTrap) failed.failure()).code())
                            .isSameAs(XiniRuntimeCodes.DIVISION_BY_ZERO));
        }
    }

    /**
     * Compiled script that raises division by zero under one guest frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrappingScript implements CompiledScript {

        /**
         * Raises the trap before returning a model value.
         *
         * @param context active execution context
         * @param environment unused script environment
         * @return never returns
         */
        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ExecutionContext context,
                                  @NotNull final ScriptEnvironment environment) {
            throw XiniTrap.of(context, XiniRuntimeCodes.DIVISION_BY_ZERO);
        }

        /**
         * Reports that the fake body is not secret.
         *
         * @return {@code false}
         */
        @Override
        public boolean isSecret() {
            return false;
        }

        /**
         * Reports that the fake body is deterministic.
         *
         * @return {@code false}
         */
        @Override
        public boolean isVolatile() {
            return false;
        }
    }

    /**
     * Environment used by a script that performs no reads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EmptyEnvironment implements ScriptEnvironment {

        /**
         * Returns no value for every path.
         *
         * @param context active execution context
         * @param path requested path
         * @param definingFile file of an {@code m::} read, or {@code null}
         * @return {@code null}
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            return null;
        }

        /**
         * Returns the counter of active levels, a fresh one for every body because no read evaluates another body.
         *
         * @return a new counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return new ActiveLevels();
        }

        /**
         * Returns the strict preset length cap.
         *
         * @return {@code 131072}
         */
        @Override
        public int maxLength() {
            return 131_072;
        }
    }
}
