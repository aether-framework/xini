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
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that {@code return} leaves the body from every position with the value of every carrier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReturnTest {

    @ParameterizedTest(name = "{0}: {2}")
    @DisplayName("return leaves the body from statement, tail, operand, binding and nested block")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ 4 ~ return 4;
            int ~ 4 ~ return 4
            int ~ 4 ~ return return 4
            int ~ 4 ~ if c { return 4; } 5
            int ~ 5 ~ if !c { return 4; } 5
            int ~ 4 ~ if c { return 4; } else { return 5; }
            int ~ 4 ~ if c { 4 } else { return 5; }
            int ~ 4 ~ { { if c { return 4; } } } 1 / z
            int ~ 4 ~ 1 + (return 4)
            int ~ 4 ~ (return 4) + 1 / z
            int ~ XINI3002 ~ 1 / z + (return 4)
            int ~ 4 ~ 1 + if c { return 4; } else { 6 }
            int ~ 7 ~ 1 + if !c { return 4; } else { 6 }
            int ~ 4 ~ let v = if c { return 4; } else { 6 }; v + 1
            int ~ 4 ~ let v = { if c { return 4; } 6 }; v + 1
            int ~ 4 ~ let v = 1 + { let w = { return 4; 5 }; w }; v + 1
            int ~ 4 ~ let _ = (return 4); 5
            int ~ 4 ~ let mut v = 1; v = (return 4); v
            int ~ 4 ~ -(return 4)
            int ~ 4 ~ let u = { if c { return 4; } }; 5
            int ~ 4 ~ let u = if c { return 4; }; 5
            int ~ 4 ~ if (return 4) { 5 } else { 6 }
            int ~ 4 ~ if c && (return 4) { 5 } else { 6 }
            int ~ 6 ~ if !c && (return 4) { 5 } else { 6 }
            int ~ 4 ~ (return 4) == 1; 5
            int ~ 4 ~ let v = 30s / { return 4 }; 5
            int ~ 4 ~ let v = 1KB / (return 4); 5
            int ~ 4 ~ let mut q = 5s; q /= { return 4 }; 5
            int ~ 5 ~ if !c { let v = 1KB / (return 4); } 5
            duration ~ PT5S ~ 30s / { return 5s }
            double ~ -0.0 ~ 1.0 + if c { return -0.0; } else { 2.0 }
            double ~ 2.5 ~ return 2.5;
            float ~ 2.5 ~ return 2.5;
            boolean ~ true ~ return true;
            boolean ~ false ~ true && if c { return false; } else { true }
            boolean ~ true ~ 1 == (return true)
            string ~ a ~ return "a";
            string ~ a ~ "b" + if c { return "a"; } else { "c" }
            u64 ~ 18446744073709551615 ~ return 18446744073709551615;
            () ~ () ~ return;
            () ~ () ~ return ();
            () ~ () ~ return { let a = 1; };
            () ~ () ~ if c { return; } 1 / z;
            () ~ () ~ let a = 1 + if c { return; } else { 2 };
            """)
    void leavesTheBody(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(CompileSupport.run(type, "let c = true; let z = 0; " + body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}: {2}")
    @DisplayName("return leaves the function or closure it stands in, and no other")
    @CsvSource(delimiter = '~', textBlock = """
            int     ~ 4    ~ one(return 4)
            int     ~ 4    ~ two(1, return 4)
            int     ~ 4    ~ two(return 4, 1 / 0)
            int     ~ 4    ~ 1 + one(if true { return 4; } else { 5 })
            int     ~ 6    ~ 1 + one(if false { return 4; } else { 5 })
            int     ~ 11   ~ 1 + early(1)
            int     ~ 4    ~ 1 + early(return 4)
            int     ~ 4    ~ let f = |x: int| x; f(return 4)
            int     ~ 4    ~ let f: fn(int) -> int = return 4; f(1 / 0)
            int     ~ 11   ~ let f = |x: int| { let y = 1 + if x > 0 { return 10; } else { 2 }; y }; 1 + f(1)
            int     ~ 4    ~ let f = |x: int| { let y = 1 + if x > 0 { return 10; } else { 2 }; y }; 1 + f(0)
            double  ~ 3.5  ~ let f = || { 1.0 + if true { return 2.5; } else { 1.0 } }; 1.0 + f()
            boolean ~ true ~ let f = || { false && false || if true { return false; } else { true } }; !f()
            string  ~ ab   ~ let f = || { "x" + if true { return "b"; } else { "c" } }; "a" + f()
            ()      ~ ()   ~ let f = || { let a = 1 + if true { return; } else { 2 }; }; f()
            int     ~ 7    ~ return one(return one(7));
            int     ~ 5    ~ let v = one(return 5); v
            """)
    void leavesOneFunction(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        final Program program = Program.of("fn one(x: int) -> int { x } fn two(x: int, y: int) -> int { x + y }"
                + " fn early(x: int) -> int { 1 + if x > 0 { return 10; } else { 2 } }\n"
                + "fn t() -> " + type + " { " + body + " }");

        assertThat(program.run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("code after a binding that never completes compiles and does not run")
    @CsvSource(delimiter = '~', textBlock = """
            let v = (return 4); v
            let v = (return 4); v;  5
            let v = (return 4); let w = v; w
            let v = { return 4; }; 1 + v
            let mut v = (return 4); v = (return 5); v
            let v = (return 4); 1 / z
            """)
    void compilesUnreachableReads(@NotNull final String body) {
        assertThat(CompileSupport.run("int", "let z = 0; " + body)).isEqualTo("4");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("every operator of a type with units compiles beside an operand that never yields")
    @EnumSource(value = BinaryOperator.class, mode = EnumSource.Mode.EXCLUDE, names = {"AND", "OR"})
    void leavesOperatorsWithUnits(@NotNull final BinaryOperator operator) {
        for (final String unit : List.of("5s", "5KB")) {
            final CheckType type = unit.endsWith("B") ? CheckType.SIZE : CheckType.DURATION;
            final UnitArithmetic units = Objects.requireNonNull(UnitArithmetic.of(type), unit);
            final boolean both = units.result(operator, type, type) != null;
            runsWhenDefined(both || units.result(operator, type, units.base()) != null,
                    unit + " " + operator.symbol() + " (return 4)");
            // a shift that is never reached takes no type from its right operand
            runsWhenDefined(both || units.result(operator, units.base(), type) != null || operator.symbol().equals("<<")
                    || operator.symbol().equals(">>"), "(return 4) " + operator.symbol() + " " + unit);
        }
    }

    /**
     * Compares what the checker accepts with the table, and runs what it accepts.
     *
     * @param defined whether the table defines the operation
     * @param operation the operation, which returns 4
     */
    private static void runsWhenDefined(final boolean defined, @NotNull final String operation) {
        final Program program = Program.of("fn t() -> int { let v = " + operation + "; 5 }");

        assertThat(program.accepts("t")).as(operation).isEqualTo(defined);
        if (defined) {
            assertThat(program.run(ExecutionContext.create())).as(operation).isEqualTo("4");
        }
    }
}
