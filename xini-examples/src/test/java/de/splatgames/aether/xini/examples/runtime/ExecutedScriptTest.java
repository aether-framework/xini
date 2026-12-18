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

package de.splatgames.aether.xini.examples.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the way of a script from its text through the parser, the checker and the compiler to its outcome.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutedScriptTest {

    /**
     * Functions of the script; the number of the failing line is named in the test.
     */
    @NotNull
    private static final String ITEMS = """
            struct Point { x: int, y: int }
            impl Point {
                fn sum(self) -> int { self.x * 10 + self.y }
            }
            fn method() -> int { Point { x: 3, y: 4 }.sum() }
            fn closure() -> int { let add = |a: int, b: int| a + b; add(40, 2) }
            fn divide(n: int) -> int {
                100 / n
            }
            fn trap() -> int { divide(0) }
            fn endless() -> int { loop { } }
            """;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a method and a closure give their values")
    @CsvSource({"method, 34", "closure, 42"})
    void givesValues(@NotNull final String name, final int expected) {
        final ScriptOutcome outcome = RuntimeExamples.executeScript(new Functions(ITEMS, false), XiniPath.parse(name));

        assertEquals(XiniValue.of(expected), assertInstanceOf(ScriptOutcome.Value.class, outcome).value());
    }

    @Test
    @DisplayName("a trap names the line of the expression that failed")
    void locatesTraps() {
        final ScriptOutcome outcome = RuntimeExamples.executeScript(new Functions(ITEMS, false),
                XiniPath.parse("trap"));

        final ScriptFailure failure = assertInstanceOf(ScriptOutcome.Trapped.class, outcome).failure();
        assertEquals(XiniRuntimeCodes.DIVISION_BY_ZERO, failure.code());
        assertEquals("100 / n", CheckedSource.text(ITEMS).substring(failure.diagnostic().anchorSpan().start(),
                failure.diagnostic().anchorSpan().end()));
        // Three lines stand before the items, and the division is in their eighth.
        assertEquals(11L, CheckedSource.text(ITEMS).substring(0, failure.diagnostic().anchorSpan().start()).lines()
                .count());
    }

    @Test
    @DisplayName("an endless loop ends at the step limit of the request")
    void stopsAtLimits() {
        try (InProcessExecutor executor = InProcessExecutor.create(new Functions(ITEMS, false))) {
            final ScriptOutcome outcome = executor.execute(ExecutionRequest.evaluate(XiniPath.parse("endless"))
                    .withLimits(ScriptLimits.defaults().withMaxSteps(5_000L))).single();

            final ScriptFailure failure = assertInstanceOf(ScriptOutcome.Trapped.class, outcome).failure();
            assertEquals("step limit of 5000 exceeded while evaluating `endless`", failure.message());
        }
    }

    @Test
    @DisplayName("a secret key gives its value only by the accessor")
    void masksSecrets() {
        final ScriptOutcome outcome = RuntimeExamples.executeScript(new Functions(ITEMS, true),
                XiniPath.parse("closure"));

        assertTrue(outcome.isSecret());
        assertEquals(XiniValue.of(42), assertInstanceOf(ScriptOutcome.Value.class, outcome).value());
        assertFalse(outcome.toString().contains("42"));
    }

    /**
     * Program whose computed keys are the functions of a script.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Functions implements ScriptProgram {

        /**
         * Checked script.
         */
        @NotNull
        private final CheckedSource source;

        /**
         * Whether every key is secret.
         */
        private final boolean secret;

        /**
         * Creates a program.
         *
         * @param items items of the script block
         * @param secret whether every key is secret
         */
        private Functions(@NotNull final String items, final boolean secret) {
            this.source = new CheckedSource(items);
            this.secret = secret;
        }

        /**
         * Reports that the checker accepted the script.
         *
         * @return {@code false}
         */
        @Override
        public boolean hasErrors() {
            return false;
        }

        /**
         * Compiles the function with the name of the key.
         *
         * @param key path of the key
         * @return the compiled body
         */
        @NotNull
        @Override
        public CompiledScript computed(@NotNull final XiniPath key) {
            final HirFunction function = this.source.function(key.toString());
            return ClosureBackend.create(this.source).compileBody(new CheckedBody((HirExpr.Block) Objects
                    .requireNonNull(function.body(), "body"), function.locals()), key.toString(), this.secret, false);
        }

        /**
         * Knows no check.
         *
         * @param check path of the check
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledScript check(@NotNull final XiniPath check) {
            return null;
        }

        /**
         * Offers no function to the host.
         *
         * @param function path of the function
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledFunction function(@NotNull final XiniPath function) {
            return null;
        }

        /**
         * Reports no function as secret.
         *
         * @param function path of the function
         * @return {@code false}
         */
        @Override
        public boolean isSecretFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Reports no function as volatile.
         *
         * @param function path of the function
         * @return {@code false}
         */
        @Override
        public boolean isVolatileFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Reports no written key, as the script has no mutating function.
         *
         * @param function path of a function
         * @return the empty set
         */
        @NotNull
        @Override
        public Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
            return Set.of();
        }

        /**
         * Opens an environment with the length limit of the request.
         *
         * @param request request of the run
         * @return a new environment
         */
        @NotNull
        @Override
        public RunEnvironment open(@NotNull final ExecutionRequest request) {
            return new Closed(request.limits().maxLength());
        }
    }

    /**
     * Environment without readable paths.
     *
     * @param maxLength length limit of the request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Closed(int maxLength) implements RunEnvironment {

        /**
         * Rejects the request, because no script reads a path.
         *
         * @param context execution context
         * @param path requested path
         * @param definingFile file of an {@code m::} read, or {@code null}
         * @return never
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            throw new AssertionError("no path is read");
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
         * Returns the reads of the run.
         *
         * @return an empty list
         */
        @NotNull
        @Override
        public List<XiniPath> reads() {
            return List.of();
        }
    }
}
