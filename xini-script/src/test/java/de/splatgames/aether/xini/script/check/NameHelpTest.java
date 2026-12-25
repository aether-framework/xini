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
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the help for names that do not exist: the offered name would work at that place, or none is offered.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class NameHelpTest {

    /**
     * Declarations that the bodies use.
     */
    private static final String DECLARATIONS = """
            struct Pt { width: int, height: int }
            impl Pt {
                fn area(self) -> int = self.width * self.height;
                fn square(a: int) -> Pt = Pt { width: a, height: a };
            }
            enum Mode { Fast, Slow, Custom(int), Named { level: int } }
            const LIMIT: int = 5;
            fn twice(x: int) -> int = x * 2;
            extern clock;
            extern fn lookup(a: int) -> int;
            """;

    /**
     * Lists every report of a body with its helps.
     *
     * @param outcome the checked body
     * @return one line for each report
     */
    @NotNull
    private static List<String> lines(@NotNull final CheckSupport.Outcome outcome) {
        final List<String> lines = new ArrayList<>();
        for (final CheckSupport.Reported item : outcome.diagnostics()) {
            lines.add(item.code() + " " + item.message() + (item.helps().isEmpty() ? ""
                    : " ~ " + String.join(" ~ ", item.helps())));
        }
        return lines;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("one mistake is one report with the name that works there")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let count = 1; cuont             | XINI2201 `cuont` is not defined ~ did you mean `count`?
            let mut count = 1; cuont = 2; count | XINI2201 `cuont` is not defined ~ did you mean `count`?
            LIMTI                            | XINI2201 `LIMTI` is not defined ~ did you mean `LIMIT`?
            twcie(2)                         | XINI2201 `twcie` is not defined ~ did you mean `twice`?
            mxa(1, 2)                        | XINI2201 `mxa` is not defined ~ did you mean `max`?
            ^let add = |x: int| x; ad(1) + add(1)^ | XINI2201 `ad` is not defined
            ^let adder = |x: int| x; addre(1)^ | XINI2201 `addre` is not defined ~ did you mean `adder`?
            let v = Tp { width: 1, height: 2 }; 0 | XINI2201 `Tp` is not defined
            let v = 5.to_strng(); 0          | XINI2209 no field or method `to_strng` on type `int` ~ \
            did you mean `to_string`?
            let v = Mode::Fsat; 0            | XINI2209 no field or method `Fsat` on type `Mode` ~ did you mean `Fast`?
            let v = Mode::Cutsom(1); 0       | XINI2209 no field or method `Cutsom` on type `Mode` ~ \
            did you mean `Custom`?
            let v = Pt::sqaure(1); 0         | XINI2209 no field or method `sqaure` on type `Pt` ~ \
            did you mean `square`?
            let v = Pt::sqaure; 0            | XINI2209 no field or method `sqaure` on type `Pt`
            int::MXA                         | XINI2209 no field or method `MXA` on type `int` ~ did you mean `MAX`?
            Pt::square(1).widht              | XINI2209 no field or method `widht` on type `Pt` ~ did you mean `width`?
            Pt::square(1).aera()             | XINI2209 no field or method `aera` on type `Pt` ~ did you mean `area`?
            Pt::square(1).squar()            | XINI2209 no field or method `squar` on type `Pt`
            let v = clock::nwo(); 0          | XINI2201 cannot resolve function `nwo` in module `clock` ~ \
            did you mean `now`?
            host::lokup(1)                   | XINI2616 host function `lokup` is not declared; add \
            `extern fn lokup(...)` ~ did you mean `host::lookup`?
            """)
    void offersTheName(@NotNull final String body, @NotNull final String expected) {
        assertThat(lines(CheckSupport.bodyWith(DECLARATIONS, "", "int", body)).stream()
                .filter(line -> !line.startsWith("XINI28")).toList()).containsExactly(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a word for the empty value that the parser reports is not reported again as an unknown name")
    @ValueSource(strings = {"let v: int? = null; 0", "let v: int? = nil; 0"})
    void leavesTheEmptyValueToTheParser(@NotNull final String body) {
        assertThat(lines(CheckSupport.bodyWith(DECLARATIONS, "", "int", body)).stream()
                .filter(line -> !line.startsWith("XINI28")).toList()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that would not work there is not offered")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let r = cuont; let count = 1; count         | declared later
            { let count = 1; count }; cuont             | in a block that ended
            ^let f = |count: int| count; f(cuont)^      | parameter of a finished closure
            let count = 1; cuont(2) + count             | no function
            let count = 1; cuont = 2; count             | not mutable
            ^let mut count = 1; let f = || { cuont = 2; }; f(); count^ | captured
            LIMTI(1)                                    | constant is not called
            LIMTI = 2; 0                                | constant is not assigned
            mxa                                         | built-in function is no value
            let max = 1; mxa(1, 2) + max                | local hides the built-in function
            let twice = 1; twcie(2) + twice             | local hides the function
            Slwo                                        | variant without its type
            """)
    void offersNothingWrong(@NotNull final String body, @NotNull final String why) {
        final CheckSupport.Reported found = CheckSupport.bodyWith(DECLARATIONS, "", "int", body).first("XINI2201");

        assertThat(found.helps()).as(why).isEmpty();
    }

    @Test
    @DisplayName("what fits the place is found behind names that do not fit")
    void looksPastNamesThatDoNotFit() {
        final String declarations = "const LIMITA: int = 1; const LIMITB: int = 2; const LIMITC: int = 3;\n"
                + "fn LIMITS(x: int) -> int = x;\n";

        assertThat(CheckSupport.bodyWith(declarations, "", "int", "LIMITX(1)").first("XINI2201").helps())
                .containsExactly("did you mean `LIMITS`?");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a function is no value, and an element of a list that cannot change is not assigned")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            twcie * 2
            let counts = [1]; cuonts[0] = 2; counts.len()
            """)
    void offersNeitherFunctionNorImmutable(@NotNull final String body) {
        assertThat(CheckSupport.bodyWith(DECLARATIONS, "", "int", body).first("XINI2201").helps()).isEmpty();
    }

    @Test
    @DisplayName("a local that can change is offered for an element, and a function where one is expected")
    void offersWhatFits() {
        assertThat(CheckSupport.body("", "int", "let mut counts = [1]; cuonts[0] = 2; counts.len()")
                .first("XINI2201").helps()).containsExactly("did you mean `counts`?");
        assertThat(CheckSupport.bodyWith(DECLARATIONS, "", "int", "[1].map(twcie).len()")
                .first("XINI2201").helps()).containsExactly("did you mean `twice`?");
    }

    @Test
    @DisplayName("a local whose value is already reported is offered and counts as used")
    void offersAPoisonedLocal() {
        assertThat(lines(CheckSupport.body("", "int", "let count = missing(); cuont"))).containsExactly(
                "XINI2201 `missing` is not defined",
                "XINI2201 `cuont` is not defined ~ did you mean `count`?");
    }

    @Test
    @DisplayName("a method of a later version of the language is not offered")
    void knowsTheVersion() {
        final String body = "[1].type_nmae().len()";

        assertThat(CheckSupport.body("", "int", body).first("XINI2209").helps()).isEmpty();
    }

    @Test
    @DisplayName("a method that changes its receiver is offered on a mutable local only")
    void knowsWhatCanChange() {
        assertThat(CheckSupport.body("", "int", "let mut a = [1]; a.psuh(2); a.len()").first("XINI2209").helps())
                .containsExactly("did you mean `push`?");
        assertThat(CheckSupport.body("", "int", "let a = [1]; a.psuh(2); a.len()").first("XINI2209").helps())
                .isEmpty();
    }

    @Test
    @DisplayName("the offered local counts as used, another unused one is still reported")
    void countsAsRead() {
        assertThat(lines(CheckSupport.body("", "int", "let count = 1; let other = 2; cuont"))).containsExactly(
                "XINI2201 `cuont` is not defined ~ did you mean `count`?",
                "XINI2801 variable `other` is never used");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("each mistake in the fields of a struct is one report that names it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            Pt { widht: 1, height: 2 }             | struct `Pt` has no field `widht` ~ did you mean `width`?
            Pt { height: 2, widht: 1 }             | struct `Pt` has no field `widht` ~ did you mean `width`?
            Pt { widht: 1, width: 1, height: 2 }   | struct `Pt` has no field `widht`
            Pt { depth: 1, height: 2 }             | struct `Pt` has no field `depth` ~ missing: `width`
            Pt { width: 1, colour: 2 }             | struct `Pt` has no field `colour` ~ missing: `height`
            Pt { width: 1 }                        | struct `Pt` needs field `height`
            Pt { }                                 | struct `Pt` needs field `width` ~ missing: `width`, `height`
            Pt { width: 1, height: 2, height: 3 }  | struct `Pt` repeats field `height`
            Mode::Named { levle: 1 }               | struct `Mode::Named` has no field `levle` ~ did you mean `level`?
            """)
    void literalFields(@NotNull final String literal, @NotNull final String expected) {
        assertThat(lines(CheckSupport.bodyWith(DECLARATIONS, "", "int", "let _v = " + literal + "; 0")))
                .containsExactly("XINI2310 " + expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a struct pattern reports its fields in the same way")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            Pt { widht: _, height: _ }             | struct `Pt` has no field `widht` ~ did you mean `width`?
            Pt { widht, height: _ }                | struct `Pt` has no field `widht` ~ did you mean `width: widht`?
            Pt { width: _ }                        | struct `Pt` needs field `height`
            Pt { width: _, height: _, height: _ }  | struct `Pt` repeats field `height`
            """)
    void patternFields(@NotNull final String pattern, @NotNull final String expected) {
        final List<String> lines = lines(CheckSupport.bodyWith(DECLARATIONS, "p: Pt", "int",
                "match p { " + pattern + " => 1, _ => 2 }"));

        assertThat(lines.stream().filter(line -> !line.startsWith("XINI28")).toList())
                .containsExactly("XINI2310 " + expected);
    }

    @Test
    @DisplayName("a shorthand offers the field with the local that exists")
    void shorthandKeepsItsLocal() {
        assertThat(lines(CheckSupport.bodyWith(DECLARATIONS, "", "int",
                "let widht = 1; let _v = Pt { widht, height: 2 }; 0"))).containsExactly(
                "XINI2310 struct `Pt` has no field `widht` ~ did you mean `width: widht`?");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a mistyped shorthand beside the local that was meant is one report")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let width = 1; let _v = Pt { widht, height: 3 }; 0
            match p { Pt { widht, height } => width + height }
            """)
    void oneMistakeInAShorthand(@NotNull final String body) {
        assertThat(lines(CheckSupport.bodyWith(DECLARATIONS, "p: Pt", "int", body)))
                .containsExactly("XINI2310 struct `Pt` has no field `widht` ~ did you mean `width`?");
    }

    @Test
    @DisplayName("a variant in a pattern is offered with the form that is written")
    void patternVariants() {
        final String body = "match m { Mode::Fsat => 1, Mode::Cutsom(_) => 2, _ => 3 }";

        assertThat(CheckSupport.bodyWith(DECLARATIONS, "m: Mode", "int", body).diagnostics())
                .filteredOn(item -> item.code().equals("XINI2209")).flatExtracting(CheckSupport.Reported::helps)
                .containsExactly("did you mean `Fast`?", "did you mean `Custom`?");
    }

    @Test
    @DisplayName("two loads give the same reports")
    void isDeterministic() {
        final String body = "let count = 1; let court = 2; coun + cuont + mxa(1, 2)";

        assertThat(lines(CheckSupport.body("", "int", body))).isEqualTo(lines(CheckSupport.body("", "int", body)));
    }

    /**
     * Writes a body with many locals and as many unknown names.
     *
     * @param count number of both
     * @return the body
     */
    @NotNull
    private static String many(final int count) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append("let local").append(index).append(" = 1;\n");
        }
        for (int index = 0; index < count; index++) {
            text.append("locla").append(index).append(";\n");
        }
        return text.append("0").toString();
    }

    @Test
    @DisplayName("the work grows with the number of names and not with its square")
    void isLinear() {
        final long few = steps(625);
        final long all = steps(5_000);

        assertThat((double) all).isLessThan(12.0 * few);
    }

    /**
     * Counts the budget steps of a body with many unknown names.
     *
     * @param count number of locals and of unknown names
     * @return the steps
     */
    private static long steps(final int count) {
        final Budget budget = Budget.builder().build();
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "", "int", many(count)),
                CheckSupport.NAME, budget);
        final long before = budget.steps();
        assertThat(CheckSupport.check(prepared).errors()).hasSize(Math.min(count, TypeChecker.MAX_DIAGNOSTICS));
        return budget.steps() - before;
    }

    @Test
    @DisplayName("the search stops when the load is cancelled")
    void isCancelled() {
        final AtomicInteger asked = new AtomicInteger();
        final Budget budget = Budget.builder().cancellation(() -> asked.incrementAndGet() > 20).build();

        assertThatThrownBy(() -> CheckSupport.check(CheckSupport.prepare(
                CheckSupport.wrap("", "", "int", many(5_000)), CheckSupport.NAME, budget)))
                .isInstanceOf(CancelledException.class);
    }
}
