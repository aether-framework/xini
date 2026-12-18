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
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the operators of declared quantity types in running scripts.
 *
 * <p>A quantity computes as its base integer type: every operator under its overflow policy, with the traps of the
 * base and the name of the quantity in them. A result is written as the name of its type and its count in the base
 * unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityOperatorsTest {

    /**
     * Unit declarations of every program.
     */
    @NotNull
    private static final String UNITS = """
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            unit Px: u16 { px = 1, tile = 16px }
            unit Big: u64 { b = 1 }
            unit Small: i8 { sm = 1 }
            unit Octet: u8 { oct = 1 }
            unit Wide: u32 { wd = 1 }
            """;

    /**
     * Bindings in front of every expression. They are no literals at the place of use.
     */
    @NotNull
    private static final String BINDINGS = "let tmax = Ticks::MAX; let tmin = Ticks::MIN; let hmax = Health::MAX;"
            + " let hmin = Health::MIN; let pmax = Px::MAX; let bmax = Big::MAX; let zero: long = 0;"
            + " let minus: long = -1; let minus8: i8 = -1; let smax = Small::MAX; let smin = Small::MIN;"
            + " let omax = Octet::MAX; let wmax = Wide::MAX; ";

    /**
     * Upper bound of the steps the search for the least sufficient step limit starts from.
     */
    private static final long MOST_STEPS = 64L;

    @ParameterizedTest(name = "{2}")
    @DisplayName("a quantity computes under the policy of its operator, in the range of its base type")
    @CsvSource(delimiter = '~', textBlock = """
            Ticks  ~ Ticks 25                   ~ 1sec + 5t
            Ticks  ~ Ticks -5                   ~ 1sec - 25t
            Ticks  ~ Ticks 60                   ~ 3 * 1sec
            Ticks  ~ Ticks 60                   ~ 1sec * 3
            Ticks  ~ Ticks -9223372036854775808 ~ tmax +% 1t
            Ticks  ~ Ticks 9223372036854775807  ~ tmin -% 1t
            Ticks  ~ Ticks -2                   ~ tmax *% 2
            Ticks  ~ Ticks 9223372036854775807  ~ tmax +| 1t
            Ticks  ~ Ticks -9223372036854775808 ~ tmin -| 1t
            Ticks  ~ Ticks -9223372036854775808 ~ tmax *| -2
            Ticks  ~ Ticks -3                   ~ -7t / 2
            Ticks  ~ Ticks -3                   ~ 7t / -2
            Ticks  ~ Ticks -1                   ~ -7t % 2t
            Ticks  ~ Ticks 1                    ~ 7t % -2t
            Ticks  ~ Ticks 0                    ~ tmin % -1t
            Health ~ Health 6                   ~ 1heart * 3
            Health ~ Health -2147483648         ~ hmax +% 1hp
            Health ~ Health 2147483647          ~ hmin -% 1hp
            Health ~ Health -2147483648         ~ hmin -| 1hp
            Health ~ Health 2147483647          ~ hmax *| 2
            Health ~ Health -2147483647         ~ -hmax
            Health ~ Health 3                   ~ 7hp / 2
            Health ~ Health -1                  ~ -7hp % 2hp
            Px     ~ Px 48                      ~ 1tile * 3
            Px     ~ Px 0                       ~ pmax +% 1px
            Px     ~ Px 65535                   ~ 0px -% 1px
            Px     ~ Px 65534                   ~ pmax *% 2
            Px     ~ Px 65535                   ~ pmax +| 1px
            Px     ~ Px 0                       ~ 0px -| 1px
            Px     ~ Px 65535                   ~ pmax *| 2
            Px     ~ Px 3                       ~ 7px / 2
            Px     ~ Px 1                       ~ 7px % 2px
            Ticks  ~ Ticks 0                    ~ Ticks::ZERO
            Ticks  ~ Ticks -9223372036854775808 ~ Ticks::MIN
            Ticks  ~ Ticks 9223372036854775807  ~ Ticks::MAX
            Big    ~ Big 18446744073709551615   ~ bmax
            Big    ~ Big 0                      ~ bmax +% 1b
            Big    ~ Big 18446744073709551615   ~ 0b -% 1b
            Big    ~ Big 18446744073709551614   ~ bmax *% 2
            Big    ~ Big 18446744073709551615   ~ bmax +| 1b
            Big    ~ Big 0                      ~ 0b -| 1b
            Big    ~ Big 18446744073709551615   ~ bmax *| 2
            Big    ~ Big 9223372036854775807    ~ bmax / 2
            Big    ~ Big 6148914691236517205    ~ bmax / 3
            Big    ~ Big 5                      ~ bmax % 10b
            Big    ~ Big 1                      ~ bmax % 2b
            Wide   ~ Wide 0                     ~ wmax +% 1wd
            Wide   ~ Wide 4294967295            ~ 0wd -% 1wd
            Wide   ~ Wide 4294967294            ~ wmax *% 2
            Wide   ~ Wide 4294967295            ~ wmax +| 1wd
            Wide   ~ Wide 0                     ~ 0wd -| 1wd
            Wide   ~ Wide 4294967295            ~ wmax *| 2
            Wide   ~ Wide 2147483647            ~ wmax / 2
            Wide   ~ Wide 5                     ~ wmax % 10wd
            Small  ~ Small -128                 ~ smax +% 1sm
            Small  ~ Small 127                  ~ smin -% 1sm
            Small  ~ Small -2                   ~ smax *% 2
            Small  ~ Small 127                  ~ smax +| 1sm
            Small  ~ Small -128                 ~ smin -| 1sm
            Small  ~ Small -128                 ~ smax *| -2
            Small  ~ Small -127                 ~ -smax
            Small  ~ Small -3                   ~ -7sm / 2
            Small  ~ Small -1                   ~ -7sm % 2sm
            Small  ~ Small 0                    ~ smin % -1sm
            Octet  ~ Octet 0                    ~ omax +% 1oct
            Octet  ~ Octet 255                  ~ 0oct -% 1oct
            Octet  ~ Octet 254                  ~ omax *% 2
            Octet  ~ Octet 255                  ~ omax +| 1oct
            Octet  ~ Octet 0                    ~ 0oct -| 1oct
            Octet  ~ Octet 255                  ~ omax *| 2
            Octet  ~ Octet 127                  ~ omax / 2
            Octet  ~ Octet 5                    ~ omax % 10oct
            """)
    void computes(@NotNull final String type, @NotNull final String expected, @NotNull final String expression) {
        assertThat(run(type, BINDINGS + expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a count outside the base range and a divisor of zero trap at the operator, naming the domain")
    @CsvSource(delimiter = '~', textBlock = """
            XINI3001 ~ `Ticks` overflow in `+`  ~ tmax + 1t
            XINI3001 ~ `Ticks` overflow in `-`  ~ tmin - 1t
            XINI3001 ~ `Ticks` overflow in `*`  ~ tmax * 2
            XINI3001 ~ `Ticks` overflow in `*`  ~ 2 * tmax
            XINI3001 ~ `Ticks` overflow in `/`  ~ tmin / minus
            XINI3001 ~ `long` overflow in `/`   ~ tmin / -1t
            XINI3002 ~ division by zero         ~ 1sec / zero
            XINI3002 ~ division by zero         ~ 1sec / Ticks::ZERO
            XINI3002 ~ division by zero         ~ 1sec % Ticks::ZERO
            XINI3001 ~ `Health` overflow in `+` ~ hmax + 1hp
            XINI3001 ~ `Health` overflow in `-` ~ hmin - 1hp
            XINI3001 ~ `Health` overflow in `*` ~ hmax * 2
            XINI3001 ~ `Health` overflow in `-` ~ -hmin
            XINI3001 ~ `Px` overflow in `+`     ~ pmax + 1px
            XINI3001 ~ `Px` overflow in `-`     ~ 0px - 1px
            XINI3001 ~ `Px` overflow in `*`     ~ pmax * 2
            XINI3001 ~ `Big` overflow in `+`    ~ bmax + 1b
            XINI3001 ~ `Big` overflow in `-`    ~ 0b - 1b
            XINI3001 ~ `Big` overflow in `*`    ~ bmax * 2
            XINI3002 ~ division by zero         ~ bmax / 0
            XINI3002 ~ division by zero         ~ bmax % Big::ZERO
            XINI3001 ~ `Wide` overflow in `+`   ~ wmax + 1wd
            XINI3001 ~ `Wide` overflow in `-`   ~ 0wd - 1wd
            XINI3001 ~ `Wide` overflow in `*`   ~ wmax * 2
            XINI3002 ~ division by zero         ~ wmax / 0
            XINI3001 ~ `Small` overflow in `+`  ~ smax + 1sm
            XINI3001 ~ `Small` overflow in `-`  ~ smin - 1sm
            XINI3001 ~ `Small` overflow in `*`  ~ smax * 2
            XINI3001 ~ `Small` overflow in `-`  ~ -smin
            XINI3001 ~ `Small` overflow in `/`  ~ smin / minus8
            XINI3001 ~ `i8` overflow in `/`     ~ smin / -1sm
            XINI3002 ~ division by zero         ~ smax % Small::ZERO
            XINI3001 ~ `Octet` overflow in `+`  ~ omax + 1oct
            XINI3001 ~ `Octet` overflow in `-`  ~ 0oct - 1oct
            XINI3001 ~ `Octet` overflow in `*`  ~ omax * 2
            XINI3002 ~ division by zero         ~ omax / 0
            """)
    void trapsOutsideTheRange(@NotNull final String code, @NotNull final String message,
                              @NotNull final String expression) {
        final Program program = Program.withUnits(UNITS, "fn t() -> int { " + BINDINGS + "let v = " + expression
                + "; 1 }");
        final XiniTrap trap = trap(program);

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(trap.trapMessage().toPlainString()).isEqualTo(message);
        assertThat(program.at(trap.location())).isEqualTo(expression);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a quotient of two quantities is a base number, and quantities are ordered as their base")
    @CsvSource(delimiter = '~', textBlock = """
            long    ~ 20    ~ 1sec / 1t
            long    ~ -3    ~ -7t / 2t
            int     ~ 3     ~ 7hp / 2hp
            u16     ~ 4095  ~ pmax / 16px
            boolean ~ true  ~ 1sec == 20t
            boolean ~ false ~ 1sec != 20t
            boolean ~ true  ~ -1t < 0t
            boolean ~ true  ~ hmin <= hmax
            boolean ~ false ~ tmin >= 0t
            boolean ~ true  ~ pmax > 1px
            boolean ~ true  ~ bmax > 1b
            boolean ~ true  ~ Big::MAX > 1b
            boolean ~ false ~ Big::MAX < 1b
            boolean ~ true  ~ 1tile > 15px
            u64     ~ 1     ~ bmax / bmax
            u64     ~ 18446744073709551615 ~ bmax / 1b
            u32     ~ 1     ~ wmax / wmax
            i8      ~ -128  ~ smin / 1sm
            u8      ~ 255   ~ omax / 1oct
            """)
    void relates(@NotNull final String type, @NotNull final String expected, @NotNull final String expression) {
        assertThat(run(type, BINDINGS + expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("the count of a quantity is its base value, the unsigned maximum included")
    @CsvSource(delimiter = '~', textBlock = """
            long ~ 60                   ~ 3sec.count()
            long ~ -9223372036854775808 ~ Ticks::MIN.count()
            int  ~ 2147483647           ~ Health::MAX.count()
            u16  ~ 65535                ~ Px::MAX.count()
            u64  ~ 18446744073709551615 ~ Big::MAX.count()
            """)
    void counts(@NotNull final String type, @NotNull final String expected, @NotNull final String expression) {
        assertThat(run(type, expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("an assignment with an operator behaves as the binary operator")
    @CsvSource(delimiter = '~', textBlock = """
            Ticks ~ Ticks 6                   ~ let mut t = 1t; t += 5t; t
            Ticks ~ Ticks 40                  ~ let mut t = 1sec; t *= 2; t
            Ticks ~ Ticks 9                   ~ let mut t = 1sec; t %= 11t; t
            Ticks ~ Ticks 6                   ~ let mut t = 20t; t /= 3; t
            Px    ~ Px 65534                  ~ let mut p = Px::MAX; p -= 1px; p
            Ticks ~ Ticks 0                   ~ let mut t = Ticks::MIN; t %= -1t; t
            Big   ~ Big 9223372036854775807   ~ let mut b = Big::MAX; b /= 2; b
            """)
    void assignsWithOperators(@NotNull final String type, @NotNull final String expected,
                              @NotNull final String body) {
        assertThat(run(type, body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("an assignment with an operator traps as the binary operator")
    @CsvSource(delimiter = '~', textBlock = """
            XINI3002 ~ let mut t = 1t; t /= 0; 1                 ~ t /= 0;
            XINI3001 ~ let mut t = Ticks::MAX; t += 1t; 1        ~ t += 1t;
            XINI3001 ~ let mut h = Health::MAX; h *= 2; 1        ~ h *= 2;
            XINI3001 ~ let mut t = Ticks::MIN; t /= -1; 1        ~ t /= -1;
            """)
    void trapsInAssignments(@NotNull final String code, @NotNull final String body, @NotNull final String location) {
        final Program program = Program.withUnits(UNITS, "fn t() -> int { " + body + " }");
        final XiniTrap trap = trap(program);

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location())).isEqualTo(location);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a postfix unit multiplies by its factor, widening a narrower integer")
    @CsvSource(delimiter = '~', textBlock = """
            Ticks  ~ Ticks 600         ~ 30.sec
            Ticks  ~ Ticks 2400        ~ let rounds: int = 2; rounds.minute
            Ticks  ~ Ticks 60          ~ Ticks::sec(3)
            Ticks  ~ Ticks -100        ~ let i: int = -5; i.sec
            Ticks  ~ Ticks -128        ~ let s: i8 = -128; s.t
            Ticks  ~ Ticks 65535       ~ let p: u16 = 65535; p.t
            Ticks  ~ Ticks 4294967295  ~ let u: u32 = 4294967295; u.t
            Health ~ Health -256       ~ let s: i8 = -128; s.heart
            Px     ~ Px 4080           ~ let p: u16 = 255; p.tile
            long   ~ 5000000           ~ let n: int = 5; n.ms.as_nanos()
            long   ~ 3000              ~ let n: int = 3; n.KB.as_bytes()
            """)
    void appliesUnits(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(run(type, body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a postfix unit outside the range traps at the postfix expression")
    @CsvSource(delimiter = '~', textBlock = """
            `Health` overflow in `*` ~ Health::MAX.count().heart
            `Health` overflow in `*` ~ Health::heart(Health::MAX.count())
            `size` overflow in `*`   ~ (-1).KB
            `Px` overflow in `*`     ~ Px::MAX.count().tile
            """)
    void trapsInUnits(@NotNull final String message, @NotNull final String expression) {
        final Program program = Program.withUnits(UNITS, "fn t() -> int { let v = " + expression + "; 1 }");
        final XiniTrap trap = trap(program);

        assertThat(trap.code().id()).isEqualTo("XINI3001");
        assertThat(trap.trapMessage().toPlainString()).isEqualTo(message);
        assertThat(program.at(trap.location())).isEqualTo(expression);
    }

    @ParameterizedTest(name = "{0} = {1} - {2}")
    @DisplayName("a postfix unit, a count and a constant cost what the written operation costs")
    @CsvSource(delimiter = '~', textBlock = """
            let x: int = 3; x.sec              ~ let x: int = 3; 1sec * 3                ~ 0
            let x: int = 3; x.sec              ~ let x: int = 3; x.to<long>().sec         ~ -1
            let x: int = 3; Ticks::sec(x)      ~ let x: int = 3; 1sec * 3                ~ 0
            let x: u16 = 3; x.t                ~ let x: u16 = 3; 1t * 3                  ~ 0
            let x: int = 3; x.ms               ~ let x: int = 3; 1ms * 3                 ~ 0
            let x = 3sec; x.count().sec        ~ let x = 3sec; (x / 1t).sec              ~ 0
            let x = Ticks::MAX; x              ~ let x = 9223372036854775807t; x         ~ 0
            """)
    void chargesLikeTheWrittenForm(@NotNull final String body, @NotNull final String written, final long more) {
        assertThat(leastSteps(body) - leastSteps(written)).isEqualTo(more);
    }

    @ParameterizedTest(name = "{0} into {1}")
    @DisplayName("a widening is free only when the target holds every value of the source")
    @CsvSource(delimiter = '~', textBlock = """
            I8  ~ I64 ~ true
            I32 ~ I64 ~ true
            U16 ~ I64 ~ true
            U32 ~ I64 ~ true
            I8  ~ I32 ~ true
            I64 ~ I64 ~ true
            U16 ~ U64 ~ true
            U64 ~ U64 ~ true
            U64 ~ I64 ~ false
            I64 ~ U16 ~ false
            I8  ~ U16 ~ false
            I64 ~ I32 ~ false
            U32 ~ I32 ~ false
            I32 ~ U64 ~ false
            """)
    void containsKinds(@NotNull final IntegerKind source, @NotNull final IntegerKind target, final boolean expected) {
        assertThat(Operators.contains(target, source)).isEqualTo(expected);
    }

    @Test
    @DisplayName("an explicit conversion that the factor follows keeps its charge")
    void chargesExplicitConversions() {
        assertThat(leastSteps("let x: int = 3; 1sec * x.to<long>()")
                - leastSteps("let x: int = 3; x.sec")).isEqualTo(1L);
    }

    /**
     * Runs a body as the function {@code t} and writes its result.
     *
     * @param type result type of {@code t}
     * @param body body of {@code t}
     * @return a quantity as its type name and count, any other value as {@link CompileSupport#show(XiniValue)}
     */
    @NotNull
    private static String run(@NotNull final String type, @NotNull final String body) {
        final Program program = Program.withUnits(UNITS, "fn t() -> " + type + " { " + body + " }");
        final XiniValue value = program.compile().evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT);
        if (value instanceof final XiniValue.Quantity quantity) {
            return quantity.value().type().name() + " " + quantity.value().toBigInteger();
        }
        return CompileSupport.show(value);
    }

    /**
     * Runs the function {@code t} of a program and returns its trap.
     *
     * @param program program to run
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Program program) {
        return assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.compile().evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT))
                .actual();
    }

    /**
     * Finds the least step limit under which a body runs, stepping down from {@link #MOST_STEPS}.
     *
     * <p>A conversion of one step goes first, so that a body that costs nothing still needs a limit of one, the least
     * limit there is.
     *
     * @param body body of {@code t}, whose value is a quantity
     * @return the least sufficient number of steps
     */
    private static long leastSteps(@NotNull final String body) {
        final Program program = Program.withUnits(UNITS, "fn t() -> int { let one: int = 1; let _ = one.to<long>();"
                + " let _ = { " + body + " }; 1 }");
        final CompiledScript script = program.compile();
        long steps = MOST_STEPS;
        while (steps > 1L && runs(script, steps - 1L)) {
            steps--;
        }
        assertThat(runs(script, MOST_STEPS)).as("runs within %d steps", MOST_STEPS).isTrue();
        return steps;
    }

    /**
     * Reports whether a script runs to its end under a step limit.
     *
     * @param script compiled script
     * @param steps step limit
     * @return {@code false} if the step limit was exceeded
     */
    private static boolean runs(@NotNull final CompiledScript script, final long steps) {
        try {
            script.evaluate(ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)).build(),
                    CompileSupport.ENVIRONMENT);
            return true;
        } catch (final StepLimitExceeded exceeded) {
            return false;
        }
    }
}
