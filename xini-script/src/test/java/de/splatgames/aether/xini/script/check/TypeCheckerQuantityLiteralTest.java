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
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies how a unit literal gets its quantity type and its value: rule Q2 steps 1 and 3 and rule Q3.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerQuantityLiteralTest {
    /**
     * A public quantity type of another module, which the root file names but does not import unless a case says so.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Beats: long { beat = 1 }\n"
            + "pub unit Frames2: long { frb = 1, sec = 24frb }\n";
    /**
     * Header and unit declarations of the root file: {@code Ticks} and {@code Frames} share the unit {@code sec}, and
     * {@code Bad} is poisoned by the unit name {@code l}.
     */
    private static final String ROOT = """
            #xini 1
            #module app.main
            #scripts allow
            #include 'base.xini'
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Frames: long { fr = 1, sec = 24fr }
            unit Health: int { hp = 1, heart = 2hp }
            unit Bad: long { badunit = 1, l = 1 }
            unit Px: u16 { px = 1 }
            """;

    /**
     * Returns the files of a load.
     *
     * @param script text of the root file after its unit declarations
     * @return file names and texts
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String script) {
        return Map.of("root.xini", ROOT + script, "base.xini", BASE);
    }

    /**
     * Checks function {@code f} of the root file.
     *
     * @param script text of the root file after its unit declarations
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String script) {
        return CheckSupport.run(files(script), "root.xini", "f");
    }

    /**
     * Checks function {@code f} whose body is given, in a script block with the given imports.
     *
     * @param uses {@code use} lines of the script block
     * @param body statements and tail of {@code f}, which returns an {@code int}
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome body(@NotNull final String uses, @NotNull final String body) {
        return check("script {\n" + uses + "\nfn f() -> int {\n" + body + "\n}\n}\n");
    }

    /**
     * Checks function {@code f} and describes every error in one line, in a plain or in a secret script.
     *
     * @param body statements and tail of {@code f}
     * @param masked whether the environment is the one of a secret script
     * @return code, message, labelled text and help notes of every error
     */
    @NotNull
    private static List<String> described(@NotNull final String body, final boolean masked) {
        final String script = "script {\nfn f() -> int {\n" + body + "\n}\n}\n";
        final CheckSupport.Prepared prepared = CheckSupport.prepare(files(script), "root.xini", "f",
                Budget.builder().build());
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
     * Returns the literal a {@code let} binds.
     *
     * @param outcome the outcome
     * @param index the index of the statement
     * @return the literal node
     */
    @NotNull
    private static HirExpr.Literal literal(@NotNull final CheckSupport.Outcome outcome, final int index) {
        assertThat(CheckSupport.letValue(outcome, index)).isInstanceOf(HirExpr.Literal.class);
        return (HirExpr.Literal) CheckSupport.letValue(outcome, index);
    }

    /**
     * Returns the base-unit count of a quantity literal.
     *
     * @param literal the literal node
     * @return its count
     */
    private static long count(@NotNull final HirExpr.Literal literal) {
        assertThat(literal.value()).isInstanceOf(XiniValue.Quantity.class);
        return ((XiniValue.Quantity) literal.value()).value().count();
    }

    @Test
    @DisplayName("quantitiesInScope: own non-poisoned types in file order, then imported ones in import order")
    void quantitiesInScope() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(files("""
                script {
                  use app.base::Frames2 as F2;
                  use app.base::Beats;
                  fn f() -> int = 0;
                }
                """), "root.xini", "f", Budget.builder().build());

        assertThat(prepared.environment().quantitiesInScope()).extracting(CheckType::name)
                .containsExactly("Ticks", "Frames", "Health", "Px", "Frames2", "Beats");
    }

    @Test
    @DisplayName("literal-expected: the expected type decides, in scope or not, before an ambiguity")
    void literalExpected() {
        final CheckSupport.Outcome outcome = body("", """
                let a: Ticks = 3sec;
                let b: Frames = 3sec;
                let c: app.base::Beats = 80beat;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(literal(outcome, 0).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(literal(outcome, 0))).isEqualTo(60L),
                () -> assertThat(literal(outcome, 1).type().name()).isEqualTo("Frames"),
                () -> assertThat(count(literal(outcome, 1))).isEqualTo(72L),
                () -> assertThat(literal(outcome, 2).type().name()).isEqualTo("Beats"),
                () -> assertThat(count(literal(outcome, 2))).isEqualTo(80L));
    }

    @Test
    @DisplayName("literal-ambiguous: two types in scope declare the unit, the first two are named")
    void literalAmbiguous() {
        assertThat(described("let a = 3sec;\n0", false)).containsExactly(
                "XINI2212 unit `sec` is declared by `Ticks` and `Frames` @ 3sec"
                        + " | write `Ticks::sec(...)`, `Frames::sec(...)` or annotate the type");
    }

    @Test
    @DisplayName("literal-unique-pair: only one type in scope declares every unit name of the literal")
    void literalUniquePair() {
        final CheckSupport.Outcome outcome = body("use app.base::Beats as B;", """
                let a = 1minute30sec;
                let b = 7beat;
                let c = 1minute;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(literal(outcome, 0).type().name()).isEqualTo("Ticks"),
                () -> assertThat(count(literal(outcome, 0))).isEqualTo(1800L),
                () -> assertThat(literal(outcome, 1).type().name()).isEqualTo("Beats"),
                () -> assertThat(count(literal(outcome, 2))).isEqualTo(1200L));
    }

    @Test
    @DisplayName("literal-unique-pair: `1minute` and `20t` are the same value whatever the spelling")
    void equalTrees() {
        final CheckSupport.Outcome outcome = body("", """
                let a: Ticks = 1minute;
                let b: Ticks = 60sec;
                let c: Ticks = 1200t;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(literal(outcome, 0).value()).isEqualTo(literal(outcome, 1).value())
                        .isEqualTo(literal(outcome, 2).value()),
                () -> assertThat(literal(outcome, 0).value()).isEqualTo(XiniValue.of(
                        XiniQuantity.of(literal(outcome, 0).type().toKeyType(), 1200L))));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("literal-unknown, literal-unknown-mixed: no type in scope declares every unit name")
    @CsvSource(delimiter = '~', textBlock = """
            literal-unknown       ~ 30secs      ~ XINI2211 no unit `secs` in scope @ 30secs | did you mean `sec`?
            literal-unknown       ~ 30second    ~ XINI2211 no unit `second` in scope @ 30second \
            | seconds of a `duration` are `s`
            literal-unknown       ~ 2mins       ~ XINI2211 no unit `mins` in scope @ 2mins \
            | minutes of a `duration` are `min`
            literal-unknown       ~ 2hours      ~ XINI2211 no unit `hours` in scope @ 2hours \
            | hours of a `duration` are `h`
            literal-unknown       ~ 2millis     ~ XINI2211 no unit `millis` in scope @ 2millis \
            | milliseconds of a `duration` are `ms`
            literal-unknown       ~ 2bytes      ~ XINI2211 no unit `bytes` in scope @ 2bytes | bytes of a `size` are `B`
            literal-unknown       ~ 3hearts     ~ XINI2211 no unit `hearts` in scope @ 3hearts \
            | did you mean `heart`?
            literal-unknown       ~ 3beat       ~ XINI2211 no unit `beat` in scope @ 3beat | did you mean `heart`?
            literal-unknown-mixed ~ 1minute5hp  ~ XINI2211 no quantity type that declares both \
            `minute` and `hp` in scope @ 1minute5hp
            """)
    void literalUnknown(@NotNull final String id, @NotNull final String text, @NotNull final String expected) {
        assertThat(described("let a = " + text + ";\n0", false)).containsExactly(expected);
    }

    @Test
    @DisplayName("literal-declaration-errors: a valid unit of a declaration with errors is no unknown unit")
    void literalOfADeclarationWithErrors() {
        assertAll(
                () -> assertThat(described("let a = 3badunit;\n0", false)).isEmpty(),
                () -> assertThat(described("let a = 3nounit;\n0", false))
                        .containsExactly("XINI2211 no unit `nounit` in scope @ 3nounit"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("literal-no-quantity-type: with no quantity type in scope a unit literal is XINI2211, never a bug")
    @CsvSource(delimiter = '~', textBlock = """
            lower-case-unit  ~ 1sec  ~ XINI2211 no unit `sec` in scope @ 1sec | seconds of a `duration` are `s`
            upper-radix      ~ 0X1F  ~ XINI2211 no unit `X` in scope @ 0X1F
            """)
    void noQuantityTypeInScope(@NotNull final String id, @NotNull final String text, @NotNull final String expected) {
        final String root = "#xini 1\n#module app.bare\n#scripts allow\nscript {\nfn f() -> int {\nlet a = " + text
                + ";\n0\n}\n}\n";
        final CheckSupport.Prepared prepared = CheckSupport.prepare(Map.of("root.xini", root), "root.xini", "f",
                Budget.builder().build());
        TypeChecker.create(prepared.environment()).checkFunction(prepared.item(), prepared.declaration());

        assertThat(prepared.diagnostics().snapshot().all().stream().filter(found -> found.severity()
                != Severity.WARNING).map(found -> line(found, root)).toList()).containsExactly(expected);
    }

    @Test
    @DisplayName("literal-mismatch: rule 3 types the literal first and the ordinary mismatch follows")
    void literalMismatch() {
        assertThat(described("let h: Health = 40t;\nlet d: duration = 40t;\nlet t: Ticks = 30s;\n0", false))
                .containsExactly("XINI2301 expected `Health`, but this is `Ticks` @ 40t",
                        "XINI2301 expected `duration`, but this is `Ticks` @ 40t",
                        "XINI2301 expected `Ticks`, but this is `duration` @ 30s");
    }

    @Test
    @DisplayName("literal-fraction, literal-negative-unsigned: a fraction that is whole and a negative literal")
    void literalFraction() {
        final CheckSupport.Outcome outcome = body("", """
                let h: Health = 2.5heart;
                let n: Ticks = -1minute;
                let m = -1minute30sec;
                0
                """);

        assertAll(
                () -> assertThat(outcome.errors()).isEmpty(),
                () -> assertThat(count(literal(outcome, 0))).isEqualTo(5L),
                () -> assertThat(count(literal(outcome, 1))).isEqualTo(-1200L),
                () -> assertThat(count(literal(outcome, 2))).isEqualTo(-1800L));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("literal-not-whole, literal-order, literal-fraction-not-last, literal-range, "
            + "literal-negative-unsigned: malformed and out-of-range literals")
    @CsvSource(delimiter = '~', textBlock = """
            literal-not-whole         ~ let h: Health = 0.5hp;   ~ XINI2324 `0.5hp` is not a valid \
            `Health`: a fraction that is no whole number of `hp` @ 0.5hp
            literal-order             ~ let t: Ticks = 30sec1minute; ~ XINI2324 \
            `30sec1minute` is not a valid `Ticks`: units not in descending order @ 30sec1minute \
            | write the amounts from the largest unit to the smallest, each unit at most once
            literal-fraction-not-last ~ let t = 1.5minute30sec;  ~ XINI2324 `1.5minute30sec` \
            is not a valid `Ticks`: a fraction before the last amount @ 1.5minute30sec \
            | write a fraction in only the last amount
            literal-range             ~ let h: Health = 2_000_000_000heart; ~ XINI2303 \
            `2_000_000_000heart` does not fit `Health` @ 2_000_000_000heart
            literal-range             ~ let h = 99999999999999999999999hp; ~ XINI2303 \
            `99999999999999999999999hp` does not fit `Health` @ 99999999999999999999999hp
            literal-negative-unsigned ~ let p: Px = -5px;        ~ XINI2303 `-5px` does not fit `Px` @ -5px
            literal-negative-unsigned ~ let p = 65536px;         ~ XINI2303 `65536px` does not fit `Px` \
            @ 65536px
            """)
    void malformed(@NotNull final String id, @NotNull final String statement, @NotNull final String expected) {
        assertThat(described(statement + "\n0", false)).containsExactly(expected);
    }

    @Test
    @DisplayName("literal-secret-masked: a secret script never shows the text or the unit names of a literal")
    void literalSecretMasked() {
        final String body = """
                let a = 7zqmarker;
                let b = 3sec;
                let c: Health = 0.5hp;
                let d: Px = -5px;
                0
                """;

        final List<String> plain = described(body, false);
        final List<String> secret = described(body, true);

        assertAll(
                () -> assertThat(String.join("\n", plain)).contains("zqmarker", "`sec`", "0.5hp", "-5px",
                        "whole number"),
                () -> assertThat(secret).hasSize(4),
                () -> assertThat(secret).extracting(line -> line.substring(0, 8))
                        .containsExactly("XINI2211", "XINI2212", "XINI2324", "XINI2303"),
                () -> assertThat(secret).allSatisfy(line -> assertThat(line.replaceFirst(" @ [^|]*", ""))
                        .doesNotContain("zqmarker", "sec", "0.5", "hp", "-5px", "whole number")
                        .contains(XiniValue.MASK)));
    }

    @Test
    @DisplayName("literal-expected: the scrutinee of a match is the expected type of a unit-literal pattern")
    void patterns() {
        final CheckSupport.Outcome accepted = check("""
                script {
                  fn f(t: Ticks) -> int {
                    match t { 3sec => 1, 1minute => 2, -5t => 3, _ => 0 }
                  }
                }
                """);
        final CheckSupport.Outcome rejected = check("""
                script {
                  fn f(t: Ticks) -> int {
                    match t { 5hp => 1, _ => 0 }
                  }
                }
                """);

        assertAll(
                () -> assertThat(accepted.errors()).isEmpty(),
                () -> assertThat(rejected.errors()).containsExactly("XINI2405"));
    }

    @Test
    @DisplayName("literal-order: a literal of 10,000 parts is charged by its length and finishes")
    void longLiteral() {
        final String text = "1t".repeat(10_000);

        final List<String> found = assertTimeoutPreemptively(Duration.ofSeconds(60),
                () -> described("let a = " + text + ";\n0", false));

        assertThat(found).hasSize(1).first().asString().startsWith("XINI2324 `1t1t1t");
    }
}
