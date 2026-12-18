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
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code ?} in functions, closures, values and checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerTryTest {
    private static final String DECLARATIONS = "fn opt() -> int? = None; fn res() -> Result<int, string> = Ok(1);"
            + " fn num() -> Result<int, long> = Ok(1); fn stop() -> never = loop { };";
    private static final Expectation<CheckType> CHECK = Expectation.check(
            CheckType.resultOf(CheckType.UNIT, CheckType.STRING));

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a function and a closure return the failure")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ Result<long, string> ~ let a = res()?; let b: int = a; Ok(1) ~ Ok(long:1)
            @@ ~ string? ~ let a = opt()?; let b: int = a; None ~ None
            @@ ~ int ~ let f = || { let a = res()?; Ok(a) }; let r: Result<int, string> = f(); 0 ~ int:0
            @@ ~ int ~ let f = || { let a = opt()?; Some(a) }; let r: int? = f(); 0 ~ int:0
            @@ ~ int ~ let f = || -> Result<(), string> { res()?; Ok(()) }; 0 ~ int:0
            """)
    void acceptsInFunctions(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.tail(outcome))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a failure that the body cannot carry is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ res()? ~ XINI2309
            @@ ~ int ~ opt()? ~ XINI2309
            @@ ~ Result<int, long> ~ Ok(res()?) ~ XINI2309
            @@ ~ Result<int, string> ~ Ok(opt()?) ~ XINI2309
            @@ ~ int? ~ Some(res()?) ~ XINI2309
            @@ ~ int ~ let f = || { res()?; num()?; Ok(1) }; 0 ~ XINI2309
            @@ ~ int ~ 5? ~ XINI2307
            @@ ~ int ~ gone()? ~ XINI2201
            @@ ~ int ~ let f = |x| x?; 0 ~ XINI2304
            """)
    void rejectsInFunctions(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).containsExactly(expected);
    }

    @ParameterizedTest(name = "{0} {2}")
    @DisplayName("a value stops or becomes None, and a check fails with the text")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            VALUE ~ int ~ res()? ~ res?TRAP
            VALUE ~ int ~ num()? ~ num?TRAP
            VALUE ~ optional ~ Some(opt()?) ~ Some(opt?YIELD_NONE)
            VALUE ~ open ~ Some(opt()?) ~ Some(opt?YIELD_NONE)
            CHECK ~ check ~ res()?; Ok(()) ~ Ok(Unit)
            """)
    void acceptsInBodies(@NotNull final BodyKind kind, @NotNull final String expected, @NotNull final String body,
                         @NotNull final String tail) {
        final CheckSupport.BodyOutcome outcome = CheckSupport.value(kind, DECLARATIONS, expectation(expected), body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(outcome.body().body().tail()).replace("Call", tail.contains("opt") ? "opt"
                : tail.contains("num") ? "num" : "res")).isEqualTo(tail);
    }

    @ParameterizedTest(name = "{0} {2}")
    @DisplayName("a failure that a value or a check cannot carry is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            VALUE ~ int ~ opt()?
            VALUE ~ open ~ opt()?
            CHECK ~ check ~ opt()?; Ok(())
            CHECK ~ check ~ num()?; Ok(())
            """)
    void rejectsInBodies(@NotNull final BodyKind kind, @NotNull final String expected, @NotNull final String body) {
        final CheckSupport.BodyOutcome outcome = CheckSupport.value(kind, DECLARATIONS, expectation(expected), body);

        assertThat(outcome.errors()).as(body).containsExactly("XINI2309");
    }

    @Test
    @DisplayName("a closure in a value returns its own failure")
    void keepsClosuresApart() {
        assertThat(CheckSupport.value(BodyKind.VALUE, DECLARATIONS, expectation("int"),
                "let f = || { let a = opt()?; Some(a) }; f() ?? 1").codes()).isEmpty();
    }

    @Test
    @DisplayName("the message names the type that the body would need")
    void namesTheNeededType() {
        assertThat(check("", "int", "res()?").first("XINI2309").message()).contains("`Result<_, string>`");
        assertThat(check("", "int", "opt()?").first("XINI2309").message()).contains("`_?`");
        assertThat(check("", "int", "5?").first("XINI2307").message()).contains("`?`").contains("`int`");
    }

    @NotNull
    private static Expectation<CheckType> expectation(@NotNull final String text) {
        return switch (text) {
            case "int" -> Expectation.check(CheckType.INT);
            case "optional" -> Expectation.check(CheckType.optionalOf(CheckType.INT));
            case "check" -> CHECK;
            default -> Expectation.infer();
        };
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("the message for a body that never ends names no type")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            VALUE ~ open ~ let x = opt()?; stop()
            VALUE ~ int ~ let x = opt()?; stop()
            CHECK ~ check ~ let x = opt()?; stop()
            CHECK ~ check ~ let x = num()?; stop()
            """)
    void namesNoTypeForEndlessBodies(@NotNull final BodyKind kind, @NotNull final String expected,
                                     @NotNull final String body) {
        final CheckSupport.BodyOutcome outcome = CheckSupport.value(kind, DECLARATIONS, expectation(expected), body);

        assertThat(outcome.errors()).as(body).containsExactly("XINI2309");
        assertThat(outcome.diagnostics()).filteredOn(item -> item.code().equals("XINI2309")).singleElement()
                .satisfies(item -> assertThat(item.message())
                        .isEqualTo("? cannot be used here: the body does not return at all"));
    }

    @Test
    @DisplayName("a value that never ends may yield None when an optional is expected")
    void acceptsEndlessOptionals() {
        assertThat(CheckSupport.value(BodyKind.VALUE, DECLARATIONS, expectation("optional"),
                "let x = opt()?; stop()").errors()).isEmpty();
    }

    @Test
    @DisplayName("a second ? behind a rejected one has no report of its own")
    void reportsRejectedTryOnce() {
        assertThat(CheckSupport.body("", "int", "((None)?)?; 0").errors()).containsExactly("XINI2309");
    }
}
