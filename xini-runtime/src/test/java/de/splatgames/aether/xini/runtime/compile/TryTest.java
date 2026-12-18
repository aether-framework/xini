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
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies what {@code ?} and {@code ??} do with a value, an absent value and an error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TryTest {

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn one(x: int) -> int { x }"
            + " fn res(x: int) -> Result<int, string> { if x > 0 { Ok(x) } else { Err(\"bad\") } }"
            + " fn opt(x: int) -> int? { if x > 0 { Some(x) } else { None } }"
            + " fn sum(x: int, y: int) -> Result<int, string> { Ok(res(x)? + res(y)?) }"
            + " fn add(x: int, y: int) -> int? { let v = 1 + opt(x)?; opt(y)?; Some(v) }"
            + " fn text(r: Result<int, string>) -> string { match r { Ok(_) => \"ok\", Err(e) => e } }\n";

    @ParameterizedTest(name = "{1}")
    @DisplayName("? unwraps or leaves its function with the absent value or the error")
    @CsvSource(delimiter = '~', textBlock = """
            int    ~ match sum(1, 2) { Ok(v) => v, Err(_) => 0 }                        ~ 3
            string ~ text(sum(1, 2)) + text(sum(0, 2)) + text(sum(1, 0))                ~ okbadbad
            int    ~ match add(1, 2) { Some(v) => v, None => 0 }                        ~ 2
            int    ~ match add(0, 2) { Some(v) => v, None => 9 }                        ~ 9
            int    ~ match add(1, 0) { Some(v) => v, None => 9 }                        ~ 9
            int    ~ let f = |x: int| -> int? { Some(opt(x)? + 1) }; (f(2) ?? 0) * 10 + (f(0) ?? 7) ~ 37
            int    ~ opt(3) ?? 5                                                        ~ 3
            int    ~ opt(0) ?? 5                                                        ~ 5
            int    ~ opt(0) ?? opt(4) ?? 5                                              ~ 4
            int    ~ opt(0) ?? opt(0) ?? 5                                              ~ 5
            int    ~ res(3) ?? 5                                                        ~ 3
            int    ~ res(0) ?? 5                                                        ~ 5
            int    ~ opt(3) ?? (return 5)                                               ~ 3
            int    ~ opt(0) ?? (return 5)                                               ~ 5
            int    ~ opt(return 8) ?? 1                                                 ~ 8
            int    ~ 1 + (opt(0) ?? 5)                                                    ~ 6
            """)
    void unwrapsOrLeaves(@NotNull final String type, @NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the right side of ?? runs only if it is needed, and what passes through is not charged again")
    @CsvSource(delimiter = '~', textBlock = """
            opt(1) ?? one(2)                                     ~ 1 ~ 1 ~ 2
            opt(0) ?? one(2)                                     ~ 2 ~ 2 ~ 0
            let v = opt(1) ?? opt(2); v ?? 0                     ~ 1 ~ 1 ~ 2
            let v = opt(0) ?? opt(2); v ?? 0                     ~ 2 ~ 2 ~ 2
            match sum(0, 1) { Ok(v) => v, Err(_) => 4 }          ~ 4 ~ 2 ~ 2
            match add(0, 1) { Some(v) => v, None => 4 }          ~ 4 ~ 2 ~ 0
            """)
    void chargesNothingItself(@NotNull final String body, @NotNull final String expected, final long steps,
                              final long units) {
        Program.of(ITEMS + "fn t() -> int { " + body + " }").requireCharges(expected, steps, units);
    }

    @Test
    @DisplayName("an absent value ends a computed value as absent")
    void yieldsNone() {
        final Program program = Program.of(ITEMS + "fn t() -> int? { Some(1) }");
        final HirExpr absent = call(program, "opt", 0);
        final HirExpr present = call(program, "opt", 6);

        assertThat(evaluate(program, HirExpr.Try.Mode.YIELD_NONE, absent, false)).isEqualTo("()");
        assertThat(evaluate(program, HirExpr.Try.Mode.YIELD_NONE, present, false)).isEqualTo("6");
    }

    @Test
    @DisplayName("an error ends a computed value with a trap that names the value and shows the error")
    void trapsWithTheError() {
        final Program program = Program.of(ITEMS + "fn t() -> int { 1 }");

        assertThat(evaluate(program, HirExpr.Try.Mode.TRAP, call(program, "res", 6), false)).isEqualTo("6");
        final XiniTrap trap = trap(program, call(program, "res", 0), false);
        assertThat(trap.code().id()).isEqualTo("XINI3008");
        assertThat(trap.location()).isEqualTo(CompileSupport.SPAN);
        assertThat(trap.trapMessage().toPlainString()).isEqualTo("unhandled error in computed value server.port: bad");
    }

    @Test
    @DisplayName("the trap of a secret value shows neither the error nor what the value is called")
    void hidesTheErrorOfASecret() {
        final Program program = Program.of(ITEMS + "fn t() -> int { 1 }");
        final XiniTrap trap = trap(program, call(program, "res", 0), true);

        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("unhandled error in a computed value");
        assertThat(trap.location()).isEqualTo(CompileSupport.SPAN);
        assertThat(trap.trapMessage().toString() + trap.getMessage() + trap).doesNotContain("bad");
    }

    @Test
    @DisplayName("the text of a failed parse reaches the trap of a value, and never the trap of a secret one")
    void hidesTheTextOfAFailedParse() {
        final Program program = Program.of("fn bad() -> Result<int, string> { \"hunter2\".parse<int>() }"
                + " fn t() -> int { 1 }");
        final HirExpr call = new HirExpr.Call(program.item("bad"), List.of(), program.read("bad").signature().result(),
                CompileSupport.SPAN);

        final XiniTrap open = trap(program, call, false);
        final XiniTrap hidden = trap(program, call, true);

        assertThat(open.code().id()).isEqualTo("XINI3008");
        assertThat(open.trapMessage().toPlainString()).contains("hunter2");
        assertThat(hidden.trapMessage().toPlainString()).isEqualTo("unhandled error in a computed value");
        assertThat(hidden.trapMessage().toString() + hidden.getMessage() + hidden).doesNotContain("hunter2");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an error is shown as its text, or as its type if it has none")
    @CsvSource(delimiter = '~', textBlock = """
            int       ~ -4       ~ -4
            u64       ~ 18446744073709551615 ~ 18446744073709551615
            double    ~ 1.50     ~ 1.5
            boolean   ~ true     ~ true
            char      ~ "x"      ~ x
            List<int>     ~ [1]      ~ List<int>
            """)
    void showsScalars(@NotNull final String type, @NotNull final String value, @NotNull final String shown) {
        final Program program = Program.of("fn t() -> int { 1 } fn bad() -> Result<int, " + type + "> { Err(" + value
                + ") }");
        final HirExpr call = new HirExpr.Call(program.item("bad"), List.of(), program.read("bad").signature().result(),
                CompileSupport.SPAN);

        assertThat(trap(program, call, false).trapMessage().toPlainString())
                .isEqualTo("unhandled error in computed value server.port: " + shown);
    }

    @Test
    @DisplayName("a long error is cut at 1024 units and never inside a character")
    void cutsLongErrors() {
        for (final String text : List.of("a".repeat(1_025), "a".repeat(1_023) + "😀")) {
            final CheckType type = CheckType.resultOf(CheckType.INT, CheckType.STRING);
            final HirExpr error = new HirExpr.ResultOf(false, new HirExpr.Literal(XiniValue.of(text),
                    CheckType.STRING, CompileSupport.SPAN), type, CompileSupport.SPAN);
            final String cut = text.substring(0, text.length() - (text.endsWith("a") ? 1 : 2));

            assertThat(trap(Program.of("fn t() -> int { 1 }"), error, false).trapMessage().toPlainString())
                    .isEqualTo("unhandled error in computed value server.port: " + cut);
        }
    }

    @Test
    @DisplayName("the ? of a check returns the error as the ? of a function does")
    void returnsTheErrorOfACheck() {
        final Program program = Program.of(ITEMS + "fn check() -> Result<(), string> { Ok(()) }"
                + " fn t() -> string { match check() { Ok(_) => \"ok\", Err(e) => e } }");
        final CheckType type = CheckType.resultOf(CheckType.UNIT, CheckType.STRING);
        final HirExpr done = new HirExpr.ResultOf(true, new HirExpr.Unit(CompileSupport.SPAN), type,
                CompileSupport.SPAN);

        for (final int argument : new int[]{0, 1}) {
            final HirExpr attempt = new HirExpr.Try(call(program, "res", argument), HirExpr.Try.Mode.FAIL_CHECK,
                    CheckType.INT, CompileSupport.SPAN);
            program.replace("check", new HirExpr.Block(List.of(new HirStmt.Expr(attempt, CompileSupport.SPAN)), done,
                    type, CompileSupport.SPAN));
            assertThat(program.run(ExecutionContext.create())).isEqualTo(argument == 0 ? "bad" : "ok");
        }
    }

    @Test
    @DisplayName("a ? whose body cannot end with its error is an argument error")
    void refusesMisplacedOperators() {
        final Program program = Program.of(ITEMS + "fn t() -> int { 1 }");

        assertThatIllegalArgumentException().isThrownBy(() -> evaluate(program, HirExpr.Try.Mode.RETURN,
                call(program, "res", 1), false));
        assertThatIllegalArgumentException().isThrownBy(() -> evaluate(program, HirExpr.Try.Mode.TRAP,
                call(program, "opt", 1), false));
        assertThatIllegalArgumentException().isThrownBy(() -> evaluate(program, HirExpr.Try.Mode.YIELD_NONE,
                call(program, "res", 1), false));
        program.replace("one", new HirExpr.Try(call(program, "res", 1), HirExpr.Try.Mode.TRAP, CheckType.INT,
                CompileSupport.SPAN));
        assertThatIllegalArgumentException().isThrownBy(() -> ClosureBackend.create(program)
                .compileFunction(program.item("one")));
    }

    /**
     * Creates a call with one number.
     *
     * @param program program with the function
     * @param function name of the function
     * @param argument argument
     * @return the node
     */
    @NotNull
    private static HirExpr call(@NotNull final Program program, @NotNull final String function, final int argument) {
        return new HirExpr.Call(program.item(function), List.of(new HirExpr.Literal(XiniValue.of(argument),
                CheckType.INT, CompileSupport.SPAN)), program.read(function).signature().result(),
                CompileSupport.SPAN);
    }

    /**
     * Evaluates a computed value that consists of one {@code ?}, in {@code Some} if its absent value is the result.
     *
     * @param program program with the functions
     * @param mode what happens without a value
     * @param operand operand
     * @param secret whether the value is secret
     * @return the result
     */
    @NotNull
    private static String evaluate(@NotNull final Program program, @NotNull final HirExpr.Try.Mode mode,
                                   @NotNull final HirExpr operand, final boolean secret) {
        final HirExpr attempt = new HirExpr.Try(operand, mode, CheckType.INT, CompileSupport.SPAN);
        final CheckType optional = CheckType.optionalOf(CheckType.INT);
        final HirExpr tail = mode == HirExpr.Try.Mode.YIELD_NONE
                ? new HirExpr.OptionalOf(attempt, optional, CompileSupport.SPAN) : attempt;
        return CompileSupport.show(ClosureBackend.create(program)
                .compileBody(CompileSupport.body(List.of(), tail, tail.type()), "server.port", secret, false)
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT));
    }

    /**
     * Evaluates a computed value that ends with an error.
     *
     * @param program program with the functions
     * @param operand operand of the {@code ?}
     * @param secret whether the value is secret
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Program program, @NotNull final HirExpr operand,
                                 final boolean secret) {
        return assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> evaluate(program, HirExpr.Try.Mode.TRAP, operand, secret)).actual();
    }
}
