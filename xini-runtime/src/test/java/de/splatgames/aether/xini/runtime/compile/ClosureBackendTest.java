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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the contract of the backend and of the scripts it returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClosureBackendTest {

    @Test
    @DisplayName("every reference argument is required")
    void rejectsNull() {
        final ClosureBackend backend = ClosureBackend.create(CompileSupport.source(Map.of()));
        final CompiledScript script = CompileSupport.compile(CompileSupport.body(List.of(), null, CheckType.UNIT));

        assertThatNullPointerException().isThrownBy(() -> ClosureBackend.create(null)).withMessage("source");
        assertThatNullPointerException().isThrownBy(() -> backend.compileBody(null, "server.port", false, false))
                .withMessage("body");
        assertThatNullPointerException().isThrownBy(() -> script.evaluate(null, CompileSupport.ENVIRONMENT))
                .withMessage("context");
        assertThatNullPointerException().isThrownBy(() -> script.evaluate(ExecutionContext.create(), null))
                .withMessage("environment");
        assertThatNullPointerException()
                .isThrownBy(() -> new UnsupportedFormException(null, CompileSupport.SPAN)).withMessage("form");
        assertThatNullPointerException().isThrownBy(() -> new UnsupportedFormException("Try", null))
                .withMessage("span");
    }

    @Test
    @DisplayName("an empty block evaluates to nothing and charges nothing")
    void runsAnEmptyBody() {
        final ExecutionContext context = ExecutionContext.create();
        final CompiledScript script = CompileSupport.compile(CompileSupport.body(List.of(), null, CheckType.UNIT));

        assertThat(script.evaluate(context, CompileSupport.ENVIRONMENT)).isNull();
        assertThat(context.stepsUsed()).isZero();
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("the verdicts of the caller come back unchanged")
    void keepsTheVerdicts() {
        final ClosureBackend backend = ClosureBackend.create(CompileSupport.source(Map.of()));
        final CheckedBody body = CompileSupport.body(List.of(), null, CheckType.UNIT);
        final CompiledScript secret = backend.compileBody(body, "server.port", true, false);
        final CompiledScript changing = backend.compileBody(body, "server.port", false, true);

        assertThat(backend.name()).isEqualTo("closure");
        assertThat(secret.isSecret()).isTrue();
        assertThat(secret.isVolatile()).isFalse();
        assertThat(changing.isSecret()).isFalse();
        assertThat(changing.isVolatile()).isTrue();
    }

    @Test
    @DisplayName("no description of an artefact shows a literal or a name of the script")
    void hidesTheScript() {
        final CompileSupport.Checked checked = CompileSupport.check("", "string",
                "let marker_name = \"marker-literal\"; marker_name");
        final ClosureBackend backend = ClosureBackend.create(CompileSupport.source(Map.of()));
        final CompiledScript script = backend.compileBody(checked.body(), "server.port", true, false);

        assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("marker-literal");
        assertThat(script).hasToString("CompiledScript[closure, secret=true, volatile=false]");
        assertThat(backend).hasToString("ClosureBackend[closure]");
    }

    @Test
    @DisplayName("a function takes and returns values of every carrier")
    void callsFunctions() {
        assertThat(call("fn f() -> int { 7 }")).isEqualTo(CallOutcome.value(XiniValue.of(7)));
        assertThat(call("fn f(a: int, b: int) -> int { a - b }", XiniValue.of(9), XiniValue.of(2)))
                .isEqualTo(CallOutcome.value(XiniValue.of(7)));
        assertThat(call("fn f(a: double, b: boolean, c: string, d: double) -> double { if b { d } else { a } }",
                XiniValue.of(1.5), XiniValue.of(true), XiniValue.of("x"), XiniValue.of(-0.0)))
                .isEqualTo(CallOutcome.value(XiniValue.of(-0.0)));
        assertThat(call("fn f(a: boolean) -> boolean { !a }", XiniValue.of(true)))
                .isEqualTo(CallOutcome.value(XiniValue.of(false)));
        assertThat(call("fn f(a: string) -> string { a + a }", XiniValue.of("ab")))
                .isEqualTo(CallOutcome.value(XiniValue.of("abab")));
        assertThat(call("fn f(a: int) { }", XiniValue.of(1))).isEqualTo(CallOutcome.nothing());
        final Program optional = Program.of("fn f(a: int?) -> int { a ?? 9 }");
        assertThat(ClosureBackend.create(optional).compileFunction(optional.item("f")).call(ExecutionContext.create(),
                CompileSupport.ENVIRONMENT, Arrays.asList((XiniValue) null)))
                .isEqualTo(CallOutcome.value(XiniValue.of(9)));
    }

    @Test
    @DisplayName("a function refuses null and arguments that do not fit, before it charges anything")
    void refusesWrongArguments() {
        final Program program = Program.of("fn f(a: int, b: string) -> int { a }");
        final CompiledFunction function = ClosureBackend.create(program).compileFunction(program.item("f"));
        final ExecutionContext context = ExecutionContext.create();
        final List<XiniValue> arguments = List.of(XiniValue.of(1), XiniValue.of("x"));

        assertThat(function.signature()).isEqualTo(program.read("f").signature());
        assertThatNullPointerException()
                .isThrownBy(() -> ClosureBackend.create(program).compileFunction(null)).withMessage("function");
        assertThatNullPointerException()
                .isThrownBy(() -> function.call(null, CompileSupport.ENVIRONMENT, arguments)).withMessage("context");
        assertThatNullPointerException().isThrownBy(() -> function.call(context, null, arguments))
                .withMessage("environment");
        assertThatNullPointerException()
                .isThrownBy(() -> function.call(context, CompileSupport.ENVIRONMENT, null)).withMessage("arguments");
        assertThatNullPointerException().isThrownBy(() -> function.call(context, CompileSupport.ENVIRONMENT,
                Arrays.asList(XiniValue.of(1), null))).withMessage("argument");
        for (final List<XiniValue> wrong : List.of(List.<XiniValue>of(), List.<XiniValue>of(XiniValue.of(1)),
                List.<XiniValue>of(XiniValue.of(1), XiniValue.of("x"), XiniValue.of(2)))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> function.call(context, CompileSupport.ENVIRONMENT, wrong))
                    .withMessage("the function takes 2 arguments, not " + wrong.size());
        }
        assertThatIllegalArgumentException().isThrownBy(() -> function.call(context, CompileSupport.ENVIRONMENT,
                        List.of(XiniValue.of("marker-literal"), XiniValue.of("x"))))
                .satisfies(refusal -> assertThat(refusal.getMessage()).doesNotContain("marker-literal"));
        assertThat(context.stepsUsed()).isZero();
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("a function with a result gives its value for Ok and its error for Err")
    void callsResultFunctions() {
        final String sign = "fn f(a: int) -> Result<int, string> { if a < 0 { Err(\"negative\") } else { Ok(a) } }";

        assertThat(call(sign, XiniValue.of(5))).isEqualTo(CallOutcome.value(XiniValue.of(5)));
        assertThat(call(sign, XiniValue.of(-1))).isEqualTo(CallOutcome.error(XiniValue.of("negative")));
        assertThat(call("fn f() -> Result<(), string> { Ok(()) }")).isEqualTo(CallOutcome.nothing());
        assertThat(call("fn f() -> Result<(), int> { Err(3) }")).isEqualTo(CallOutcome.error(XiniValue.of(3)));
        assertThat(call("fn f() -> Result<int?, string> { Ok(None) }")).isEqualTo(CallOutcome.nothing());
        assertThat(call("fn f() -> Result<int?, string> { Ok(Some(2)) }"))
                .isEqualTo(CallOutcome.value(XiniValue.of(2)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a function the host cannot call is refused, and its callers still compile")
    @CsvSource(delimiter = '~', textBlock = """
            fn f(g: fn(int) -> int) -> int { g(1) } ~ no configuration key has the type fn(int) -> int
            fn f() -> Result<fn(int) -> int, string> { Ok(inc) } ~ no configuration key has the type fn(int) -> int
            fn f() -> Result<int, fn(int) -> int> { Ok(1) }      ~ no configuration key has the type fn(int) -> int
            fn f() -> Result<int, int?> { Ok(1) } ~ the error of a function the host calls cannot be absent
            fn f() -> fn(int) -> int { inc }        ~ no configuration key has the type fn(int) -> int
            """)
    void refusesSignatures(@NotNull final String function, @NotNull final String message) {
        final Program program = Program.of("fn inc(x: int) -> int { x + 1 } " + function);
        final ClosureBackend backend = ClosureBackend.create(program);

        assertThatIllegalArgumentException().isThrownBy(() -> backend.compileFunction(program.item("f")))
                .withMessage(message);
        assertThat(backend.compileFunction(program.item("inc"))
                .call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1))))
                .isEqualTo(CallOutcome.value(XiniValue.of(2)));
    }

    @Test
    @DisplayName("an item of another kind is no function")
    void refusesOtherItems() {
        final Program program = Program.of("fn f() -> int { 1 }");
        final XiniSymbol.Item function = program.item("f");

        assertThatIllegalArgumentException().isThrownBy(() -> ClosureBackend.create(program)
                .compileFunction(new XiniSymbol.Item(function.name(), ItemKind.STRUCT, function.file())));
        assertThat(program.requests()).isEmpty();
    }

    @Test
    @DisplayName("a body that does not fit its signature is refused")
    void refusesUnfitBodies() {
        final Program program = Program.of("fn f() -> int { 1 }");
        final HirExpr text = new HirExpr.Literal(XiniValue.of("marker-literal"), CheckType.STRING,
                CompileSupport.SPAN);

        assertThatIllegalArgumentException().isThrownBy(() -> ClosureBackend.create(program.replace("f", text))
                .compileFunction(program.item("f"))).withMessage("a function of the type int yields string");
        assertThatIllegalArgumentException().isThrownBy(() -> ClosureBackend.create(
                program.replace("f", new HirExpr.Return(text, CompileSupport.SPAN))).compileFunction(program.item("f")))
                .withMessage("a body of the type int returns string");
    }

    @Test
    @DisplayName("no function or closure shows a name or a value of the script")
    void hidesFunctions() {
        final Program program = Program.of("fn marker_f(marker_x: string) -> string {"
                + " let marker_c = || marker_x + \"marker-literal\"; marker_c() }");
        final ClosureBackend backend = ClosureBackend.create(program);
        final CompiledFunction function = backend.compileFunction(program.item("marker_f"));
        final Linker linker = new Linker(program, new HashMap<>(), new StructuralTexts());
        final Target target = linker.target(program.item("marker_f"));
        linker.link();
        final Closure closure = new Closure(new Closure.Form(target.unit(), new int[0], new int[0], new int[0],
                new int[0]), target.unit().open(new Run(CompileSupport.ENVIRONMENT)));

        for (final Object artefact : List.of(backend, function, target, closure, target.unit(), linker)) {
            assertThat(artefact.toString()).doesNotContainIgnoringCase("marker");
        }
    }

    @Test
    @DisplayName("one script may be evaluated again and starts with fresh locals")
    void runsTwice() {
        final CompiledScript script = CompileSupport.compile(
                CompileSupport.check("", "int", "let mut a = 1; a += 1; a").body());

        assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("2");
        assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("2");
    }

    @Test
    @DisplayName("a result no key can have is an argument error")
    void rejectsForeignResults() {
        final LocalId local = new LocalId(0, "f");
        final CheckType function = CheckType.functionOf(List.of(), CheckType.INT);
        final HirExpr never = new HirExpr.Return(null, CompileSupport.SPAN);
        final CheckedBody body = CompileSupport.body(
                List.of(new HirStmt.Let(local, false, never, CompileSupport.SPAN)),
                new HirExpr.Local(local, function, CompileSupport.SPAN), function);

        assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.compile(body));
    }

    @Test
    @DisplayName("a frame holds 65,536 slots of one kind and one more is an argument error")
    void limitsLocals() {
        final int objects = 65_535;

        assertThat(CompileSupport.outcome(locals(objects, XiniValue.of("x"), CheckType.STRING))).isEqualTo("()");
        assertThat(CompileSupport.outcome(locals(65_536, XiniValue.of(1), CheckType.INT))).isEqualTo("()");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CompileSupport.compile(locals(objects + 1, XiniValue.of("x"), CheckType.STRING)))
                .withMessageContaining("65536");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CompileSupport.compile(locals(65_537, XiniValue.of(1), CheckType.INT)))
                .withMessageContaining("65536");
    }

    @Test
    @DisplayName("a tree as deep as the type checker allows compiles and one level more is an argument error")
    void limitsDepth() {
        assertThat(CompileSupport.outcome(nested(TypeChecker.MAX_DEPTH))).isEqualTo("()");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CompileSupport.compile(nested(TypeChecker.MAX_DEPTH + 1)))
                .withMessageContaining("256");
    }

    @Test
    @DisplayName("a call that is never reached must fit the signature of its function all the same")
    void checksUnreachedCalls() {
        final Program program = Program.of("fn two(x: int, y: int) -> int { x }");
        final XiniSymbol.Item two = program.item("two");
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirExpr text = new HirExpr.Literal(XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN);
        final HirExpr leaving = new HirExpr.Return(one, CompileSupport.SPAN);
        final HirExpr value = new HirExpr.FunctionValue(two, program.read("two").signature().functionType(),
                CompileSupport.SPAN);

        for (final List<HirExpr> arguments : List.of(List.of(leaving), List.of(leaving, one, one),
                List.of(leaving, text), List.of(text, leaving))) {
            for (final HirExpr call : List.of(new HirExpr.Call(two, arguments, CheckType.NEVER, CompileSupport.SPAN),
                    new HirExpr.CallValue(value, arguments, CheckType.NEVER, CompileSupport.SPAN))) {
                assertThatIllegalArgumentException().as(call.toString()).isThrownBy(() -> ClosureBackend
                        .create(program).compileBody(CompileSupport.body(List.of(), call, CheckType.NEVER),
                                "server.port", false, false));
            }
        }
        assertThat(CompileSupport.show(ClosureBackend.create(program).compileBody(CompileSupport.body(List.of(),
                new HirExpr.Call(two, List.of(one, leaving), CheckType.NEVER, CompileSupport.SPAN), CheckType.NEVER),
                "server.port", false, false).evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                .isEqualTo("1");
    }

    @Test
    @DisplayName("a value that an if without else or a block without tail cannot give is an argument error")
    void rejectsMissingValues() {
        final HirExpr yes = new HirExpr.Literal(XiniValue.of(true), CheckType.BOOLEAN, CompileSupport.SPAN);
        for (final HirExpr value : List.of(
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN),
                new HirExpr.Literal(XiniValue.of(1.5), CheckType.DOUBLE, CompileSupport.SPAN), yes,
                new HirExpr.Literal(XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN),
                new HirExpr.Return(null, CompileSupport.SPAN))) {
            final CheckType type = value.type();
            final HirExpr conditional = new HirExpr.If(List.of(new HirExpr.If.Branch(yes, new HirExpr.Block(
                    List.of(), value, type, CompileSupport.SPAN))), null, type, CompileSupport.SPAN);
            final List<HirExpr> broken = new ArrayList<>(List.of(conditional));
            if (type.form() != CheckType.Form.NEVER) {
                broken.add(new HirExpr.Block(List.of(), null, type, CompileSupport.SPAN));
            }
            for (final HirExpr node : broken) {
                assertThatIllegalArgumentException().as("tail %s", node).isThrownBy(() -> CompileSupport.compile(
                        CompileSupport.body(List.of(), node, type)));
                assertThatIllegalArgumentException().as("value %s", node).isThrownBy(() -> CompileSupport.compile(
                        CompileSupport.body(List.of(new HirStmt.Let(new LocalId(0, "v"), false, node,
                                CompileSupport.SPAN)), null, CheckType.UNIT)));
                assertThatIllegalArgumentException().as("statement %s", node).isThrownBy(() -> CompileSupport
                        .compile(CompileSupport.body(List.of(new HirStmt.Expr(node, CompileSupport.SPAN)), null,
                                CheckType.UNIT)));
            }
        }
    }

    @Test
    @DisplayName("a local that is bound twice or not at all is an argument error")
    void rejectsBrokenBindings() {
        final LocalId local = new LocalId(0, "v");
        final HirStmt let = new HirStmt.Let(local, false,
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN), CompileSupport.SPAN);
        final HirExpr read = new HirExpr.Local(local, CheckType.INT, CompileSupport.SPAN);

        assertThatIllegalArgumentException().isThrownBy(
                () -> CompileSupport.compile(CompileSupport.body(List.of(let, let), null, CheckType.UNIT)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> CompileSupport.compile(CompileSupport.body(List.of(), read, CheckType.INT)));
    }

    @Test
    @DisplayName("a deserialized refusal keeps its form and has no location")
    void serializesRefusals() throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(new UnsupportedFormException("Try", CompileSupport.SPAN));
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            final UnsupportedFormException copy = (UnsupportedFormException) in.readObject();

            assertThat(copy.form()).isEqualTo("Try");
            assertThatIllegalStateException().isThrownBy(copy::span);
        }
    }

    /**
     * Builds a body that binds many locals.
     *
     * @param count number of locals
     * @param value value of each
     * @param type type of each
     * @return the body
     */
    @NotNull
    private static CheckedBody locals(final int count, @NotNull final XiniValue value,
                                      @NotNull final CheckType type) {
        final HirExpr literal = new HirExpr.Literal(value, type, CompileSupport.SPAN);
        final List<HirStmt> statements = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            statements.add(new HirStmt.Let(new LocalId(index, "v"), false, literal, CompileSupport.SPAN));
        }
        return CompileSupport.body(statements, null, CheckType.UNIT);
    }

    /**
     * Builds nested blocks.
     *
     * @param levels number of blocks, the body included
     * @return the body
     */
    @NotNull
    private static CheckedBody nested(final int levels) {
        HirExpr.Block block = new HirExpr.Block(List.of(), null, CheckType.UNIT, CompileSupport.SPAN);
        for (int level = 1; level < levels; level++) {
            block = new HirExpr.Block(List.of(), block, CheckType.UNIT, CompileSupport.SPAN);
        }
        return new CheckedBody(block, List.of());
    }

    /**
     * Compiles the function {@code f} and calls it once.
     *
     * @param text declaration of the function
     * @param arguments arguments
     * @return the outcome
     */
    @NotNull
    private static CallOutcome call(@NotNull final String text, @NotNull final XiniValue... arguments) {
        final Program program = Program.of(text);
        return ClosureBackend.create(program).compileFunction(program.item("f"))
                .call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, List.of(arguments));
    }
}
