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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies arithmetic, comparison and the members of quantity types, and rule Q2 step 2 for unit literals that stand
 * beside another operand.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerQuantityTest {
    /**
     * A module with public quantity types: {@code Ticks} spells like the root's own type and is another type.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Ticks: long { t = 1 }\n"
            + "pub unit Beats: i16 { beat = 1 }\n";
    /**
     * Header and unit declarations of the root file: {@code Ticks} and {@code Frames} share the unit {@code sec}.
     */
    private static final String ROOT = """
            #xini 1
            #module app.main
            #scripts allow
            #include 'base.xini'
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Frames: long { fr = 1, sec = 24fr }
            unit Health: int { hp = 1, heart = 2hp }
            unit Px: u16 { px = 1 }
            """;
    /**
     * Bindings of every type the arithmetic table needs; the expression under test is the ninth statement.
     */
    private static final String BINDINGS = """
            let a: Ticks = 40t;
            let b: Ticks = 2sec;
            let n: long = 3;
            let p: Px = 5px;
            let q: Px = 2px;
            let k: u16 = 2;
            let h: Health = 1hp;
            let i: int = 3;
            """;
    /**
     * Index of the statement after {@link #BINDINGS}.
     */
    private static final int TESTED = 8;

    /**
     * Checks function {@code f} whose body is given, in a script block with the given imports and items.
     *
     * @param uses {@code use} lines and items of the script block
     * @param body statements and tail of {@code f}, which returns an {@code int}
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome body(@NotNull final String uses, @NotNull final String body) {
        return CheckSupport.run(Map.of("root.xini", ROOT + script(uses, body), "base.xini", BASE), "root.xini",
                "f");
    }

    /**
     * Writes the script block of a case.
     *
     * @param uses {@code use} lines and items of the script block
     * @param body statements and tail of {@code f}
     * @return the script block
     */
    @NotNull
    private static String script(@NotNull final String uses, @NotNull final String body) {
        return "script {\n" + uses + "\nfn f() -> int {\n" + body + "\n}\n}\n";
    }

    /**
     * Types an expression after {@link #BINDINGS}.
     *
     * @param expression the expression
     * @return the name of its type, or the error codes when there are errors
     */
    @NotNull
    private static String typed(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = body("", BINDINGS + "let r = " + expression + ";\n0");
        return outcome.errors().isEmpty() ? CheckSupport.letValue(outcome, TESTED).type().name()
                : String.join(",", outcome.errors());
    }

    /**
     * Checks function {@code f} and describes every error in one line, in a plain or in a secret script.
     *
     * @param uses {@code use} lines and items of the script block
     * @param body statements and tail of {@code f}
     * @param masked whether the environment is the one of a secret script
     * @return code, message, labelled text and help notes of every error
     */
    @NotNull
    private static List<String> described(@NotNull final String uses, @NotNull final String body,
                                          final boolean masked) {
        final String script = script(uses, body);
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", ROOT + script,
                "base.xini", BASE), "root.xini", "f", Budget.builder().build());
        final CheckEnvironment environment = masked ? prepared.environment().masked() : prepared.environment();
        TypeChecker.create(environment).checkFunction(prepared.item(), prepared.declaration());
        return prepared.diagnostics().snapshot().all().stream().filter(found -> found.severity() != Severity.WARNING)
                .map(found -> line(found, ROOT + script)).toList();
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

    /**
     * Returns the base-unit count of a quantity literal.
     *
     * @param expression the node, which must be a literal of a quantity
     * @return its count
     */
    private static long count(@NotNull final HirExpr expression) {
        assertThat(expression).isInstanceOf(HirExpr.Literal.class);
        final XiniValue value = ((HirExpr.Literal) expression).value();
        assertThat(value).isInstanceOf(XiniValue.Quantity.class);
        return ((XiniValue.Quantity) value).value().count();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("arith-table: every row of the arithmetic of a quantity type over a signed and an unsigned base")
    @CsvSource(delimiter = '~', textBlock = """
            a + b       ~ Ticks
            a - b       ~ Ticks
            p + q       ~ Px
            p - q       ~ Px
            -a          ~ Ticks
            -(40t)      ~ Ticks
            -p          ~ XINI2314
            -(5px)      ~ XINI2314
            a * n       ~ Ticks
            n * a       ~ Ticks
            a * 3       ~ Ticks
            3 * a       ~ Ticks
            p * k       ~ Px
            k * p       ~ Px
            p * 3       ~ Px
            a / n       ~ Ticks
            a / 3       ~ Ticks
            p / k       ~ Px
            a / b       ~ long
            p / q       ~ u16
            a % b       ~ Ticks
            p % q       ~ Px
            a +% b      ~ Ticks
            a -% b      ~ Ticks
            a *% n      ~ Ticks
            p +% q      ~ Px
            p -% q      ~ Px
            p *% k      ~ Px
            a +| b      ~ Ticks
            a -| b      ~ Ticks
            a *| n      ~ Ticks
            n *| a      ~ Ticks
            p +| q      ~ Px
            p -| q      ~ Px
            k *| p      ~ Px
            a == b      ~ boolean
            a != b      ~ boolean
            a < b       ~ boolean
            a <= b      ~ boolean
            a > b       ~ boolean
            p >= q      ~ boolean
            a + 5       ~ XINI2302
            a + h       ~ XINI2302
            a + p       ~ XINI2302
            a + 2s      ~ XINI2302
            p + 2KB     ~ XINI2302
            a < h       ~ XINI2302
            a % n       ~ XINI2302
            a * i       ~ XINI2302
            a * 1.5     ~ XINI2302
            p * n       ~ XINI2302
            a * b       ~ XINI2307
            n / a       ~ XINI2307
            a & b       ~ XINI2307
            40t * 2t    ~ XINI2307
            """)
    void arithmeticTable(@NotNull final String expression, @NotNull final String expected) {
        assertThat(typed(expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("arith-table: compound assignments on a `mut` binding where the operator yields the type")
    void compoundAssignments() {
        final CheckSupport.Outcome outcome = body("", BINDINGS + """
                let mut m: Ticks = 40t;
                m += b;
                m -= 3sec;
                m *= n;
                m /= 2;
                m %= b;
                let mut w: Px = 1px;
                w += 2px;
                0
                """);

        assertThat(outcome.errors()).isEmpty();
    }

    @Test
    @DisplayName("arith-table: a bare number beside a quantity names the unit literal and the postfix unit")
    void bareNumberHelp() {
        assertAll(
                () -> assertThat(body("", BINDINGS + "let r = a + 5;\n0").first("XINI2302").helps())
                        .containsExactly("write `5t` or `5.t`"),
                () -> assertThat(body("", BINDINGS + "let r = p - 5;\n0").first("XINI2302").helps())
                        .containsExactly("write `5px` or `5.px`"),
                () -> assertThat(body("", BINDINGS + "let r = a * i;\n0").first("XINI2302").helps())
                        .containsExactly("the factor of a `Ticks` is a `long`; convert it with `.to<long>()`"));
    }

    @Test
    @DisplayName("literal-other-operand: the other operand decides the type of a unit literal")
    void literalOtherOperand() {
        final CheckSupport.Outcome outcome = body("", """
                let a = 5t;
                let s = a + 3sec;
                let l = 3sec - a;
                let g = a - (3sec);
                let m = a + -1sec;
                let c = a == 3sec;
                let f: Frames = 2fr;
                let e = f + 1sec;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 1).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, 1)).right()))
                        .isEqualTo(60L),
                () -> assertThat(CheckSupport.letValue(outcome, 2).type().name()).isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, 3).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, 4)).right()))
                        .isEqualTo(-20L),
                () -> assertThat(CheckSupport.letValue(outcome, 5).type().name()).isEqualTo("boolean"),
                () -> assertThat(CheckSupport.letValue(outcome, 7).type().name()).isEqualTo("Frames"),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, 7)).right()))
                        .isEqualTo(24L));
    }

    @Test
    @DisplayName("literal-other-operand: a uniquely typed literal decides the other, an ambiguous pair is reported "
            + "once on the left")
    void literalPair() {
        final CheckSupport.Outcome outcome = body("", """
                let x = 3sec + 1minute;
                let y = 1minute - 3sec;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, 1).type().name()).isEqualTo("Ticks"),
                () -> assertThat(described("", "let z = 3sec < 4sec;\n0", false)).containsExactly(
                        "XINI2212 unit `sec` is declared by `Ticks` and `Frames` @ 3sec"
                                + " | write `Ticks::sec(...)`, `Frames::sec(...)` or annotate the type"));
    }

    @Test
    @DisplayName("literal-other-operand: an operand of another quantity type does not lend its type")
    void literalOtherOperandOtherType() {
        assertThat(typed("h + 1minute")).isEqualTo("XINI2302");
    }

    @Test
    @DisplayName("binary-expected: the outer expectation reaches the unit literals of an arithmetic operation")
    void binaryExpected() {
        final CheckSupport.Outcome outcome = body("", """
                let x: Ticks = 3sec + 3sec;
                let y: Ticks = 3sec * 2;
                let z: Frames = 2 * 3sec;
                let w: Ticks = (3sec) -| -1sec;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, 0)).left()))
                        .isEqualTo(60L),
                () -> assertThat(CheckSupport.letValue(outcome, 1).type().name()).isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, 2).type().name()).isEqualTo("Frames"),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, 2)).right()))
                        .isEqualTo(72L),
                () -> assertThat(CheckSupport.letValue(outcome, 3).type().name()).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("binary-expected: a comparison passes no expectation to its operands")
    void comparisonNoExpectation() {
        assertThat(body("", "let c: bool = 3sec == 3sec;\n0").errors()).containsExactly("XINI2212");
    }

    @Test
    @DisplayName("constants: ZERO, MIN and MAX of a quantity type, also through an alias")
    void constants() {
        final CheckSupport.Outcome outcome = body("type T = Ticks;", """
                let z = Ticks::ZERO;
                let lo = Ticks::MIN;
                let hi = Px::MAX;
                let pl = Px::MIN;
                let al = T::MAX;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(CheckSupport.letValue(outcome, 0))).isEqualTo(0L),
                () -> assertThat(count(CheckSupport.letValue(outcome, 1)))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(CheckSupport.letValue(outcome, 2).type().name()).isEqualTo("Px"),
                () -> assertThat(count(CheckSupport.letValue(outcome, 2))).isEqualTo(65535L),
                () -> assertThat(count(CheckSupport.letValue(outcome, 3))).isEqualTo(0L),
                () -> assertThat(CheckSupport.letValue(outcome, 4).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(CheckSupport.letValue(outcome, 4)))
                        .isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("constants-qualified: a constant of another module's type, qualified and through a renamed import")
    void constantsQualified() {
        final CheckSupport.Outcome outcome = body("use app.base::Beats as B;", """
                let hi = app.base::Beats::MAX;
                let lo = B::MIN;
                let t = app.base::Ticks::ZERO;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo("Beats"),
                () -> assertThat(count(CheckSupport.letValue(outcome, 0))).isEqualTo(32767L),
                () -> assertThat(count(CheckSupport.letValue(outcome, 1))).isEqualTo(-32768L),
                () -> assertThat(count(CheckSupport.letValue(outcome, 2))).isEqualTo(0L));
    }

    @Test
    @DisplayName("constants: another name is no member, and a unit with parentheses is constructed")
    void constantsOtherNames() {
        assertThat(described("", "let x = Ticks::FOO;\nlet y = Ticks::sec(3);\nlet w = app.base::Ticks::t(1);\n0",
                false)).containsExactly(
                "XINI2209 no field or method `FOO` on type `Ticks` @ FOO");
    }

    @Test
    @DisplayName("count: the amount in base units, as the quotient by one base unit")
    void count() {
        final CheckSupport.Outcome outcome = body("", BINDINGS + "let c = b.count();\nlet d = p.count();\n0");

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED)).isInstanceOf(HirExpr.Binary.class),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED).type().name()).isEqualTo("long"),
                () -> assertThat(((HirExpr.Binary) CheckSupport.letValue(outcome, TESTED)).operator())
                        .isEqualTo(BinaryOperator.DIVIDE),
                () -> assertThat(((HirExpr.Binary) CheckSupport.letValue(outcome, TESTED)).left())
                        .isInstanceOf(HirExpr.Local.class),
                () -> assertThat(count(((HirExpr.Binary) CheckSupport.letValue(outcome, TESTED)).right()))
                        .isEqualTo(1L),
                () -> assertThat(((HirExpr.Binary) CheckSupport.letValue(outcome, TESTED)).right().type().name())
                        .isEqualTo("Ticks"),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED + 1).type().name()).isEqualTo("u16"));
    }

    @Test
    @DisplayName("count: arguments and type arguments are reported")
    void countArguments() {
        assertAll(
                () -> assertThat(typed("a.count(1)")).isEqualTo("XINI2305"),
                () -> assertThat(typed("a.count<long>()")).isEqualTo("XINI2208"));
    }

    @Test
    @DisplayName("to-conversion: the conversions are not defined on a quantity type and point to `.count()`")
    void toConversion() {
        assertAll(
                () -> assertThat(described("", "let x = (40t).to<long>();\n0", false)).containsExactly(
                        "XINI2321 no conversion from `Ticks` to `long` @ to | read the count with `.count()`"),
                () -> assertThat(typed("p.try_to<int>()")).isEqualTo("XINI2321"),
                () -> assertThat(typed("a.saturating_to<int>()")).isEqualTo("XINI2321"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("ordering-builtins: equality, ordering, the ordered built-ins, display and interpolation")
    @CsvSource(delimiter = '~', textBlock = """
            min(a, b)            ~ Ticks
            max(p, q)            ~ Px
            clamp(a, b, 3minute) ~ Ticks
            [a, b].sorted()      ~ List<Ticks>
            a.to_string()        ~ string
            "\\{a} and \\{p}"    ~ string
            min(a, h)            ~ XINI2301
            a == h               ~ XINI2302
            """)
    void orderingBuiltins(@NotNull final String expression, @NotNull final String expected) {
        assertThat(typed(expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("ordering-builtins: two types of one name from two files do not mix")
    void equalNamesDoNotMix() {
        final CheckSupport.Outcome outcome = body("use app.base::Ticks as BT;", """
                let a: Ticks = 40t;
                let bt: BT = 5t;
                let c = a == bt;
                let d = a + bt;
                let e = min(a, bt);
                0
                """);

        assertThat(outcome.errors()).containsExactly("XINI2302", "XINI2302", "XINI2301");
    }

    @Test
    @DisplayName("map-key: a map with quantity keys is a data type of a script")
    void mapKey() {
        final CheckSupport.Outcome outcome = body("", BINDINGS
                + "let r: Map<Ticks, string> = [a: \"x\", 3minute: \"y\"];\nlet s = r.get(b);\n0");

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(CheckSupport.letValue(outcome, TESTED).type().name())
                        .isEqualTo("Map<Ticks, string>"));
    }

    @Test
    @DisplayName("match-catch-all: unit-literal arms need a catch-all arm")
    void matchCatchAll() {
        assertAll(
                () -> assertThat(typed("match a { 0t => 1, 1sec => 2 }")).isEqualTo("XINI2401"),
                () -> assertThat(typed("match a { 0t => 1, 1sec => 2, _ => 3 }")).isEqualTo("int"));
    }

    @Test
    @DisplayName("match-other-type: a unit-literal arm of another quantity type")
    void matchOtherType() {
        assertThat(typed("match a { 5hp => 1, _ => 0 }")).isEqualTo("XINI2405");
    }

    @Test
    @DisplayName("match-range: a range pattern of unit literals is not defined")
    void matchRange() {
        assertThat(typed("match a { 0t ..= 20t => 1, _ => 0 }")).isEqualTo("XINI2405");
    }

    @Test
    @DisplayName("literal-other-operand: a secret script masks a literal typed by the other operand, plain shows it")
    void otherOperandMasked() {
        final String body = BINDINGS + "let f: Frames = 1fr;\nlet r = f + 0.05sec;\nlet s = h + 7zqmarker;\n0";

        final List<String> plain = described("", body, false);
        final List<String> secret = described("", body, true);

        assertAll(
                () -> assertThat(plain).hasSize(2),
                () -> assertThat(plain).allSatisfy(line -> assertThat(line.replaceFirst(" @ [^|]*", ""))
                        .containsAnyOf("0.05sec", "zqmarker")),
                () -> assertThat(secret).extracting(line -> line.substring(0, 8))
                        .containsExactly("XINI2324", "XINI2211"),
                () -> assertThat(secret).allSatisfy(line -> assertThat(line.replaceFirst(" @ [^|]*", ""))
                        .doesNotContain("0.05", "sec", "zqmarker").contains(XiniValue.MASK)));
    }
}
