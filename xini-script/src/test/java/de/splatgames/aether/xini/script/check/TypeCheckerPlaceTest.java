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
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the assignment to a part of a local.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerPlaceTest {
    private static final String DECLARATIONS = "struct Point { x: int, y: long }"
            + " struct Deep { b: List<Point> } const K: Point = Point { x: 1, y: 2 };"
            + " fn make() -> Point = Point { x: 1, y: 2 };";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a part of a mutable local can be assigned")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            p: Point ~ int ~ let mut q = p; q.y = 1; q.x ~ q.0
            xs: List<int> ~ int ~ let mut q = xs; q[0] += 1; q[0] ~ q[int:0]
            m: Map<string, long> ~ long ~ let mut q = m; q["k"] = 1; q["k"] ~ q[string:k]
            d: Deep ~ int ~ let mut q = d; q.b[0].x = 1; q.b[0].x ~ q.0[int:0].0
            @@ ~ int ~ let mut q = (1, "a"); q.0 = 2; (q).0 = 3; q.0 ~ q.0
            p: Point ~ int ~ let mut q = p; q.y <<= 2; q.x ~ q.0
            @@ ~ int ~ let mut x = return 1; x.a = 1; 0 ~ int:0
            @@ ~ int ~ let mut x = return 1; x.a.b[0] += 1; 0 ~ int:0
            @@ ~ int ~ let mut x = return 1; x[0] = 1; 0 ~ int:0
            """)
    void acceptsPlaces(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.tail(outcome))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a place that cannot be assigned is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            p: Point ~ int ~ p.x = 1; 0 ~ XINI2311
            p: Point ~ int ~ let q = p; q.x += 1; 0 ~ XINI2311
            @@ ~ int ~ make().x = 1; 0 ~ XINI2311
            @@ ~ int ~ K.x = 1; 0 ~ XINI2311
            @@ ~ int ~ 5 = 1; 0 ~ XINI2311
            @@ ~ int ~ gone.x = 1; 0 ~ XINI2201
            @@ ~ int ~ (gone) = 1; 0 ~ XINI2201
            @@ ~ int ~ let x = 1; (x) = 2; x ~ XINI2311
            s: Point? ~ Point? ~ let mut q = s; q?.x = 2; q ~ XINI2311
            s: Point? ~ int ~ s?.x = 2; 0 ~ XINI2309
            p: Point ~ int ~ p.m() = 3; 0 ~ XINI2209
            @@ ~ int ~ (1) = 2; 0 ~ XINI2311
            p: Point ~ int ~ let mut q = p; q.nope = |x| x; 0 ~ XINI2209
            p: Point ~ int ~ let mut q = p; q.x = "a"; 0 ~ XINI2301
            p: Point ~ int ~ let mut q = p; q.x += "a"; 0 ~ XINI2307
            p: Point ~ int ~ let mut q = p; q[0] = 1; 0 ~ XINI2307
            xs: List<int> ~ int ~ let mut q = xs; q["a"] = 1; 0 ~ XINI2301
            """)
    void rejectsPlaces(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).containsExactly(expected);
    }

    @Test
    @DisplayName("the statement names the local, the steps with their types and the operator")
    void recordsSteps() {
        final CheckSupport.Outcome outcome = check("d: Deep", "int", "let mut q = d; q.b[0].y += 1; q.b[0].x");
        final HirStmt.Update update = (HirStmt.Update) CheckSupport.block(outcome).statements().get(1);

        assertThat(outcome.codes()).isEmpty();
        assertThat(update.target().name()).isEqualTo("q");
        assertThat(update.operator()).isEqualTo(BinaryOperator.ADD);
        assertThat(update.path()).hasSize(3);
        assertThat(((HirStmt.Update.Step.Field) update.path().getFirst()).index()).isZero();
        assertThat(update.path().get(1)).isInstanceOf(HirStmt.Update.Step.Index.class);
        assertThat(update.path().get(2)).isEqualTo(new HirStmt.Update.Step.Field(1, CheckType.LONG));
        assertThat(CheckSupport.show(update.value())).isEqualTo("long:1");
    }

    @Test
    @DisplayName("writing a part does not count as a use of the local, a compound assignment does")
    void countsReads() {
        assertThat(check("p: Point", "int", "let mut q = p; q.x = 1; 0").codes()).hasSize(1).doesNotContain("BUG");
        assertThat(check("p: Point", "int", "let mut q = p; q.x += 1; 0").codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("parentheses around a place change nothing")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            (x) = 2 ~ x = 2
            ((x)) = 2 ~ x = 2
            (x) += 2 ~ x += 2
            (q.x) = 2 ~ q.x = 2
            ((q).x) += 2 ~ q.x += 2
            """)
    void ignoresParentheses(@NotNull final String written, @NotNull final String plain) {
        final String before = "let mut x = 1; let mut q = p; ";
        final CheckSupport.Outcome outcome = check("p: Point", "int", before + written + "; x + q.x");
        final CheckSupport.Outcome expected = check("p: Point", "int", before + plain + "; x + q.x");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.block(outcome).statements().get(2))
                .hasSameClassAs(CheckSupport.block(expected).statements().get(2));
        assertThat(CheckSupport.nodes(outcome.function().body()).stream().map(CheckSupport::show))
                .isEqualTo(CheckSupport.nodes(expected.function().body()).stream().map(CheckSupport::show).toList());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a place that starts at no name is not given one")
    @ValueSource(strings = {"5 = 1; 0", "(5) = 1; 0", "make().x = 1; 0", "s?.x = 2; 0"})
    void namesNoPlace(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check("s: Point?", "Point?", body.replace("; 0", "; s"));

        assertThat(outcome.errors()).as(body).containsExactly("XINI2311");
        assertThat(outcome.first("XINI2311").message())
                .isEqualTo("cannot assign to this expression: it is not declared mut");
    }

    @Test
    @DisplayName("a failure operator in a place of a value that cannot be assigned adds no second error")
    void reportsTheWholePlaceOnce() {
        for (final BodyKind kind : new BodyKind[] {BodyKind.VALUE, BodyKind.CHECK}) {
            final CheckSupport.BodyOutcome outcome = CheckSupport.value(kind, DECLARATIONS, kind == BodyKind.VALUE
                    ? Expectation.check(CheckType.INT)
                    : Expectation.check(CheckType.resultOf(CheckType.UNIT, CheckType.STRING)),
                    "let o: (int, int)? = None; o?.0 = 3; " + (kind == BodyKind.VALUE ? "1" : "Ok(())"));

            assertThat(outcome.errors()).as(kind.name()).containsExactly("XINI2311");
        }
    }
}
