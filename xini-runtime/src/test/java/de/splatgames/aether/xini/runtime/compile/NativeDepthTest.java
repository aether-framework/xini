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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies that neither a deep tree nor deep recursion exhausts the stack of an evaluation thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NativeDepthTest {

    /**
     * Stack size of an evaluation thread.
     */
    private static final long STACK_BYTES = 64L * 1024L * 1024L;

    /**
     * Literal 1.
     */
    @NotNull
    private static final HirExpr ONE = number(1);

    /**
     * Pattern of every integer.
     */
    @NotNull
    private static final HirPattern ANY = new HirPattern.Wildcard(CheckType.INT, CompileSupport.SPAN);

    /**
     * The recursive function whose body the tests replace.
     */
    @NotNull
    private static final String ITEMS = "fn f(n: int) -> int { f(n) } fn id(n: int) -> int { n }"
            + " fn same(b: boolean) -> int { 1 } struct S { x: int } fn s() -> S { S { x: 1 } }"
            + " enum E { A } fn e() -> E { E::A } "
            + Program.methods("E", "fn same(self, n: int) -> int { n }") + "\n";

    @ParameterizedTest
    @DisplayName("a tree of the greatest accepted depth compiles and runs, one level more is refused")
    @EnumSource(Shape.class)
    void acceptsTheGreatestDepth(@NotNull final Shape shape) {
        final Program program = Program.of(ITEMS);
        final HirExpr deepest = shape.nest(program, ONE, shape.levels);
        final HirExpr deeper = shape.nest(program, ONE, shape.levels + 1);

        onWorker(() -> {
            final CompiledFunction function = ClosureBackend.create(program.replace("f", deepest))
                    .compileFunction(program.item("f"));
            assertThat(function.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT,
                    List.of(XiniValue.of(1)))).isEqualTo(CallOutcome.value(XiniValue.of(shape.deepest)));
            return null;
        });
        assertThatIllegalArgumentException().isThrownBy(() -> ClosureBackend.create(program.replace("f", deeper))
                .compileFunction(program.item("f"))).withMessageContaining("deeper than 256 levels");
    }

    @ParameterizedTest
    @DisplayName("a script at the greatest depth the checker accepts compiles and gives its value")
    @ValueSource(strings = {"b", "g()", "(g)()", "{ g(); b }", "{ return g(); }", "{ let q = || g(); q() }",
            "{ if b { g(); } b }", "if b { g() } else { g() }", "b && g()", "g() == b", "yes()", "make()()",
            "{ let q = yes; q() }", "same(g())",
            "match g() { true => b, _ => g() }", "match b { x if g() => x, _ => b }", "[g()][0]", "(b, g()).1",
            "(Some(g()) ?? b)", "loop { break g(); }", "{ while g() { break; } b }", "{ for x in [g()] { } b }",
            "{ let (x, y) = (b, g()); y }", "(|(x, y): (boolean, boolean)| y)((b, b))",
            "{ if let Some(x) = Some(g()) { } b }", "match b { _ => b }",
            "{ let q = same; q(g()) }", "(|x: boolean| x)(b)",
            "{ let mut x = false; x = g(); x }", "{ let mut n = 1; n += one(); n == 2 }", "{ { g() } }",
            "{ for i in 0..1 { g(); } b }", "{ for x in [b] { if g() { return g(); } } b }", "S { x: g() }.x",
            "(\"\\{g()}\" == \"true\")", "(\"\\{\"\\{g()}\"}\" == \"true\")",
            "S { x: g() }.same()", "S { x: b }.both(g())",
            "{ let mut v = [b]; v[0] = g(); v[0] }", "{ let mut v = [S { x: b }]; v[0].x = g(); v[0].x }",
            "{ let mut v = [1]; v[one() - 1] += one(); v[0] == 2 }",
            "(min(one(), 1) == 1)", "\"a\".contains(\"a\".trim())",
            "(g().to_string() == \"true\")", "([g()].to_string() == \"[true]\")",
            "([g()].type_name() == \"List<boolean>\")"})
    void fitsWhateverTheCheckerAccepts(@NotNull final String shape) {
        int count = 257;
        Program program;
        do {
            count--;
            program = Program.newer("fn yes() -> boolean { true } fn one() -> int { 1 }"
                    + " fn same(x: boolean) -> boolean { x } fn make() -> fn() -> boolean { yes }"
                    + " struct S { x: boolean } " + Program.methods("S", "fn same(self) -> boolean { self.x }"
                    + " fn both(self, o: boolean) -> boolean { self.x && o }")
                    + " fn t() -> boolean { let b = true; let g = || true; " + "!".repeat(count) + shape + " }");
        } while (count > 200 && !program.accepts("t"));
        assertThat(count).as("number of operators at the limit").isBetween(240, 254);
        final boolean negated = count % 2 == 1 && !shape.contains("return");
        final CompiledScript script = program.compile();

        onWorker(() -> {
            assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                    .isEqualTo(Boolean.toString(!negated));
            return null;
        });
    }

    @ParameterizedTest
    @DisplayName("as many calls of a very high body as a script may have by default end in a value")
    @EnumSource(Shape.class)
    void runsHighBodiesAtTheDefaultDepth(@NotNull final Shape shape) {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxCallDepth(200);
        final CompiledFunction function = recursive(shape, shape.levels - 10);

        onWorker(() -> {
            assertThat(function.call(ExecutionContext.builder().limits(limits).build(), CompileSupport.ENVIRONMENT,
                    List.of(XiniValue.of(199)))).isInstanceOf(CallOutcome.Value.class);
            return null;
        });
        onWorker(() -> assertThatExceptionOfType(CallDepthExceeded.class).isThrownBy(() -> function.call(
                ExecutionContext.builder().limits(limits).build(), CompileSupport.ENVIRONMENT,
                List.of(XiniValue.of(200)))));
    }

    @ParameterizedTest
    @DisplayName("with a raised call depth the nesting bound ends the evaluation, whatever the body looks like")
    @EnumSource(Shape.class)
    void stopsBeforeTheStackEnds(@NotNull final Shape shape) {
        for (final int levels : new int[]{0, 1, 2, 5, shape.levels - 10}) {
            final CompiledFunction function = recursive(shape, levels);
            final ExecutionContext context = ExecutionContext.builder().limits(
                    ExecutionLimits.DEFAULTS.withMaxCallDepth(100_000).withMaxSteps(10_000_000L)).build();

            onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class)
                    .isThrownBy(() -> function.call(context, CompileSupport.ENVIRONMENT,
                            List.of(XiniValue.of(1_000_000))))
                    .satisfies(stop -> {
                        assertThat(stop).hasMessage("the active calls of a script nest deeper than 100000 levels");
                        assertThat(stop.limit()).isEqualTo(100_000L);
                        assertThat(stop.guestStack().frames()).isNotEmpty();
                    }));
            assertThat(context.depth()).isZero();
        }
    }

    @ParameterizedTest
    @DisplayName("calls through the function of a built-in method end in a value, the call depth or the nesting bound")
    @ValueSource(strings = {"[n - 1].map(f)[0]", "[n].map(|x| f(x - 1))[0]", "[n].fold(0, |a, x| f(x - 1))",
            "[n].sorted_by_key(|x| f(x - 1)).len() - 1", "[n].flat_map(|x| [f(x - 1)])[0]",
            "[n].filter(|x| f(x - 1) == 0).len() - 1", "if [n].any(|x| f(x - 1) == 0) { 0 } else { 1 }",
            "if [n].all(|x| f(x - 1) == 0) { 0 } else { 1 }", "[n].find(|x| f(x - 1) == 0).unwrap() - n",
            "Some(n).map(|x| f(x - 1)).unwrap()", "Some(n).and_then(|x| Some(f(x - 1))).unwrap()",
            "\"1\".parse<int>().map(|x| f(n - 1)).unwrap()", "\"x\".parse<int>().map_err(|e| f(n - 1)).unwrap_or(0)",
            "\"1\".parse<int>().and_then(|x| { let r = f(n - 1); \"0\".parse<int>() }).unwrap()",
            "[1: n].map_values(|v| f(v - 1))[1]", "[1: n].filter(|k, v| f(v - 1) == 0).len() - 1",
            "[[n].map(|x| [x].fold(0, |a, y| [y].sorted_by_key(|z| f(z - 1)).len() - 1))[0]].len() - 1"})
    void callsThroughBuiltins(@NotNull final String shape) {
        final Program program = Program.of("fn f(n: int) -> int { if n <= 0 { 0 } else { " + shape + " } }");
        final CompiledFunction function = ClosureBackend.create(program).compileFunction(program.item("f"));

        onWorker(() -> {
            assertThat(function.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT,
                    List.of(XiniValue.of(20)))).isEqualTo(CallOutcome.value(XiniValue.of(0)));
            return null;
        });
        onWorker(() -> assertThatExceptionOfType(CallDepthExceeded.class).isThrownBy(() -> function.call(
                ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(200)).build(),
                CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1_000)))));
        final ExecutionContext deep = ExecutionContext.builder().limits(
                ExecutionLimits.DEFAULTS.withMaxCallDepth(100_000)).build();
        onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class).isThrownBy(() -> function.call(
                deep, CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1_000_000)))));
        assertThat(deep.depth()).isZero();
    }

    @Test
    @DisplayName("the nesting bound is checked before the call is charged")
    void checksTheNestingFirst() {
        final CompiledFunction function = recursive(Shape.SUM, 240);
        final ExecutionContext probe = ExecutionContext.builder().limits(
                ExecutionLimits.DEFAULTS.withMaxCallDepth(100_000)).build();
        onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class).isThrownBy(() -> function.call(probe,
                CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1_000_000)))));
        final int calls = Math.toIntExact(probe.stepsUsed());
        final ExecutionContext exact = ExecutionContext.builder().limits(
                ExecutionLimits.DEFAULTS.withMaxCallDepth(calls).withMaxSteps(calls)).build();

        onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class).isThrownBy(() -> function.call(exact,
                CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1_000_000)))));
    }

    @Test
    @DisplayName("a chain of nested key reads ends with its value below the nesting bound and is stopped above it")
    void boundsChainsOfKeyReads() {
        final int longest = 14_285;
        final KeyEnvironment fits = chain(longest);
        final KeyEnvironment over = chain(longest + 1);
        final ExecutionContext context = deep();

        onWorker(() -> {
            assertThat(fits.read(context, XiniPath.parse("k0"))).isEqualTo(XiniValue.of(1));
            return null;
        });
        assertThat(fits.levels().active()).isZero();
        onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class)
                .isThrownBy(() -> over.read(deep(), XiniPath.parse("k0"))));
        assertThat(over.levels().active()).isZero();
    }

    @ParameterizedTest
    @DisplayName("a key that reads itself, with a low or a high body, is stopped by the bound and not by the stack")
    @ValueSource(ints = {0, 1, 100, 250})
    void stopsSelfReadingKeys(final int wrapping) {
        HirExpr body = read("k");
        for (int level = 0; level < wrapping; level++) {
            body = new HirExpr.Binary(BinaryOperator.ADD, ONE, body, CheckType.INT, CompileSupport.SPAN);
        }
        final CompiledScript script = CompileSupport.compile(CompileSupport.body(List.of(), body, CheckType.INT));
        final KeyEnvironment environment = new KeyEnvironment().computed("k", script).forgetful();
        final ExecutionContext context = deep();

        onWorker(() -> assertThatExceptionOfType(NestingLimitExceeded.class)
                .isThrownBy(() -> script.evaluate(context, environment)));
        assertThat(environment.levels().active()).isZero();
        assertThat(context.depth()).isZero();
    }

    /**
     * Creates keys {@code k0} to {@code k(n-1)}, each computed as the read of the next, and a data key {@code kn} of 1.
     *
     * @param computed number of computed keys
     * @return the environment
     */
    @NotNull
    private static KeyEnvironment chain(final int computed) {
        final CompiledScript[] scripts = new CompiledScript[computed];
        final KeyEnvironment environment = new KeyEnvironment().data("k" + computed, XiniValue.of(1));
        for (int index = 0; index < computed; index++) {
            scripts[index] = CompileSupport.compile(CompileSupport.body(List.of(), read("k" + (index + 1)),
                    CheckType.INT));
            environment.computed("k" + index, scripts[index]);
        }
        return environment;
    }

    /**
     * Creates the read of an integer key.
     *
     * @param path path of the key
     * @return the node
     */
    @NotNull
    private static HirExpr read(@NotNull final String path) {
        return new HirExpr.KeyRead(new ConfigurationTarget.Key(XiniPath.parse(path), null), CheckType.INT,
                CompileSupport.SPAN);
    }

    /**
     * Creates a context whose limits do not end a long chain before the nesting bound does.
     *
     * @return the context
     */
    @NotNull
    private static ExecutionContext deep() {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000_000)
                .withMaxSteps(10_000_000L)).build();
    }

    /**
     * Compiles {@code if n == 0 { 1 } else { wrapped f(n - 1) }}.
     *
     * @param shape kind of the wrapping nodes
     * @param levels number of levels around the recursive call
     * @return the function
     */
    @NotNull
    private static CompiledFunction recursive(@NotNull final Shape shape, final int levels) {
        final Program program = Program.of(ITEMS);
        final HirFunction old = program.read("f");
        final HirExpr parameter = new HirExpr.Local(old.parameters().getFirst(), CheckType.INT, CompileSupport.SPAN);
        final HirExpr less = new HirExpr.Binary(BinaryOperator.SUBTRACT, parameter, ONE, CheckType.INT,
                CompileSupport.SPAN);
        final HirExpr again = new HirExpr.Call(old.symbol(), List.of(less), CheckType.INT, CompileSupport.SPAN);
        final HirExpr done = new HirExpr.Binary(BinaryOperator.EQUAL, parameter, number(0), CheckType.BOOLEAN,
                CompileSupport.SPAN);
        final HirExpr body = new HirExpr.If(List.of(new HirExpr.If.Branch(done, block(ONE))),
                block(shape.nest(program, again, levels)), CheckType.INT, CompileSupport.SPAN);
        return ClosureBackend.create(program.replace("f", body)).compileFunction(old.symbol());
    }

    /**
     * Creates an integer literal.
     *
     * @param value value
     * @return the node
     */
    @NotNull
    private static HirExpr number(final int value) {
        return new HirExpr.Literal(XiniValue.of(value), CheckType.INT, CompileSupport.SPAN);
    }

    /**
     * Wraps an expression in a block.
     *
     * @param tail tail expression
     * @return the block
     */
    @NotNull
    private static HirExpr.Block block(@NotNull final HirExpr tail) {
        return new HirExpr.Block(List.of(), tail, tail.type(), CompileSupport.SPAN);
    }

    /**
     * Runs an action on a thread with the stack of an evaluation thread and waits for it.
     *
     * @param action action
     */
    private static void onWorker(@NotNull final Supplier<@Nullable Object> action) {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            final Object _ = action.get();
        }, "native-depth", STACK_BYTES);
        worker.setDaemon(true);
        worker.setUncaughtExceptionHandler((_, thrown) -> failure.set(thrown));
        worker.start();
        try {
            worker.join(60_000L);
        } catch (final InterruptedException interrupted) {
            throw new AssertionError("interrupted", interrupted);
        }
        assertThat(worker.isAlive()).as("the evaluation still runs after a minute").isFalse();
        if (failure.get() != null) {
            throw new AssertionError("the evaluation failed", failure.get());
        }
    }

    /**
     * Ways to nest expressions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * {@code 1 + (...)}.
         */
        SUM(255, 256),

        /**
         * {@code id(...)}, which nests calls in arguments but not in each other.
         */
        ARGUMENT(255, 1),

        /**
         * A call of a function value with the nested expression as its argument.
         */
        FUNCTION_VALUE(255, 1),

        /**
         * {@code return} of a sum, alternating, so that only every second level is an operation.
         */
        RETURN(255, 1),

        /**
         * A block with a binding in front of its tail.
         */
        BLOCK(254, 1),

        /**
         * A condition that contains the nested expression.
         */
        CONDITION(170, 1),

        /**
         * {@code match ... { n => n }}.
         */
        SCRUTINEE(254, 1),

        /**
         * {@code match 1 { _ => ... }}.
         */
        ARM(127, 1),

        /**
         * A sum of a {@code match} whose guard contains the nested expression.
         */
        GUARD(85, 1),

        /**
         * {@code [...][0]}.
         */
        INDEX(127, 1),

        /**
         * {@code Some((1, ...).1) ?? 1}.
         */
        COALESCE(63, 1),

        /**
         * {@code loop { break ...; }}, whose value leaves the loop by a completion.
         */
        LOOP(85, 1),

        /**
         * {@code loop { let _ = 1 + { break ... }; }}, whose value leaves the loop by a jump.
         */
        JUMP(51, 1),

        /**
         * {@code { for _ in 0..1 { let _ = ...; } 1 }}.
         */
        FOR_BODY(51, 1),

        /**
         * {@code S { x: ... }.x}.
         */
        STRUCT(127, 1),

        /**
         * {@code match "\{...}" { _ => 1 }}.
         */
        INTERPOLATION(127, 1),

        /**
         * {@code match "\{"\{...}"}" { _ => 1 }}, strings directly in each other.
         */
        STRINGS(254, 1),

        /**
         * {@code match [[...]] { _ => 1 }}, lists directly in each other.
         */
        LISTS(254, 1),

        /**
         * A call of a method with the nested expression as its argument.
         */
        METHOD(255, 1),

        /**
         * {@code { let mut v = [1]; v[0] += ...; v[0] }}.
         */
        UPDATE(127, 128),

        /**
         * {@code [1: 1][...]}, whose value is the nested key.
         */
        MAP_KEY(254, 1),

        /**
         * {@code op(0) ?? ...} for a value that is always absent.
         */
        ABSENT(255, 1),

        /**
         * {@code min(1, min(1, ...))}.
         */
        BUILTIN(255, 1),

        /**
         * {@code match "a".repeat(...) { _ => 1 }}, a call whose argument is the nested expression.
         */
        BUILTIN_TEXT(127, 1),

        /**
         * {@code match "\{...}".trim().trim() { _ => 1 }}, calls that are the receivers of each other.
         */
        BUILTIN_METHODS(253, 1);

        /**
         * Number of levels around a literal that reach 256 tree levels; the branch of an {@code if} is one of its own.
         */
        private final int levels;

        /**
         * Value of the deepest accepted nesting around 1.
         */
        private final int deepest;

        /**
         * Creates a shape.
         *
         * @param levels number of levels around a literal that reach 256 tree levels
         * @param deepest value of the deepest accepted nesting around 1
         */
        Shape(final int levels, final int deepest) {
            this.levels = levels;
            this.deepest = deepest;
        }

        /**
         * Nests an integer expression.
         *
         * @param program program with the functions {@code id}, {@code s} and {@code e}
         * @param inner expression in the middle
         * @param levels number of levels to put around it
         * @return the nested expression, of the type {@code int}
         */
        @NotNull
        private HirExpr nest(@NotNull final Program program, @NotNull final HirExpr inner, final int levels) {
            final HirFunction id = program.read("id");
            final HirExpr.StructOf struct = (HirExpr.StructOf) tail(program.read("s"));
            final HirExpr.VariantOf variant = (HirExpr.VariantOf) tail(program.read("e"));
            HirExpr result = inner;
            for (int level = 0; level < levels; level++) {
                result = switch (this) {
                    case SUM -> new HirExpr.Binary(BinaryOperator.ADD, ONE, result, CheckType.INT,
                            CompileSupport.SPAN);
                    case ARGUMENT -> new HirExpr.Call(id.symbol(), List.of(result), CheckType.INT,
                            CompileSupport.SPAN);
                    case FUNCTION_VALUE -> new HirExpr.CallValue(new HirExpr.FunctionValue(id.symbol(),
                            id.signature().functionType(), CompileSupport.SPAN), List.of(result), CheckType.INT,
                            CompileSupport.SPAN);
                    case RETURN -> level % 2 == 0 ? new HirExpr.Return(result, CompileSupport.SPAN)
                            : new HirExpr.Binary(BinaryOperator.ADD, ONE, result, CheckType.INT,
                            CompileSupport.SPAN);
                    case BLOCK -> new HirExpr.Block(List.of(new HirStmt.Let(null, false, ONE, CompileSupport.SPAN)),
                            result, CheckType.INT, CompileSupport.SPAN);
                    case CONDITION -> condition(result, level, levels);
                    case SCRUTINEE -> match(result, new HirPattern.Binding(new LocalId(5_000 + level, "n"), null,
                            CheckType.INT, CompileSupport.SPAN), null, new HirExpr.Local(
                            new LocalId(5_000 + level, "n"), CheckType.INT, CompileSupport.SPAN));
                    case ARM -> match(ONE, ANY, null, result);
                    case GUARD -> match(ONE, ANY, new HirExpr.Binary(BinaryOperator.EQUAL, ONE, result,
                            CheckType.BOOLEAN, CompileSupport.SPAN), ONE);
                    case INDEX -> new HirExpr.Index(new HirExpr.ListOf(List.of(result),
                            CheckType.listOf(CheckType.INT), CompileSupport.SPAN), number(0), CheckType.INT,
                            CompileSupport.SPAN);
                    case COALESCE -> {
                        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT));
                        yield new HirExpr.Coalesce(new HirExpr.OptionalOf(new HirExpr.Field(new HirExpr.TupleOf(
                                List.of(ONE, result), pair, CompileSupport.SPAN), 1, CheckType.INT,
                                CompileSupport.SPAN), CheckType.optionalOf(CheckType.INT), CompileSupport.SPAN), ONE,
                                CheckType.INT, CompileSupport.SPAN);
                    }
                    case LOOP -> new HirExpr.Loop(block(new HirExpr.Break(result, CompileSupport.SPAN)),
                            CheckType.INT, CompileSupport.SPAN);
                    case JUMP -> new HirExpr.Loop(new HirExpr.Block(List.of(new HirStmt.Let(null, false,
                            new HirExpr.Binary(BinaryOperator.ADD, ONE, new HirExpr.Break(result,
                                    CompileSupport.SPAN), CheckType.INT, CompileSupport.SPAN),
                            CompileSupport.SPAN)), null, CheckType.UNIT, CompileSupport.SPAN), CheckType.INT,
                            CompileSupport.SPAN);
                    case FOR_BODY -> new HirExpr.Block(List.of(new HirStmt.Expr(new HirExpr.ForRange(null,
                            number(0), ONE, false, new HirExpr.Block(List.of(new HirStmt.Let(null, false, result,
                            CompileSupport.SPAN)), null, CheckType.UNIT, CompileSupport.SPAN), CompileSupport.SPAN),
                            CompileSupport.SPAN)), ONE, CheckType.INT, CompileSupport.SPAN);
                    case STRUCT -> new HirExpr.Field(new HirExpr.StructOf(struct.declaration(),
                            List.of(new HirExpr.FieldValue(0, result)), null, struct.type(), CompileSupport.SPAN), 0,
                            CheckType.INT, CompileSupport.SPAN);
                    case INTERPOLATION -> match(new HirExpr.Interpolation(List.of(result), CompileSupport.SPAN),
                            new HirPattern.Wildcard(CheckType.STRING, CompileSupport.SPAN), null, ONE);
                    case STRINGS -> ignored(new HirExpr.Interpolation(List.of(result), CompileSupport.SPAN), level,
                            levels);
                    case LISTS -> ignored(new HirExpr.ListOf(List.of(result), CheckType.listOf(result.type()),
                            CompileSupport.SPAN), level, levels);
                    case METHOD -> new HirExpr.CallMethod(new MethodRef(variant.declaration(), "same"),
                            List.of(variant, result), CheckType.INT, CompileSupport.SPAN);
                    case UPDATE -> update(new LocalId(5_000 + level, "v"), result);
                    case MAP_KEY -> new HirExpr.Index(new HirExpr.MapOf(List.of(new HirExpr.MapOf.Entry(ONE, ONE)),
                            CheckType.mapOf(CheckType.INT, CheckType.INT), CompileSupport.SPAN), result,
                            CheckType.INT, CompileSupport.SPAN);
                    case ABSENT -> new HirExpr.Coalesce(new HirExpr.OptionalOf(null,
                            CheckType.optionalOf(CheckType.INT), CompileSupport.SPAN), result, CheckType.INT,
                            CompileSupport.SPAN);
                    case BUILTIN -> builtin("prelude.min", List.of(ONE, result), CheckType.INT);
                    case BUILTIN_TEXT -> match(builtin("string.repeat", List.of(new HirExpr.Literal(
                            XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN), result), CheckType.STRING),
                            new HirPattern.Wildcard(CheckType.STRING, CompileSupport.SPAN), null, ONE);
                    case BUILTIN_METHODS -> ignored(builtin("string.trim", List.of(level > 0 ? result
                            : new HirExpr.Interpolation(List.of(result), CompileSupport.SPAN)), CheckType.STRING),
                            level, levels);
                };
            }
            return result;
        }

        /**
         * Creates a call of a built-in function.
         *
         * @param name id of the function
         * @param arguments arguments, the receiver first
         * @param type type of the result
         * @return the call
         */
        @NotNull
        private static HirExpr builtin(@NotNull final String name, @NotNull final List<HirExpr> arguments,
                                       @NotNull final CheckType type) {
            return new HirExpr.CallBuiltin(Objects.requireNonNull(BuiltinSignatures.standard().find(name), name),
                    arguments, null, type, CompileSupport.SPAN);
        }

        /**
         * Puts the outermost of several nested values into {@code match ... { _ => 1 }}, so that an integer comes out.
         *
         * @param value nested value
         * @param level number of levels below
         * @param levels number of all levels
         * @return the value, or the match around it at the last level
         */
        @NotNull
        private static HirExpr ignored(@NotNull final HirExpr value, final int level, final int levels) {
            return level < levels - 1 ? value : match(value, new HirPattern.Wildcard(value.type(),
                    CompileSupport.SPAN), null, ONE);
        }

        /**
         * Returns the tail of a function body.
         *
         * @param function function whose body ends with a value
         * @return the tail
         */
        @NotNull
        private static HirExpr tail(@NotNull final HirFunction function) {
            return Objects.requireNonNull(((HirExpr.Block) function.body()).tail(), "tail");
        }

        /**
         * Creates a block that adds a value to the element of a list with one element and yields the sum.
         *
         * @param list local of the list
         * @param value value to add
         * @return the block
         */
        @NotNull
        private static HirExpr update(@NotNull final LocalId list, @NotNull final HirExpr value) {
            final CheckType type = CheckType.listOf(CheckType.INT);
            return new HirExpr.Block(List.of(
                    new HirStmt.Let(list, true, new HirExpr.ListOf(List.of(ONE), type, CompileSupport.SPAN),
                            CompileSupport.SPAN),
                    new HirStmt.Update(list, List.of(new HirStmt.Update.Step.Index(number(0), CheckType.INT)),
                            BinaryOperator.ADD, value, CompileSupport.SPAN)),
                    new HirExpr.Index(new HirExpr.Local(list, type, CompileSupport.SPAN), number(0), CheckType.INT,
                            CompileSupport.SPAN), CheckType.INT, CompileSupport.SPAN);
        }

        /**
         * Creates a match with one arm, and a second one for everything if the first has a guard.
         *
         * @param scrutinee tested value
         * @param pattern pattern of the first arm
         * @param guard guard of the first arm, or {@code null}
         * @param body body of the first arm
         * @return the node
         */
        @NotNull
        private static HirExpr match(@NotNull final HirExpr scrutinee, @NotNull final HirPattern pattern,
                                     @Nullable final HirExpr guard, @NotNull final HirExpr body) {
            final HirExpr.Match.Arm arm = new HirExpr.Match.Arm(pattern, guard, body, CompileSupport.SPAN);
            return new HirExpr.Match(scrutinee, guard == null ? List.of(arm) : List.of(arm,
                    new HirExpr.Match.Arm(ANY, null, number(2), CompileSupport.SPAN)), CheckType.INT,
                    CompileSupport.SPAN);
        }

        /**
         * Alternates between a comparison and a choice; an odd number of levels begins with a sum, so that an integer
         * comes out at the top.
         *
         * @param inner expression below
         * @param level number of levels below
         * @param levels number of all levels
         * @return the next level
         */
        @NotNull
        private static HirExpr condition(@NotNull final HirExpr inner, final int level, final int levels) {
            if (levels % 2 == 1 && level == 0) {
                return new HirExpr.Binary(BinaryOperator.ADD, ONE, inner, CheckType.INT, CompileSupport.SPAN);
            }
            return (level + levels) % 2 == 0
                    ? new HirExpr.Binary(BinaryOperator.EQUAL, ONE, inner, CheckType.BOOLEAN, CompileSupport.SPAN)
                    : new HirExpr.If(List.of(new HirExpr.If.Branch(inner, block(ONE))), block(number(2)),
                    CheckType.INT, CompileSupport.SPAN);
        }
    }
}
