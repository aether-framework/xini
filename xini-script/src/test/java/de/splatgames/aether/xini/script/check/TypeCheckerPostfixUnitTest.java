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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the postfix form of a unit name, {@code e.u}: which reading of {@code .name} applies, which unit it is,
 * the receiver rule and the multiplication it lowers to. The rows whose receiver is a configuration path are in
 * {@code internal.PostfixUnitPathTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerPostfixUnitTest {
    /**
     * A public quantity type of another module, which the root file does not import.
     */
    private static final String GAME = "#xini 1\n#module app.game\npub unit Lumens: long { lm = 1, klm = 1000lm }\n";
    /**
     * Header and unit declarations of the root file.
     */
    private static final String ROOT = """
            #xini 1
            #module app.main
            #scripts allow
            #include 'game.xini'
            #define PORT 8080
            #define BIG 3000000000
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            unit Px: u8 { px = 1 }
            """;
    /**
     * Items of the script block.
     */
    private static final String ITEMS = """
            struct Endpoint { port: int }
            struct Timer { sec: int }
            fn min(a: int, b: int) -> int = a;
            """;
    /**
     * Bindings of every receiver type; the expression under test is the statement after them.
     */
    private static final String BINDINGS = """
            let v8: i8 = 1;
            let v16: i16 = 1;
            let vi: int = 1;
            let vl: long = 1;
            let w8: u8 = 1;
            let w16: u16 = 1;
            let w32: u32 = 1;
            let w64: u64 = 1;
            let x: double = 1.5;
            let p = Endpoint { port: 1 };
            let tm = Timer { sec: 1 };
            let tk: Ticks = 5t;
            let tu = (1, 2);
            """;
    /**
     * Index of the statement after {@link #BINDINGS}.
     */
    private static final int TESTED = 13;

    /**
     * Checks function {@code f} of a root file whose unit declarations are extended.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param body statements and tail of {@code f}, which returns an {@code int}
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome run(@NotNull final String extra, @NotNull final String body) {
        return CheckSupport.run(Map.of("root.xini", ROOT + extra + script(body), "game.xini", GAME), "root.xini",
                "f");
    }

    /**
     * Writes the script block of a case.
     *
     * @param body statements and tail of {@code f}
     * @return the script block
     */
    @NotNull
    private static String script(@NotNull final String body) {
        return "script {\n" + ITEMS + "fn f() -> int {\n" + body + "\n}\n}\n";
    }

    /**
     * Types an expression after {@link #BINDINGS}.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param expression the expression
     * @return the name of its type, or the error codes when there are errors
     */
    @NotNull
    private static String typed(@NotNull final String extra, @NotNull final String expression) {
        final CheckSupport.Outcome outcome = run(extra, BINDINGS + "let r = " + expression + ";\n0");
        return outcome.errors().isEmpty() ? CheckSupport.letValue(outcome, TESTED).type().name()
                : String.join(",", outcome.errors());
    }

    /**
     * Types an expression after {@link #BINDINGS} in the root file of {@link #ROOT}.
     *
     * @param expression the expression
     * @return the name of its type, or the error codes when there are errors
     */
    @NotNull
    private static String typed(@NotNull final String expression) {
        return typed("", expression);
    }

    /**
     * Returns the typed node of an expression after {@link #BINDINGS}, which must have no error.
     *
     * @param expression the expression
     * @return the node
     */
    @NotNull
    private static HirExpr node(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = run("", BINDINGS + "let r = " + expression + ";\n0");
        assertThat(outcome.errors()).as(expression).isEmpty();
        return CheckSupport.letValue(outcome, TESTED);
    }

    /**
     * Checks function {@code f} and describes every error in one line, in a plain or in a secret script.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param body statements and tail of {@code f}
     * @param masked whether the environment is the one of a secret script
     * @return code, message, labelled text and help notes of every error
     */
    @NotNull
    private static List<String> described(@NotNull final String extra, @NotNull final String body,
                                          final boolean masked) {
        final String text = ROOT + extra + script(body);
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", text, "game.xini", GAME),
                "root.xini", "f", Budget.builder().build());
        final CheckEnvironment environment = masked ? prepared.environment().masked() : prepared.environment();
        TypeChecker.create(environment).checkFunction(prepared.item(), prepared.declaration());
        return prepared.diagnostics().snapshot().all().stream().filter(found -> found.severity() != Severity.WARNING)
                .map(found -> line(found, text)).toList();
    }

    /**
     * Describes the errors of an expression after {@link #BINDINGS} in a plain script.
     *
     * @param expression the expression
     * @return code, message, labelled text and help notes of every error
     */
    @NotNull
    private static List<String> described(@NotNull final String expression) {
        return described("", BINDINGS + "let r = " + expression + ";\n0", false);
    }

    /**
     * Describes one diagnostic in one line.
     *
     * @param diagnostic the diagnostic
     * @param text the root file's text, which the anchor points into
     * @return code, message, anchored text and help notes
     */
    @NotNull
    private static String line(@NotNull final Diagnostic diagnostic, @NotNull final String text) {
        final StringBuilder line = new StringBuilder(diagnostic.code() == null ? "BUG"
                : Objects.requireNonNull(diagnostic.code()).id())
                .append(' ').append(diagnostic.message().toPlainString())
                .append(" @ ").append(text, diagnostic.anchorSpan().start(), diagnostic.anchorSpan().end());
        diagnostic.notes().stream().filter(note -> note.kind() == NoteKind.HELP)
                .forEach(note -> line.append(" | ").append(note.message().toPlainString()));
        return line.toString();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("post-table: the rows of the postfix unit table that need no configuration path")
    @CsvSource(delimiter = '~', textBlock = """
            30.sec                    ~ Ticks
            vl.MiB                    ~ size
            vi.min(3)                 ~ XINI2209
            2.5.heart                 ~ XINI2323
            vl.hp                     ~ XINI2323
            30s.ms                    ~ XINI2323
            Health::MAX.count().heart ~ Health
            (-1).KB                   ~ size
            p.sec                     ~ XINI2209
            vi.parsec                 ~ XINI2209
            """)
    void table(@NotNull final String expression, @NotNull final String expected) {
        assertThat(typed(expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("post-table: 4.sec with Ticks and Frames in scope and no expected type is XINI2212")
    void tableAmbiguous() {
        assertThat(described("unit Frames: long { fr = 1, sec = 24fr }\n", BINDINGS + "let r = 4.sec;\n0", false))
                .containsExactly("XINI2212 unit `sec` is declared by `Ticks` and `Frames` @ 4.sec"
                        + " | write `Ticks::sec(4)`, `Frames::sec(4)` or annotate the type");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("post-builtin-each: every built-in duration and size unit applies to an integer")
    @CsvSource(delimiter = '~', textBlock = """
            vi.h   ~ duration
            vi.min ~ duration
            vi.s   ~ duration
            vi.ms  ~ duration
            vi.us  ~ duration
            vi.ns  ~ duration
            vi.B   ~ size
            vi.KB  ~ size
            vi.MB  ~ size
            vi.GB  ~ size
            vi.TB  ~ size
            vi.PB  ~ size
            vi.KiB ~ size
            vi.MiB ~ size
            vi.GiB ~ size
            vi.TiB ~ size
            vi.PiB ~ size
            """)
    void builtIns(@NotNull final String expression, @NotNull final String expected) {
        assertThat(typed(expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("post-method-parens: n.min(3) is a method lookup and n.min is minutes")
    void methodParentheses() {
        assertAll(
                () -> assertThat(described("vi.min(3)")).containsExactly(
                        "XINI2209 no field or method `min` on type `int` @ min"),
                () -> assertThat(typed("vi.min")).isEqualTo("duration"));
    }

    @Test
    @DisplayName("post-struct-field: a struct field named like a unit is the field, a missing one names no unit")
    void structField() {
        assertAll(
                () -> assertThat(typed("tm.sec")).isEqualTo("int"),
                () -> assertThat(described("p.nope")).containsExactly(
                        "XINI2209 no field or method `nope` on type `Endpoint` @ nope"),
                () -> assertThat(described("p.sec")).containsExactly(
                        "XINI2209 no field or method `sec` on type `Endpoint` @ sec"));
    }

    @Test
    @DisplayName("post-tuple-index: t.0 on a tuple keeps its meaning")
    void tupleIndex() {
        assertThat(typed("tu.0")).isEqualTo("int");
    }

    @Test
    @DisplayName("post-local-coexists: a local sec, a function min(a, b) and the units sec and min coexist")
    void localCoexists() {
        final CheckSupport.Outcome outcome = run("", BINDINGS
                + "let sec = 2;\nlet a = min(sec, 3);\nlet b = sec.sec;\nlet c = vi.min;\n0");

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 1).type().name()).isEqualTo("int"),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 2).type().name()).isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 3).type().name()).isEqualTo("duration"));
    }

    @Test
    @DisplayName("post-symbol: an integer symbol adapts to the base type as a receiver")
    void symbol() {
        assertAll(
                () -> assertThat(typed("PORT.ms")).isEqualTo("duration"),
                () -> assertThat(typed("PORT.hp")).isEqualTo("Health"),
                () -> assertThat(typed("(PORT).ms")).isEqualTo("duration"),
                () -> assertThat(typed("BIG.t")).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("post-symbol-range: a symbol that the base type cannot hold is XINI2303 naming the symbol")
    void symbolRange() {
        assertThat(described("BIG.hp")).containsExactly(
                "XINI2303 `BIG` does not fit `int` @ BIG");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("post-receiver-matrix: an integer receiver is widened to a base that contains it, else XINI2323")
    @CsvSource(delimiter = '~', textBlock = """
            v8.t   ~ Ticks
            v16.t  ~ Ticks
            vi.t   ~ Ticks
            vl.t   ~ Ticks
            w8.t   ~ Ticks
            w16.t  ~ Ticks
            w32.t  ~ Ticks
            w64.t  ~ XINI2323
            v8.hp  ~ Health
            v16.hp ~ Health
            vi.hp  ~ Health
            vl.hp  ~ XINI2323
            w8.hp  ~ Health
            w16.hp ~ Health
            w32.hp ~ XINI2323
            w64.hp ~ XINI2323
            v8.px  ~ XINI2323
            v16.px ~ XINI2323
            vi.px  ~ XINI2323
            vl.px  ~ XINI2323
            w8.px  ~ Px
            w16.px ~ XINI2323
            w32.px ~ XINI2323
            w64.px ~ XINI2323
            """)
    void receiverMatrix(@NotNull final String expression, @NotNull final String expected) {
        assertThat(typed(expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("post-receiver-matrix: the receiver is converted with to<B>() unless it has the base type already")
    @CsvSource(delimiter = '~', textBlock = """
            vi.t  ~ CallBuiltin ~ long
            w32.t ~ CallBuiltin ~ long
            vl.t  ~ Local       ~
            v8.hp ~ CallBuiltin ~ int
            vi.hp ~ Local       ~
            w8.px ~ Local       ~
            """)
    void widening(@NotNull final String expression, @NotNull final String expected,
                  @Nullable final String target) {
        final HirExpr right = ((HirExpr.Binary) node(expression)).right();

        assertThat(right.getClass().getSimpleName()).isEqualTo(expected);
        if (right instanceof final HirExpr.CallBuiltin call) {
            assertAll(
                    () -> assertThat(call.function().name()).isEqualTo("to"),
                    () -> assertThat(Objects.requireNonNull(call.typeArgument()).name()).isEqualTo(target),
                    () -> assertThat(call.type().name()).isEqualTo(target));
        }
    }

    @Test
    @DisplayName("post-receiver-matrix: a narrower base names the conversion in its help")
    void receiverHelp() {
        assertAll(
                () -> assertThat(described("vl.hp")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `int` contains, found `long` @ vl"
                                + " | write `vl.to<int>().hp`"),
                () -> assertThat(described("(vl + 1).hp")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `int` contains, found `long` @ (vl + 1)"
                                + " | write `e.to<int>().hp`"));
    }

    @Test
    @DisplayName("post-literal-adapts: an integer literal adapts to the base type instead of taking its default")
    void literalAdapts() {
        assertAll(
                () -> assertThat(typed("3_000_000_000.t")).isEqualTo("Ticks"),
                () -> assertThat(typed("(30).sec")).isEqualTo("Ticks"),
                () -> assertThat(typed("200.px")).isEqualTo("Px"),
                () -> assertThat(CheckSupport.show(((HirExpr.Binary) node("200.px")).right())).isEqualTo("u8:200"),
                () -> assertThat(typed("(1 + 2).sec")).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("post-literal-range: a literal that the base type cannot hold is XINI2303")
    void literalRange() {
        assertThat(described("300.px")).containsExactly("XINI2303 `300` does not fit `u8` @ 300");
    }

    @Test
    @DisplayName("post-suffixed-literal: a suffixed literal is fixed and is XINI2323 on a narrower base")
    void suffixedLiteral() {
        assertAll(
                () -> assertThat(typed("30L.hp")).isEqualTo("XINI2323"),
                () -> assertThat(typed("30L.t")).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("post-float: a float receiver is XINI2323 with the unit literal or the rounding as help")
    void floatReceiver() {
        assertAll(
                () -> assertThat(described("2.5.heart")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `int` contains, found `double` @ 2.5"
                                + " | write the unit literal `2.5heart`"),
                () -> assertThat(described("x.heart")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `int` contains, found `double` @ x"
                                + " | round it first: `.round().to<int>()`"),
                () -> assertThat(described("x.nope")).containsExactly(
                        "XINI2209 no field or method `nope` on type `double` @ nope"));
    }

    @Test
    @DisplayName("post-receiver-matrix: an open receiver that is no number is XINI2209 once, without XINI2304")
    void openReceiver() {
        assertAll(
                () -> assertThat(typed("None.t")).isEqualTo("XINI2209"),
                () -> assertThat(typed("[].t")).isEqualTo("XINI2209"),
                () -> assertThat(typed("(Some([])).hp")).isEqualTo("XINI2209"));
    }

    @Test
    @DisplayName("post-float: an exponent receiver is rounded, because a unit literal cannot spell an exponent")
    void exponentReceiver() {
        assertAll(
                () -> assertThat(described("1e3.t")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `double` @ 1e3"
                                + " | round it first: `.round().to<long>()`"),
                () -> assertThat(described("2.5e-3.heart")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `int` contains, found `double` @ 2.5e-3"
                                + " | round it first: `.round().to<int>()`"),
                () -> assertThat(described("1e3F.t")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `float` @ 1e3F"
                                + " | round it first: `.round().to<long>()`"),
                () -> assertThat(described("30.e3")).containsExactly(
                        "XINI2209 no field, method or unit `e3` on type `int` @ e3"));
    }

    @Test
    @DisplayName("post-quantity-receiver: a quantity, duration or size receiver is XINI2323 with a division as help")
    void quantityReceiver() {
        assertAll(
                () -> assertThat(described("30s.ms")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `duration` @ 30s"
                                + " | count it by a division, for example `(e / 1ms).ms`"),
                () -> assertThat(described("tk.t")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `Ticks` @ tk"
                                + " | count it by a division, for example `(tk / 1t).t`"),
                () -> assertThat(typed("5t.t")).isEqualTo("XINI2323"),
                () -> assertThat(typed("1KB.B")).isEqualTo("XINI2323"));
    }

    @Test
    @DisplayName("post-ambiguous: a unit name of two quantity types in scope is XINI2212 at the postfix form")
    void ambiguous() {
        assertThat(typed("unit Frames: long { fr = 1, sec = 24fr }\n", "4.sec")).isEqualTo("XINI2212");
    }

    @Test
    @DisplayName("post-ambiguous-expected: the expected type decides an ambiguous name, a built-in unit comes first")
    void ambiguousExpected() {
        final String frames = "unit Frames: long { fr = 1, sec = 24fr }\n";
        assertAll(
                () -> assertThat(run(frames, BINDINGS + "let a: Ticks = 4.sec;\n0").errors()).isEmpty(),
                () -> assertThat(run(frames, BINDINGS + "let a: Frames = 4.sec;\n0").errors()).isEmpty(),
                () -> assertThat(run("", BINDINGS + "let d: Health = 4.sec;\n0").errors())
                        .containsExactly("XINI2301"),
                () -> assertThat(run("", BINDINGS + "let d: Ticks = vi.ms;\n0").errors())
                        .containsExactly("XINI2301"));
    }

    @Test
    @DisplayName("post-unknown: a name that is no unit on an integer is XINI2209 naming units, with the nearest unit")
    void unknown() {
        assertAll(
                () -> assertThat(described("vi.parsec")).containsExactly(
                        "XINI2209 no field, method or unit `parsec` on type `int` @ parsec"
                                + " | `sec` is a unit of `Ticks`"),
                () -> assertThat(described("vi.hpp")).containsExactly(
                        "XINI2209 no field, method or unit `hpp` on type `int` @ hpp | `hp` is a unit of `Health`"),
                () -> assertThat(described("vi.Kb")).containsExactly(
                        "XINI2209 no field, method or unit `Kb` on type `int` @ Kb | `kB` is a unit of `size`"),
                () -> assertThat(described("vi.kb")).containsExactly(
                        "XINI2209 no field, method or unit `kb` on type `int` @ kb | `kB` is a unit of `size`"),
                () -> assertThat(described("vi.qqqqqq")).containsExactly(
                        "XINI2209 no field, method or unit `qqqqqq` on type `int` @ qqqqqq"),
                () -> assertThat(described("7.qqqqqq")).containsExactly(
                        "XINI2209 no field, method or unit `qqqqqq` on type `int` @ qqqqqq"));
    }

    @Test
    @DisplayName("post-not-imported: a unit of a visible public type that is not in scope names the use as help")
    void notImported() {
        assertThat(described("vi.klm")).containsExactly(
                "XINI2209 no field, method or unit `klm` on type `int` @ klm | write `use app.game::Lumens;`");
    }

    @Test
    @DisplayName("post-precedence: -5.sec is -(5.sec), a + b.sec applies to b, 1.t.t reports once")
    void precedence() {
        final HirExpr negated = node("-5.sec");
        assertAll(
                () -> assertThat(negated).isInstanceOf(HirExpr.Unary.class),
                () -> assertThat(((HirExpr.Unary) negated).operator()).isEqualTo(UnaryOperator.NEGATE),
                () -> assertThat(((HirExpr.Unary) negated).operand()).isInstanceOf(HirExpr.Binary.class),
                () -> assertThat(negated.type().name()).isEqualTo("Ticks"),
                () -> assertThat(typed("tk + vi.t")).isEqualTo("Ticks"),
                () -> assertThat(typed("1.t.t")).isEqualTo("XINI2323"));
    }

    @Test
    @DisplayName("post-precedence: 30.sec lowers to one multiplication of the factor of sec by the receiver")
    void lowering() {
        final HirExpr lowered = node("30.sec");
        final HirExpr.Binary binary = (HirExpr.Binary) lowered;
        final HirExpr.Literal factor = (HirExpr.Literal) binary.left();
        final String text = ROOT + script(BINDINGS + "let r = 30.sec;\n0");

        assertAll(
                () -> assertThat(binary.operator()).isEqualTo(BinaryOperator.MULTIPLY),
                () -> assertThat(binary.type().name()).isEqualTo("Ticks"),
                () -> assertThat(factor.type().name()).isEqualTo("Ticks"),
                () -> assertThat(((XiniValue.Quantity) factor.value()).value().count()).isEqualTo(20L),
                () -> assertThat(text.substring(factor.span().start(), factor.span().end())).isEqualTo("sec"),
                () -> assertThat(CheckSupport.show(binary.right())).isEqualTo("long:30"),
                () -> assertThat(CheckSupport.show(((HirExpr.Binary) node("7.ms")).left()))
                        .isEqualTo("duration:PT0.001S"));
    }

    @Test
    @DisplayName("a local defaults at its let, and a closure parameter at its use")
    void locals() {
        final CheckSupport.Outcome outcome = run("", BINDINGS + "let n = 5;\nlet a = n.sec;\nlet b = n;\n"
                + "let c = [1, 2].map(|k| k.sec);\n0");

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 1).type().name()).isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 2).type().name()).isEqualTo("int"),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 3).type().toString())
                        .isEqualTo("List<Ticks>"));
    }

    @Test
    @DisplayName("a postfix unit is no place and cannot be assigned to")
    void notAPlace() {
        assertThat(run("", BINDINGS + "vi.sec = 3;\n0").codes()).doesNotContain("BUG").isNotEmpty();
    }

    @Test
    @DisplayName("post-secret-masked: a secret script masks unit names and receiver text in every report")
    void secretMasked() {
        final String frames = "unit Frames: long { fr = 1, sec = 24fr }\n";
        final String body = BINDINGS + "let zqmarker: long = 1;\nlet a = vi.zqparsec;\nlet b = zqmarker.hp;\n"
                + "let c = 4.sec;\n0";

        final List<String> plain = described(frames, body, false);
        final List<String> secret = described(frames, body, true);

        assertAll(
                () -> assertThat(plain).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2209", "XINI2323", "XINI2212"),
                () -> assertThat(plain).anySatisfy(found -> assertThat(found).contains("zqmarker.to<int>().hp")),
                () -> assertThat(secret).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2209", "XINI2323", "XINI2212"),
                () -> assertThat(secret).allSatisfy(found -> assertThat(found.replaceFirst(" @ [^|]*", ""))
                        .doesNotContain("zqparsec", "zqmarker", "sec", "hp")));
    }

    @Test
    @DisplayName("a malformed access drops its receiver without a follow-up XINI2304")
    void malformed() {
        assertThat(run("", BINDINGS + "let r = [].;\n0").codes()).doesNotContain("XINI2304", "BUG");
    }

    @ParameterizedTest
    @DisplayName("every form recognised by its syntax class is tried in parentheses")
    @ValueSource(strings = {"(30).sec", "(PORT).ms", "((vi)).min", "((30)).t"})
    void parentheses(@NotNull final String expression) {
        assertThat(typed(expression)).isIn("Ticks", "duration");
    }

    @Test
    @DisplayName("10,000 chained postfix units end in XINI2118 without a stack overflow")
    void deepChain() {
        final String body = "let r = 1" + ".t".repeat(10_000) + ";\n0";
        final String source = ROOT + script(body);
        final Map<String, String> files = Map.of("root.xini", source, "game.xini", GAME);
        final CheckSupport.Outcome outcome = TypeCheckerDeepNestingTest.onSmallStack(
                CheckSupport.prepare(files, "root.xini", "f", Budget.builder().build()),
                CheckSupport.prepare(files, "root.xini", "f", Budget.builder().build()));

        assertThat(outcome.codes()).contains("XINI2118").doesNotContain("BUG");
    }

    @Test
    @DisplayName("post-float: the unit literal is offered only when it is a whole number of the base unit")
    void floatHelpOnlyForValidLiteral() {
        assertAll(
                () -> assertThat(described("2.5.t")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `double` @ 2.5"
                                + " | round it first: `.round().to<long>()`"),
                () -> assertThat(described("2.5.ns")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `double` @ 2.5"
                                + " | round it first: `.round().to<long>()`"),
                () -> assertThat(described("2.5.ms")).containsExactly(
                        "XINI2323 a postfix unit needs an integer that `long` contains, found `double` @ 2.5"
                                + " | write the unit literal `2.5ms`"));
    }

    @Test
    @DisplayName("post-float: a duration or size literal with a fraction of its base unit is XINI2324")
    void fractionalBaseUnitLiteral() {
        assertAll(
                () -> assertThat(described("2.5ns")).singleElement().asString().startsWith("XINI2324 "),
                () -> assertThat(described("2.5B")).singleElement().asString().startsWith("XINI2324 "));
    }

    @Test
    @DisplayName("post-unknown: the nearest unit in scope is offered before the use of an importable type")
    void nearestBeforeImport() {
        assertThat(described("unit Lamps: long { lmp = 1 }\n", BINDINGS + "let r = vi.lm;\n0", false))
                .containsExactly("XINI2209 no field, method or unit `lm` on type `int` @ lm"
                        + " | `lmp` is a unit of `Lamps`");
    }

    @Test
    @DisplayName("post-quantity-receiver: the division help uses the unit of the receiver, else the smallest unit")
    void divisionUsesReceiverUnit() {
        assertAll(
                () -> assertThat(described("30s.t")).singleElement().asString()
                        .endsWith(" | count it by a division, for example `(e / 1s).t`"),
                () -> assertThat(described("", BINDINGS + "let d: duration = 1s;\nlet r = d.t;\n0", false))
                        .singleElement().asString()
                        .endsWith(" | count it by a division, for example `(d / 1ns).t`"),
                () -> assertThat(described("", BINDINGS + "let z: size = 1KB;\nlet r = z.t;\n0", false))
                        .singleElement().asString()
                        .endsWith(" | count it by a division, for example `(z / 1B).t`"),
                () -> assertThat(described("", BINDINGS + "let h: Health = 1hp;\nlet r = h.t;\n0", false))
                        .singleElement().asString()
                        .endsWith(" | count it by a division, for example `(h / 1hp).t`"));
    }

    @Test
    @DisplayName("post-receiver-matrix: an open optional is shown as Option<_>, never as _?")
    void openOptionalDisplay() {
        assertAll(
                () -> assertThat(described("None.t")).singleElement().asString().contains("`Option<_>`")
                        .doesNotContain("_?"),
                () -> assertThat(described("[].t")).singleElement().asString().doesNotContain("_?"));
    }
}
