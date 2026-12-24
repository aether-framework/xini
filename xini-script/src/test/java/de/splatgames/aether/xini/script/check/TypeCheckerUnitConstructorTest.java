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

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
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
 * Verifies the constructor form of a unit, {@code M::u(e)}, and the operand rule that lends a postfix unit the type of
 * the operand beside it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerUnitConstructorTest {
    /**
     * A public quantity type of another module, which the root file does not import.
     */
    private static final String GAME = "#xini 1\n#module app.game\npub unit Ticks: long { t = 1, sec = 20t }\n";
    /**
     * Header and unit declarations of the root file.
     */
    private static final String ROOT = """
            #xini 1
            #module app.main
            #scripts allow
            #include 'game.xini'
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            unit U: long { u = 1, MAX = 2u }
            """;
    /**
     * A second quantity type that declares {@code sec}.
     */
    private static final String FRAMES = "unit Frames: long { fr = 1, sec = 24fr }\n";
    /**
     * Bindings that the expression under test may use.
     */
    private static final String BINDINGS = """
            let big: long = 1;
            let x: double = 1.5;
            let tk: Ticks = 5t;
            let p = Point { x: 1 };
            let xs = [1, 2];
            let g: app.game::Ticks = 2t;
            """;
    /**
     * Index of the statement after {@link #BINDINGS}.
     */
    private static final int TESTED = 6;

    /**
     * Writes the script block of a case.
     *
     * @param uses the {@code use} and {@code type} items of the block
     * @param body statements and tail of {@code f}
     * @return the script block
     */
    @NotNull
    private static String script(@NotNull final String uses, @NotNull final String body) {
        return "script {\n" + uses + "\nstruct Point { x: int }\nfn f() -> int {\n" + body + "\n}\n}\n";
    }

    /**
     * Checks function {@code f}.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param uses the {@code use} and {@code type} items of the block
     * @param body statements and tail of {@code f}
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome run(@NotNull final String extra, @NotNull final String uses,
                                            @NotNull final String body) {
        return CheckSupport.run(Map.of("root.xini", ROOT + extra + script(uses, body), "game.xini", GAME),
                "root.xini", "f");
    }

    /**
     * Types an expression after {@link #BINDINGS}.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param uses the {@code use} and {@code type} items of the block
     * @param expression the expression
     * @return the name of its type, or the error codes when there are errors
     */
    @NotNull
    private static String typed(@NotNull final String extra, @NotNull final String uses,
                                @NotNull final String expression) {
        final CheckSupport.Outcome outcome = run(extra, uses, BINDINGS + "let r = " + expression + ";\n0");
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
        return typed("", "", expression);
    }

    /**
     * Returns the typed node of an expression after {@link #BINDINGS}, which must have no error.
     *
     * @param expression the expression
     * @return the node
     */
    @NotNull
    private static HirExpr node(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = run("", "", BINDINGS + "let r = " + expression + ";\n0");
        assertThat(outcome.errors()).as(expression).isEmpty();
        return CheckSupport.letValue(outcome, TESTED);
    }

    /**
     * Describes the errors of a body in one line each.
     *
     * @param extra lines after the unit declarations of {@link #ROOT}
     * @param body statements and tail of {@code f}
     * @param masked whether the environment is the one of a secret script
     * @return code, message, anchored text and help notes of every error
     */
    @NotNull
    private static List<String> described(@NotNull final String extra, @NotNull final String body,
                                          final boolean masked) {
        final String text = ROOT + extra + script("", body);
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
     * @return code, message, anchored text and help notes of every error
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

    /**
     * Describes a typed tree without its spans.
     *
     * @param expression the node
     * @return the operators, conversions and literals with their types
     */
    @NotNull
    private static String tree(@NotNull final HirExpr expression) {
        if (expression instanceof final HirExpr.Binary binary) {
            return "(" + binary.operator() + " " + tree(binary.left()) + " " + tree(binary.right()) + "): "
                    + binary.type().name();
        }
        return CheckSupport.data(expression);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("ctor-equal: the constructor form gives the tree of the postfix form")
    @CsvSource(delimiter = '~', textBlock = """
            Ticks::sec(3)     ~ 3.sec
            Ticks::t(big)     ~ big.t
            Health::heart(-2) ~ (-2).heart
            U::u(7)           ~ 7.u
            """)
    void equal(@NotNull final String constructor, @NotNull final String postfix) {
        assertThat(tree(node(constructor))).isEqualTo(tree(node(postfix)));
    }

    @Test
    @DisplayName("ctor-equal: the constructor lowers to one multiplication, never to a call")
    void lowering() {
        final HirExpr lowered = node("Ticks::sec(3)");

        assertAll(
                () -> assertThat(tree(lowered)).isEqualTo("(MULTIPLY Ticks:1sec long:3): Ticks"),
                () -> assertThat(CheckSupport.nodes(lowered)).noneMatch(found -> found instanceof HirExpr.Call));
    }

    @Test
    @DisplayName("ctor-qualified: a unit of a type of a visible module is constructed without use")
    void qualified() {
        assertAll(
                () -> assertThat(typed("app.game::Ticks::sec(3)")).isEqualTo("Ticks"),
                () -> assertThat(tree(node("app.game::Ticks::sec(3)")))
                        .isEqualTo("(MULTIPLY Ticks:1sec long:3): Ticks"));
    }

    @Test
    @DisplayName("ctor-alias: a use alias and a type alias construct like the type")
    void alias() {
        assertAll(
                () -> assertThat(typed("", "use app.game::Ticks as GT;", "GT::sec(3)")).isEqualTo("Ticks"),
                () -> assertThat(typed("", "type T = Ticks;", "T::minute(1)")).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("ctor-equal: the argument follows the receiver rule of the postfix form")
    void receiverRule() {
        assertAll(
                () -> assertThat(described("Health::hp(big)")).containsExactly("XINI2323 a postfix unit needs an"
                        + " integer that `int` contains, found `long` @ big | write `big.to<int>().hp`"),
                () -> assertThat(described("Ticks::sec(2.5)")).containsExactly("XINI2323 a postfix unit needs an"
                        + " integer that `long` contains, found `double` @ 2.5 | write the unit literal `2.5sec`"),
                () -> assertThat(described("Health::hp(3000000000)")).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2303"),
                () -> assertThat(described("Ticks::sec(None)")).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2323"),
                () -> assertThat(described("Ticks::sec([])")).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2323"));
    }

    @Test
    @DisplayName("ctor-arity: a constructor takes exactly one argument")
    void arity() {
        assertAll(
                () -> assertThat(described("Ticks::sec()")).containsExactly(
                        "XINI2305 `Ticks::sec` takes 1 argument, but gets 0 @ Ticks::sec()"),
                () -> assertThat(described("Ticks::sec(1, [])")).containsExactly(
                        "XINI2305 `Ticks::sec` takes 1 argument, but gets 2 @ Ticks::sec(1, [])"));
    }

    @Test
    @DisplayName("ctor-unknown: a name that is no unit and no constant of the type is XINI2211")
    void unknown() {
        assertAll(
                () -> assertThat(described("Ticks::nope([])")).containsExactly(
                        "XINI2211 no unit `nope` in `Ticks` @ nope"),
                () -> assertThat(described("", BINDINGS + "let r = Ticks::zqnope(1);\n0", true))
                        .allSatisfy(found -> assertThat(found.replaceFirst(" @ .*", "")).doesNotContain("zqnope")));
    }

    @Test
    @DisplayName("ctor-unit-named-max: a unit named MAX constructs with parentheses and is the constant without")
    void unitNamedMax() {
        assertAll(
                () -> assertThat(tree(node("U::MAX(1)"))).isEqualTo("(MULTIPLY U:1MAX long:1): U"),
                () -> assertThat(node("U::MAX")).isInstanceOf(HirExpr.Literal.class),
                () -> assertThat(typed("U::MAX")).isEqualTo("U"),
                () -> assertThat(typed("Ticks::MAX(1)")).isEqualTo("XINI2306"));
    }

    @Test
    @DisplayName("ctor-not-a-value: a constructor without parentheses is XINI2208 with a closure as help")
    void notAValue() {
        assertAll(
                () -> assertThat(described("xs.map(Ticks::sec)")).containsExactly(
                        "XINI2208 expected a value, found unit constructor `Ticks::sec` @ Ticks::sec"
                                + " | write `|n| n.sec`"),
                () -> assertThat(described("Ticks::FOO")).containsExactly(
                        "XINI2209 no field or method `FOO` on type `Ticks` @ FOO"));
    }

    @Test
    @DisplayName("ctor-duration: a built-in type has no constructor form and reports no BUG")
    void duration() {
        final CheckSupport.Outcome outcome = run("", "", BINDINGS + "let r = duration::ms(5);\n0");

        assertThat(outcome.errors()).isNotEmpty().doesNotContain("BUG");
    }

    @Test
    @DisplayName("post-constant: a constructor and a postfix unit are values of a constant")
    void constant() {
        final String text = ROOT + script("", "let a = Ticks::sec(3);\nlet b = 3.sec;\nlet c = Health::hp(1);\n0");
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", text, "game.xini", GAME),
                "root.xini", "f", Budget.builder().build());
        final BlockExprView block = Objects.requireNonNull(prepared.declaration().block(), "block");
        TypeChecker.create(prepared.environment()).checkBody(BodyKind.CONSTANT, block.statements(), block.tail(),
                block.syntax().span(), Expectation.infer());

        assertThat(prepared.diagnostics().snapshot().all()).filteredOn(found -> found.severity() != Severity.WARNING)
                .extracting(found -> found.message().toPlainString()).isEmpty();
    }

    @Test
    @DisplayName("post-other-operand: the operand beside a postfix unit decides its type, also when not imported")
    void otherOperand() {
        assertAll(
                () -> assertThat(typed(FRAMES, "", "g + 5.sec")).isEqualTo("Ticks"),
                () -> assertThat(typed(FRAMES, "", "5.sec + g")).isEqualTo("Ticks"),
                () -> assertThat(typed(FRAMES, "", "tk - 5.sec")).isEqualTo("Ticks"),
                () -> assertThat(typed(FRAMES, "", "(5.sec) + tk")).isEqualTo("Ticks"),
                () -> assertThat(typed(FRAMES, "", "5.sec")).isEqualTo("XINI2212"));
    }

    @Test
    @DisplayName("post-other-operand: the expected type reaches both postfix operands")
    void expectedReachesBoth() {
        final CheckSupport.Outcome outcome = run(FRAMES, "", BINDINGS + "let r: Ticks = 3.sec + 3.sec;\n"
                + "let s: Ticks = 3.sec * 2 + 1.sec;\n0");

        assertThat(outcome.errors()).isEmpty();
    }

    @Test
    @DisplayName("post-other-operand: two postfix operands without context report one XINI2212")
    void twoAmbiguous() {
        assertThat(described(FRAMES, BINDINGS + "let r = 5.sec + 5.sec;\n0", false))
                .extracting(found -> found.substring(0, 8)).containsExactly("XINI2212");
    }

    @Test
    @DisplayName("post-other-operand: a unit literal beside a postfix unit lends it its type")
    void unitLiteralPartner() {
        assertAll(
                () -> assertThat(typed(FRAMES, "", "5.sec + 3t")).isEqualTo("Ticks"),
                () -> assertThat(typed(FRAMES, "", "3fr + 5.sec")).isEqualTo("Frames"));
    }

    @Test
    @DisplayName("post-struct-field: a struct field operand is typed alike in both operand orders")
    void structFieldOperand() {
        assertAll(
                () -> assertThat(typed("p.x + 1")).isEqualTo("int"),
                () -> assertThat(typed("1 + p.x")).isEqualTo("int"),
                () -> assertThat(typed("p.x + true")).isEqualTo(typed("true + p.x")),
                () -> assertThat(described("p.nope + 1")).containsExactly(
                        "XINI2209 no field or method `nope` on type `Point` @ nope"),
                () -> assertThat(described("1 + p.nope")).containsExactly(
                        "XINI2209 no field or method `nope` on type `Point` @ nope"));
    }

    @Test
    @DisplayName("post-secret-masked: the constructor masks the unit and the argument in a secret script")
    void secretMasked() {
        final List<String> secret = described(FRAMES, BINDINGS + "let zqmarker: long = 1;\n"
                + "let a = Health::hp(zqmarker);\nlet b = xs.map(Ticks::sec);\n0", true);

        assertAll(
                () -> assertThat(secret).extracting(found -> found.substring(0, 8))
                        .containsExactly("XINI2323", "XINI2208"),
                () -> assertThat(secret).allSatisfy(found -> assertThat(found.replaceFirst(" @ [^|]*", ""))
                        .doesNotContain("zqmarker", "sec", "hp")));
    }

    @Test
    @DisplayName("XINI2302: a bare decimal literal beside a quantity is shown as unit literal and as postfix unit")
    void bareLiteralHelp() {
        final String len = "unit Len: long { in = 1, ft = 12in }\n";
        assertAll(
                () -> assertThat(described("tk + 30")).singleElement().asString()
                        .endsWith(" | write `30t` or `30.t`"),
                () -> assertThat(described("tk - 1_000")).singleElement().asString()
                        .endsWith(" | write `1_000t` or `1_000.t`"),
                () -> assertThat(described("tk + 0x1E")).singleElement().asString().doesNotContain(" | "),
                () -> assertThat(described(len, BINDINGS + "let l: Len = 2in;\nlet r = l + 3;\n0", false))
                        .singleElement().asString().endsWith(" | write `3in`"),
                () -> assertThat(described("", BINDINGS + "let r = tk + 30;\n0", true)).singleElement()
                        .asString().endsWith(" | give the number a unit, as in `5t`"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("XINI2302: a base unit that is a reserved word of any kind has no postfix form in the help")
    @CsvSource({"on", "null", "in"})
    void reservedBaseUnitHelp(@NotNull final String base) {
        final String extra = "unit Len: long { " + base + " = 1, ft = 12" + base + " }\n";
        assertThat(described(extra, BINDINGS + "let l: Len = 2ft;\nlet r = l + 3;\n0", false)).singleElement()
                .asString().endsWith(" | write `3" + base + "`");
    }

    @Test
    @DisplayName("ctor-duration: a built-in type names itself in the message, a constant is named as not callable")
    void wording() {
        assertAll(
                () -> assertThat(described("duration::ms(5)")).containsExactly(
                        "XINI2211 no unit `ms` in `duration` @ ms"),
                () -> assertThat(described("size::KB(5)")).containsExactly(
                        "XINI2211 no unit `KB` in `size` @ KB"),
                () -> assertThat(described("Ticks::MIN(1)")).containsExactly(
                        "XINI2306 `Ticks::MIN` is not a function @ Ticks::MIN"));
    }

    @Test
    @DisplayName("post-struct-field: a field operand under an outer expectation is typed as a local of its type is")
    void structFieldUnderExpectation() {
        final List<String> viaField = described("", BINDINGS + "let r: long = p.x + 1;\n0", false);
        final List<String> viaField2 = described("", BINDINGS + "let r: long = 1 + p.x;\n0", false);
        final List<String> viaLocal = described("", BINDINGS + "let q: int = 1;\nlet r: long = q + 1;\n0", false);

        assertAll(
                () -> assertThat(viaField).extracting(found -> found.substring(0, 8))
                        .isEqualTo(viaLocal.stream().map(found -> found.substring(0, 8)).toList()),
                () -> assertThat(viaField2).extracting(found -> found.substring(0, 8))
                        .isEqualTo(viaLocal.stream().map(found -> found.substring(0, 8)).toList()),
                () -> assertThat(viaField).isNotEmpty());
    }
}
