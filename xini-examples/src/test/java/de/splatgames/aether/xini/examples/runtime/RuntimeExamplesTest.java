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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.compile.CompileSource;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the script-runtime examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuntimeExamplesTest {

    @Test
    @DisplayName("the limit example derives a finite step count")
    void scriptLimits() {
        assertEquals(10_000L, RuntimeExamples.scriptLimits());
    }

    @Test
    @DisplayName("the outcome example handles the nothing variant")
    void scriptOutcomeSwitch() {
        final ScriptOutcome outcome = ScriptOutcome.nothing(ScriptStats.none());

        assertEquals("NOTHING", RuntimeExamples.scriptOutcomeSwitch(outcome));
    }

    @Test
    @DisplayName("the failure-kind example applies deadline policy")
    void failureKinds() {
        assertEquals(false, RuntimeExamples.failureKinds());
    }

    @Test
    @DisplayName("the diagnostic example resolves its explanation")
    void explainRuntimeCode() {
        assertEquals(true, RuntimeExamples.explainRuntimeCode());
    }

    @Test
    @DisplayName("the integer example applies fit, canonical bit and unsigned order rules")
    void integerFamilies() {
        assertEquals("false 255 1", RuntimeExamples.integerFamilies());
    }

    @Test
    @DisplayName("the list example reports its size and expanded weight")
    void runtimeList() {
        assertEquals("3 4", RuntimeExamples.runtimeList());
    }

    @Test
    @DisplayName("the conversion example selects three conversion families")
    void conversionFamily() {
        assertEquals("44 255 false", RuntimeExamples.conversionFamily());
    }

    @Test
    @DisplayName("the boundary example wraps an optional value as Some")
    void boundaryConversion() {
        assertEquals("Some 5", RuntimeExamples.boundaryConversion());
    }

    @Test
    @DisplayName("the built-in example renders its reviewed cost row")
    void builtinCostRow() {
        assertEquals("steps: 1; allocation: 0", RuntimeExamples.builtinCostRow());
    }

    @Test
    @DisplayName("the built-in declaration example renders its name and its cost")
    void builtinRow() {
        assertEquals("integer.half - steps: 1; allocation: 0", RuntimeExamples.builtinRow());
    }

    @Test
    @DisplayName("the backend example compiles a body with the verdicts it was given")
    void compileScriptBody() {
        final CheckedBody body = new CheckedBody(
                new HirExpr.Block(List.of(), null, CheckType.UNIT, Span.of(0, 0, 2)), List.of());

        final CompiledScript script = RuntimeExamples.compileScriptBody(new SmallSource(null), body);

        assertEquals(false, script.isSecret());
        assertEquals(false, script.isVolatile());
    }

    @Test
    @DisplayName("compileScriptFunction compiles a function of the script")
    void compileScriptFunction() {
        final XiniSymbol.Item symbol = new XiniSymbol.Item(Name.of("same"), ItemKind.FN,
                ResourceId.parse("mem:/app.xini"));
        final Span span = Span.of(0, 0, 2);
        final LocalId x = new LocalId(0, "x");
        final HirFunction same = new HirFunction(symbol, FunctionSignature.of("same",
                List.of(new FunctionSignature.Parameter("x", CheckType.INT)), CheckType.INT), List.of(x),
                new HirExpr.Local(x, CheckType.INT, span), List.of(x), span);

        final CompiledFunction compiled = RuntimeExamples.compileScriptFunction(new SmallSource(same), symbol);

        assertEquals(same.signature(), compiled.signature());
    }

    /**
     * Source of a script with at most one function.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SmallSource implements CompileSource {

        /**
         * The function, or {@code null} for a script without one.
         */
        @Nullable
        private final HirFunction only;

        /**
         * Creates the source.
         *
         * @param only the function, or {@code null} for a script without one
         */
        private SmallSource(@Nullable final HirFunction only) {
            this.only = only;
        }

        /**
         * Returns the only function.
         *
         * @param function requested function
         * @return its checked form
         */
        @NotNull
        @Override
        public HirFunction function(@NotNull final XiniSymbol.Item function) {
            return Objects.requireNonNull(this.only, "no function is named");
        }

        /**
         * Rejects the request, because the example calls no method.
         *
         * @param method requested method
         * @return never
         */
        @NotNull
        @Override
        public HirMethod method(@NotNull final MethodRef method) {
            throw new AssertionError("no method is called");
        }

        /**
         * Rejects the request, because the body reads no constant.
         *
         * @param constant requested constant
         * @return nothing
         */
        @NotNull
        @Override
        public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
            throw new AssertionError("no constant is named");
        }

        /**
         * Rejects the request, because the example names no enum.
         *
         * @param declaration enum
         * @param variant number of the variant
         * @return never
         */
        @NotNull
        @Override
        public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
            throw new AssertionError("no example names a variant");
        }

        /**
         * Returns the layouts of a script without declared types.
         *
         * @return empty layouts
         */
        @NotNull
        @Override
        public VariantTypes variants() {
            return VariantTypes.NONE;
        }
    }
}
