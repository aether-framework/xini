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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCode;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCost;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.CompileSource;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.value.Conversions;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides compiled examples for the script-runtime seam.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RuntimeExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private RuntimeExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Derives a finite limit set from the ordinary preset.
     *
     * @return the configured maximum step count
     */
    public static long scriptLimits() {
        // @formatter:off
        // @start region="scriptLimits"
        final long maximumSteps = ScriptLimits.defaults()
                .withMaxSteps(10_000)
                .maxSteps();
        return maximumSteps;
        // @end
        // @formatter:on
    }

    /**
     * Handles every form in the closed script-outcome set.
     *
     * @param outcome outcome to describe without rendering a value
     * @return a value kind, outcome marker or diagnostic id
     */
    @NotNull
    public static String scriptOutcomeSwitch(@NotNull final ScriptOutcome outcome) {
        // @formatter:off
        // @start region="scriptOutcomeSwitch"
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().kind().name();
            case ScriptOutcome.Nothing ignored -> "NOTHING";
            case ScriptOutcome.ReturnedError ignored -> "ERROR";
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id();
        };
        // @end
        // @formatter:on
    }

    /**
     * Applies the failure category's memoisation policy.
     *
     * @return whether deadline failures are memoised
     */
    public static boolean failureKinds() {
        // @formatter:off
        // @start region="failureKinds"
        final boolean memoised = ScriptFailure.Kind.of(XiniRuntimeCodes.DEADLINE)
                .isMemoisable();
        return memoised;
        // @end
        // @formatter:on
    }

    /**
     * Resolves an installed explanation through the shared XINI code space.
     *
     * @return whether the explanation starts with its stable heading
     */
    public static boolean explainRuntimeCode() {
        // @formatter:off
        // @start region="explainRuntimeCode"
        final String explanation = XiniRuntimeCodes.DIVISION_BY_ZERO.space()
                .explanation(XiniRuntimeCodes.DIVISION_BY_ZERO);
        return explanation.startsWith("# XINI3002");
        // @end
        // @formatter:on
    }

    /**
     * Checks an addition and applies canonical bit and comparison operations.
     *
     * @return the three literal results
     */
    @NotNull
    public static String integerFamilies() {
        // @formatter:off
        // @start region="integerFamilies"
        final IntegerType u8 = IntegerType.of(IntegerKind.U8);
        final boolean fits = Integers.addFits(u8, 250L, 10L);
        final long complemented = Integers.not(IntegerKind.U8, 0L);
        final int unsignedOrder = Integers.compare(IntegerKind.U64, -1L, 1L);
        return fits + " " + complemented + " " + unsignedOrder;
        // @end
        // @formatter:on
    }

    /**
     * Converts a model list to an immutable runtime carrier.
     *
     * @return element count and expanded node count
     */
    @NotNull
    public static String runtimeList() {
        // @formatter:off
        // @start region="runtimeList"
        final XiniType type = XiniType.listOf(XiniType.INT);
        final XiniValue model = new XiniValue.ListValue(
                List.of(XiniValue.of(1), XiniValue.of(2), XiniValue.of(3)), type, null);
        final XiniList list = (XiniList) Values.fromModel(model, type, VariantTypes.NONE);
        return list.size() + " " + list.weight();
        // @end
        // @formatter:on
    }

    /**
     * Selects wrapping, saturating and checked integer conversions.
     *
     * @return the three literal conversion results
     */
    @NotNull
    public static String conversionFamily() {
        // @formatter:off
        // @start region="conversionFamily"
        final long wrapped = Conversions.wrapToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
        final long saturated = Conversions.saturateToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
        final boolean fits = Conversions.fitsInteger(IntegerKind.I32, 300L, IntegerKind.U8);
        return wrapped + " " + saturated + " " + fits;
        // @end
        // @formatter:on
    }

    /**
     * Converts an optional model value to its runtime variant representation.
     *
     * @return the variant name and unwrapped carrier
     */
    @NotNull
    public static String boundaryConversion() {
        // @formatter:off
        // @start region="boundaryConversion"
        final XiniType type = XiniType.INT.optional();
        final XiniVariant value = (XiniVariant) Values.fromModel(
                XiniValue.of(5), type, VariantTypes.NONE);
        return value.name() + " " + value.field(0);
        // @end
        // @formatter:on
    }

    /**
     * Renders one reviewed built-in cost row.
     *
     * @return stable cost-row text
     */
    @NotNull
    public static String builtinCostRow() {
        // @formatter:off
        // @start region="builtinCostRow"
        final BuiltinCost cost = new BuiltinCost(
                BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);
        return cost.text();
        // @end
        // @formatter:on
    }

    /**
     * Declares a built-in function with its cost and its implementation.
     *
     * @return the name and the cost of the function
     */
    @NotNull
    public static String builtinRow() {
        // @formatter:off
        // @start region="builtinRow"
        final BuiltinFunction half = new BuiltinFunction("integer.half",
                new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE),
                (call, cost) -> {
                    final var value = call.asLong(0);
                    final long steps = cost.steps().charge(0L);
                    return new BuiltinCode.OfLong((frame, context) -> {
                        final long number = value.executeLong(frame, context);
                        context.step(steps);
                        return number / 2L;
                    });
                });
        return half.name() + " - " + half.cost().text();
        // @end
        // @formatter:on
    }

    /**
     * Compiles one checked script body.
     *
     * @param source supplier of the functions and constants the body names
     * @param body checked body
     * @return the compiled script
     */
    @NotNull
    public static CompiledScript compileScriptBody(@NotNull final CompileSource source,
                                                   @NotNull final CheckedBody body) {
        // @formatter:off
        // @start region="compileScriptBody"
        final ClosureBackend backend = ClosureBackend.create(source);
        final CompiledScript script = backend.compileBody(body, "server.port", false, false);
        return script;
        // @end
        // @formatter:on
    }

    /**
     * Compiles one function of a script.
     *
     * @param source supplier of the functions and constants of the script
     * @param function function to compile
     * @return the compiled function
     */
    @NotNull
    public static CompiledFunction compileScriptFunction(@NotNull final CompileSource source,
                                                         @NotNull final XiniSymbol.Item function) {
        // @formatter:off
        // @start region="compileScriptFunction"
        final ClosureBackend backend = ClosureBackend.create(source);
        final CompiledFunction compiled = backend.compileFunction(function);
        return compiled;
        // @end
        // @formatter:on
    }

    /**
     * Executes the script of one computed key with strict limits.
     *
     * @param program scripts of a load without errors
     * @param key path of the computed key
     * @return the outcome of the key
     */
    @NotNull
    public static ScriptOutcome executeScript(@NotNull final ScriptProgram program, @NotNull final XiniPath key) {
        // @formatter:off
        // @start region="executeScript"
        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            final ExecutionRequest request = ExecutionRequest.evaluate(key)
                    .withLimits(ScriptLimits.strict());
            return executor.execute(request).single();
        }
        // @end
        // @formatter:on
    }
}
