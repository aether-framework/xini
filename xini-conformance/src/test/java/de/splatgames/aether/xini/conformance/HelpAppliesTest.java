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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a file loads once the help of its error is followed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class HelpAppliesTest {

    /**
     * Everything before the tested script.
     */
    private static final String BEFORE = """
            #xini 1
            #scripts allow
            script {
                struct Pt { width: int, height: int }
                impl Pt { fn square(a: int) -> Pt = Pt { width: a, height: a }; }
                enum Mode { Fast, Slow, Custom(int) }
                const LIMIT: int = 5;
                fn half(x: int) -> int = x / 2;
            }
            top: int = 1
            [server]
            slots: int = 4
            fn twice(x: int) -> int = x * 2
            """;

    /**
     * Loads a file with one script.
     *
     * @param script the script
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String script) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", BEFORE + "v = ${ " + script + " }\n"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the help names what is written instead, and the file loads with it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let count = 1; cuont             | cuont    | count
            let mut count = 1; cuont = 2; count | cuont | count
            LIMTI                            | LIMTI    | LIMIT
            hafl(2)                          | hafl     | half
            mxa(1, 2)                        | mxa      | max
            let e: int? = null; e.is_none() | null | None
            slots * 4                        | slots    | self.slots
            top + 1                          | top      | root.top
            twice(2)                         | twice    | self.twice
            self.slot                        | slot     | slots
            Pt { widht: 1, height: 2 }.width | widht    | width
            let widht = 1; Pt { height: 2, widht }.width | widht } | width: widht }
            Pt::square(1).widht              | widht    | width
            Pt::sqaure(1).width              | sqaure   | square
            5.to_strng()                     | to_strng | to_string
            Mode::Fsat == Mode::Slow         | Fsat     | Fast
            Mode::Cutsom(1) == Mode::Slow    | Cutsom   | Custom
            int::MXA                         | MXA      | MAX
            let mut counts = [1]; cuonts[0] = 2; counts.len() | cuonts | counts
            [1].map(haf).len()               | haf      | half
            let width = 1; Pt { widht, height: 3 }.width | widht | width
            """)
    void theCorrectedFileLoads(@NotNull final String script, @NotNull final String wrong,
                               @NotNull final String right) {
        final XiniLoadResult broken = load(script);
        final String offered = right.replace(" }", "");
        final int last = script.lastIndexOf(wrong);
        final String corrected = script.substring(0, last) + right + script.substring(last + wrong.length());

        // the parser has its own error for `null`
        assertThat(broken.codes()).filteredOn(code -> !code.equals("XINI2106")).hasSize(1);
        assertThat(broken.render()).contains("= help: ").contains("`" + offered + "`");
        assertThat(load(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the help names the conversion, the comparison or the change that the file loads with")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let x: long = self.slots; x      | convert it with `.to<long>()` | let x: long = self.slots.to<long>(); x
            let x: double = self.slots; x    | convert it with `.to<double>()` | \
            let x: double = self.slots.to<double>(); x
            let x: string = self.slots; x    | convert it with `.to_string()` | \
            let x: string = self.slots.to_string(); x
            let x: string = 5; x             | convert it with `.to_string()` | let x: string = 5.to_string(); x
            let x: string = 5s; x            | convert it with `.to_string()` | let x: string = 5s.to_string(); x
            let x: string = { 5 }; x         | convert it with `.to_string()` | let x: string = { 5.to_string() }; x
            let x: long = self.slots + 1; x  | put parentheses around it and convert it with `.to<long>()` | \
            let x: long = (self.slots + 1).to<long>(); x
            let x: string = -1; x            | put parentheses around it and convert it with `.to_string()` | \
            let x: string = (-1).to_string(); x
            let x: long = (self.slots + 1); x | convert it with `.to<long>()` | \
            let x: long = (self.slots + 1).to<long>(); x
            let d = 2.5; let x: int = d; x   | convert it with `.round().to<int>()` | \
            let d = 2.5; let x: int = d.round().to<int>(); x
            let d = 2.5; let x: float = d; x | convert it with `.to<float>()` | \
            let d = 2.5; let x: float = d.to<float>(); x
            let t = "7"; let x: int = t; x   | read the text with `.parse<int>()`, which gives a `Result` | \
            let t = "7"; let x: int = t.parse<int>().unwrap_or(0); x
            if self.slots { 1 } else { 2 }   | write a comparison, for example `a != 0` | \
            if self.slots != 0 { 1 } else { 2 }
            if 1 { 1 } else { 2 }            | write a comparison, for example `a != 0` | if 1 != 0 { 1 } else { 2 }
            let d = 2.5; if d { 1 } else { 2 } | write a comparison, for example `a > 0` | \
            let d = 2.5; if d > 0 { 1 } else { 2 }
            let b = true; if b = true { 1 } else { 2 } | compare with `==` | \
            let b = true; if b == true { 1 } else { 2 }
            let mut n = 1; while n = 1 { n += 1; } n | compare with `==` | let mut n = 1; while n == 1 { n += 1; } n
            let b = true; if b && self.slots = 4 { 1 } else { 2 } | compare with `==` | \
            let b = true; if b && self.slots == 4 { 1 } else { 2 }
            1;                               | remove the last `;` | 1
            let a = 1; a + 1;                | remove the last `;` | let a = 1; a + 1
            let n = 1; if (n = 1) { 1 } else { 2 } | compare with `==` | let n = 1; if (n == 1) { 1 } else { 2 }
            let n = 1; while (n = 2) { }; n  | compare with `==` | let n = 1; while (n == 2) { }; n
            match 2 { x if x = 2 => 1, _ => 0 } | compare with `==` | match 2 { x if x == 2 => 1, _ => 0 }
            """)
    void theOfferedChangeIsAccepted(@NotNull final String script, @NotNull final String help,
                                    @NotNull final String corrected) {
        final XiniLoadResult broken = load(script);

        assertThat(broken.codes()).hasSize(1);
        assertThat(broken.render()).containsOnlyOnce("= help: ").endsWith("= help: " + help);
        assertThat(load(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no conversion or change is offered where it would not be accepted")
    @ValueSource(strings = {
            "let width = 1.5; Pt { width, height: 1 }.width",
            "let x: int = 2.5; x",
            "let x: char = self.slots; x",
            "let x: string = [1]; x",
            "let x: Pt = self.slots; x.width",
            "let x: int = true; x",
            "if \"a\" { 1 } else { 2 }",
            "let a = 1; if a == 1 = true { 1 } else { 2 }",
            "let a = 1; if a = { 1 } else { 2 }",
            "let a = 1;",
            "1;;",
            "let mut l = [1]; l.push(2);",
            "let mut l = [1]; (l.push(2));",
            "let a = (); a;",
            "let x: int = \"x\"; x",
            "let mut a = 1; a = 2;",
            "while false { };"
    })
    void nothingIsOfferedThatWouldFail(@NotNull final String script) {
        final XiniLoadResult result = load(script);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("convert it").doesNotContain("comparison")
                .doesNotContain("compare with").doesNotContain("remove the last").doesNotContain("read the text");
    }

    /**
     * Loads a file whose function gives a value but names no result type.
     *
     * @param function the function, in a script block
     * @return the result
     */
    @NotNull
    private static XiniLoadResult loadFunction(@NotNull final String function) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.text("input.xini",
                "#xini 1\n#scripts allow\nscript {\n    struct Pt { width: int }\n    " + function + "\n}\n"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a function without a result type is offered the type of its value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            fn g(n: int) { n }             | int              | fn g(n: int) -> int { n }
            fn g(n: int) = n;              | int              | fn g(n: int) -> int = n;
            fn g() { 5 }                   | int              | fn g() -> int { 5 }
            fn g(n: int) { [n] }           | List<int>        | fn g(n: int) -> List<int> { [n] }
            fn g(n: string) { Some(n) }    | string?          | fn g(n: string) -> string? { Some(n) }
            """)
    void theResultTypeIsAccepted(@NotNull final String function, @NotNull final String type,
                                 @NotNull final String corrected) {
        final XiniLoadResult broken = loadFunction(function);

        assertThat(broken.codes()).hasSize(1);
        assertThat(broken.render()).endsWith("= help: add the result type: `-> " + type + "`");
        assertThat(loadFunction(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no result type is offered when one is written or the value has none that can be written")
    @ValueSource(strings = {"fn g(n: int) -> string { n }", "fn g(n: int) { None }", "fn g(n: int) { |x| x }",
            "fn g(n: int) -> () { n }", "fn g(n: int) { missing(n) }",
            "fn g(n: int) { if n 5 }", "fn g(n: int) { if n > 1 { return; } n }"})
    void noResultTypeIsOffered(@NotNull final String function) {
        final XiniLoadResult result = loadFunction(function);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("add the result type");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a broken path ends in an error and offers no name")
    @ValueSource(strings = {"::slots", "self.", "slots.", "Mode::", "Pt { : 1 }"})
    void brokenPathsOfferNothing(@NotNull final String script) {
        final XiniLoadResult result = load(script);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.codes()).doesNotContain("XINI3026");
        assertThat(result.render()).doesNotContain("did you mean");
    }

    @Test
    @DisplayName("the value of a constant is offered another constant, never the constant itself")
    void constantsAreNotTheirOwnValue() {
        final String text = "#xini 1\n#scripts allow\nscript {\n    const LIMIT: int = LIMTI;\n%s}\n";
        final XiniLoadResult alone = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.formatted("")));
        final XiniLoadResult beside = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.formatted(
                "    const LIMITS: int = 5;\n    const LIMTIS: int = 6;\n")));

        assertThat(alone.render()).contains("cannot find `LIMTI` in this scope").doesNotContain("did you mean");
        assertThat(beside.render()).contains("cannot find `LIMTI` in this scope").contains("did you mean `LIMTIS`?");
    }
}
