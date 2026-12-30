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
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;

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

        assertThat(broken.codes()).hasSize(1);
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

        assertThat(alone.render()).contains("`LIMTI` is not defined").doesNotContain("did you mean");
        assertThat(beside.render()).contains("`LIMTI` is not defined").contains("did you mean `LIMTIS`?");
    }

    /**
     * Loads a file of lines without scripts.
     *
     * @param lines the lines after the header, joined by {@code \\n}
     * @return the result
     */
    @NotNull
    private static XiniLoadResult loadLines(@NotNull final String lines) {
        return Xini.tryLoad(XiniSource.text("input.xini", "#xini 1\n" + lines.replace("\\n", "\n") + "\n"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the help for a value or a type names what the file loads with")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            t: duration = 5           | add a unit, for example `5s`           | t: duration = 5s
            t: duration = -5          | add a unit, for example `-5s`          | t: duration = -5s
            t: duration = 1.5         | add a unit, for example `1.5s`         | t: duration = 1.5s
            t: duration = 1_000       | add a unit, for example `1_000s`       | t: duration = 1_000s
            t: duration? = 5          | add a unit, for example `5s`           | t: duration? = 5s
            t: List<duration> = [5]   | add a unit, for example `5s`           | t: List<duration> = [5s]
            t: size = 5               | add a unit, for example `5MB`          | t: size = 5MB
            t: size = 1.5             | add a unit, for example `1.5MB`        | t: size = 1.5MB
            t: duration = 5minn       | did you mean `5min`?                   | t: duration = 5min
            t: duration = 5mins       | did you mean `5min`?                   | t: duration = 5min
            t: duration = 1h5imn      | did you mean `1h5min`?                 | t: duration = 1h5min
            t: duration = 5mis        | did you mean `5min` or `5ms`?          | t: duration = 5min
            t: duration = 5mis        | did you mean `5min` or `5ms`?          | t: duration = 5ms
            t: size = 5MBB            | did you mean `5MB` or `5MiB`?          | t: size = 5MB
            k: boolean = yes          | write `true` or `false`                | k: boolean = true
            k: boolean = off          | write `true` or `false`                | k: boolean = false
            k: boolean = 1            | write `true` or `false`                | k: boolean = true
            k: boolean = "yes"        | write `true` or `false`                | k: boolean = true
            k: List<boolean> = [1]    | write `true` or `false`                | k: List<boolean> = [true]
            k: boolean = TRUE         | did you mean `true`?                   | k: boolean = true
            k: bool? = False          | did you mean `false`?                  | k: bool? = false
            k: list<int> = [1]        | a list type is written `List<int>`     | k: List<int> = [1]
            k: LIST<int> = [1]        | a list type is written `List<int>`     | k: List<int> = [1]
            k: array<int> = [1]       | a list type is written `List<int>`     | k: List<int> = [1]
            k: list<int>? = [1]       | a list type is written `List<int>`     | k: List<int>? = [1]
            k: List<list<int>> = [[1]] | a list type is written `List<int>`    | k: List<List<int>> = [[1]]
            k: map<string, int> = {}  | a map type is written `Map<string, int>` | k: Map<string, int> = {}
            k: [int] = [1]            | a list type is written `List<int>`     | k: List<int> = [1]
            k: [int]? = [1]           | a list type is written `List<int>`     | k: List<int>? = [1]
            k: List<[int]> = [[1]]    | a list type is written `List<int>`     | k: List<List<int>> = [[1]]
            """)
    void theCorrectedValueOrTypeLoads(@NotNull final String line, @NotNull final String help,
                                      @NotNull final String corrected) {
        final XiniLoadResult broken = loadLines(line);

        assertThat(broken.codes()).hasSize(1);
        assertThat(broken.render()).containsOnlyOnce("= help: ");
        assertThat(broken.render().lines()).contains("  | = help: " + help);
        assertThat(loadLines(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a word before a key that is no modifier gets the shape of a line, and the line loads in that shape")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            port 80          | port = 80
            port 80 = 1      | port = 80
            ports [80]       | ports = [80]
            server host = a  | "server host" = a
            """)
    void theShapeOfALineIsNamed(@NotNull final String line, @NotNull final String corrected) {
        final XiniLoadResult broken = loadLines(line);

        assertThat(broken.codes()).contains("XINI1300");
        assertThat(broken.render()).containsOnlyOnce("help: ").contains("help: a line is `key = value`; only modifiers "
                + "such as `read-only`, `override` or `secret` stand before a key or section");
        assertThat(loadLines(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no unit, literal or type is offered where it would not load or is a guess")
    @ValueSource(strings = {
            "t: duration = 0x5", "t: duration = 1e3", "t: duration = 99999999999999999999", "t: duration = soon",
            "t: size = -5", "t: duration = 5m", "t: duration = 5x", "t: duration = \"5\"", "t: size = 5qqq",
            "t: duration = 5L", "t: duration = TRUE", "t: size = False", "k: int = TRUE", "k: int = yes",
            "k: List<int, int> = [1]", "k: list<int, int> = [1]",
            "k: map<int> = {}", "k: strng<int> = [1]", "k: [[int]] = [1]", "k: [] = [1]", "k: [int = [1]",
            "unit Ticks: [int] { t = 1 }", "k: map<int, string> = {}", "k: [list] = [1]", "k: [strng] = [1]",
            "k: list<strng> = [1]", "k: Map<[int], int> = {}", "k: [int]?? = [1]", "k: list<int??> = [1]"
    })
    void noGuessIsOffered(@NotNull final String line) {
        final XiniLoadResult result = loadLines(line);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.render()).doesNotContain("add a unit").doesNotContain("did you mean")
                .doesNotContain("is written").doesNotContain("write `true`");
    }

    /**
     * Loads a file that overrides keys of an included one.
     *
     * @param upper the lines of the file after the include
     * @param lower the lines of the included file {@code lib.xini} after its header
     * @return the result
     */
    @NotNull
    private static XiniLoadResult loadOver(@NotNull final String upper, @NotNull final String lower) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\n" + upper + "\n",
                "lib.xini", "#xini 1\n#scripts allow\n" + lower + "\n")), "app.xini"));
    }

    @ParameterizedTest(name = "{0} over {1}")
    @DisplayName("the help for a refused override names what closes the key, and the files load without it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            override f = 2      | final f = 1   | `f` is `final` in mem:/lib.xini | f = 1
            f = 2               | final f = 1   | `f` is `final` in mem:/lib.xini | f = 1
            override f = 2      | f = ${ 1 }    | add `open` to `f` in mem:/lib.xini | open f = ${ 1 }
            override f = ${ 2 } | f = 1         | add `open` to `f` in mem:/lib.xini | open f = 1
            override s.f = 2    | s.f = ${ 1 }  | add `open` to `s.f` in mem:/lib.xini | open s.f = ${ 1 }
            """)
    void theOpenedKeyIsOverridden(@NotNull final String upper, @NotNull final String lower,
                                  @NotNull final String help, @NotNull final String corrected) {
        final XiniLoadResult broken = loadOver(upper, lower);

        assertThat(broken.codes()).containsExactly("XINI1600");
        assertThat(broken.render()).containsOnlyOnce("= help: ").contains("= help: " + help + "\n");
        assertThat(loadOver(upper, corrected).codes()).isEmpty();
    }

    @Test
    @DisplayName("a replacement that also needs `override` gets a help with both steps")
    void bothStepsAreNamed() {
        final XiniLoadResult broken = loadOver("f = 2", "f = ${ 1 }");

        assertThat(broken.codes()).containsExactly("XINI1600");
        assertThat(broken.render()).containsOnlyOnce("= help: ")
                .contains("= help: add `open` to `f` in mem:/lib.xini and write `override` before `f` here\n");
        assertThat(loadOver("override f = 2", "open f = ${ 1 }").codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a key of a plain INI file is not asked to be open")
    @ValueSource(strings = {"override f = ${ 2 } | f = 1", "f = ${ 2 } | f = 1",
            "[s]\noverride f = ${ 2 } | [s]\nf = 1"})
    void aKeyOfAPlainFileIsNotOpened(@NotNull final String files) {
        final String[] parts = files.split(" \\| ");
        final XiniLoadResult broken = Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.memory(
                XiniMemoryFiles.of(Map.of(
                        "app.xini", "#xini 1\n#scripts allow\n#include 'leaf.ini'\n" + parts[0] + "\n",
                        "leaf.ini", parts[1] + "\n")), "app.xini"));

        assertThat(broken.codes()).contains("XINI1600");
        assertThat(broken.render()).doesNotContain("`open`")
                .contains("= help: mem:/leaf.ini is a plain INI file, and a script cannot replace a key of it\n");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("eight times as many errors with a help cost at most twelve times the processor time")
    @CsvSource(delimiter = '|', textBlock = """
            port@ k@ = 1           | XINI1300
            overide k@ = 1         | XINI1300
            t@: duration = 5minn   | XINI1102
            t@: boolean = yes      | XINI1102
            t@: list<int> = [1]    | XINI1101
            t@: [int] = [1]        | XINI1101
            override c@ = 2        | XINI1600
            """)
    void manyHelpsStayCheap(@NotNull final String line, @NotNull final String code) {
        assertThat(loadOver(repeated(line, 4), repeated("final c@ = 1", 4)).codes()).contains(code);
        final Load small = new Load(line, 2_000);
        final Load large = new Load(line, 16_000);
        small.processorTime(8);
        large.processorTime(1);

        // the small file is loaded eight times in one measurement, so both measurements do the same work and last
        // equally long: Windows counts processor time in steps of 15.6 milliseconds, and a step lost or gained by
        // one short load alone would move the ratio by a third; the rounds alternate, so a change of the load on
        // the machine falls on both sizes
        long smallest = Long.MAX_VALUE;
        long largest = Long.MAX_VALUE;
        for (int round = 0; round < 3; round++) {
            smallest = Math.min(smallest, small.processorTime(8));
            largest = Math.min(largest, large.processorTime(1));
        }
        assertThat(8L * largest).isLessThanOrEqualTo(12L * smallest);
    }

    /**
     * Two files of the same size that load together.
     *
     * @param upper text of the including file
     * @param lower text of the included file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Load(@NotNull String upper, @NotNull String lower) {

        /**
         * Builds the files from a line.
         *
         * @param line line of the including file, with {@code @} for its number
         * @param count number of lines of each file
         */
        Load(@NotNull final String line, final int count) {
            this(repeated(line, count), repeated("final c@ = 1", count));
        }

        /**
         * Measures the processor time of loading the files several times in a row.
         *
         * @param times number of loads
         * @return processor time of the current thread in nanoseconds
         */
        long processorTime(final int times) {
            final XiniLoadResult[] results = new XiniLoadResult[times];
            final long before = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            for (int load = 0; load < times; load++) {
                results[load] = loadOver(this.upper, this.lower);
            }
            final long spent = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - before;
            for (final XiniLoadResult result : results) {
                assertThat(result.codes()).isNotEmpty();
            }
            return spent;
        }
    }

    /**
     * Repeats a line with a number in place of each {@code @}.
     *
     * @param line line to repeat
     * @param count number of lines
     * @return the lines
     */
    @NotNull
    private static String repeated(@NotNull final String line, final int count) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append(line.replace("@", Integer.toString(index))).append('\n');
        }
        return text.toString();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a misspelled modifier gets the question for the near one, and the files load with it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            overide k = 2                | override   | override k = 2
            overrride k = 2              | override   | override k = 2
            ovreride k = 2               | override   | override k = 2
            Override k = 2               | override   | override k = 2
            overide k: int = 2           | override   | override k: int = 2
            overide s.v = 2              | override   | override s.v = 2
            overide [db]\\nx = 2          | override   | override [db]\\nx = 2
            readonly n = 1               | read-only  | read-only n = 1
            read_only n = 1              | read-only  | read-only n = 1
            raed-only n = 1              | read-only  | read-only n = 1
            volatil n = 1                | volatile   | volatile n = 1
            fianl n = 1                  | final      | final n = 1
            FINAL n = 1                  | final      | final n = 1
            opne n = ${ 1 }              | open       | open n = ${ 1 }
            loacl n = 1                  | local      | local n = 1
            requird r: int               | required   | required r: int
            depricated("old") n = 1      | deprecated | deprecated("old") n = 1
            depricated( 'old' ) n = 1    | deprecated | deprecated( 'old' ) n = 1
            opne("app.xini", 'app.xini') n = ${ 1 } | open | open("app.xini", 'app.xini') n = ${ 1 }
            """)
    void theNearModifierIsAccepted(@NotNull final String line, @NotNull final String modifier,
                                   @NotNull final String corrected) {
        final String lower = "k = 1\ns.v = 1\n[db]\nx = 1";
        final XiniLoadResult broken = loadOver(line.replace("\\n", "\n"), lower);

        assertThat(broken.codes()).contains("XINI1300");
        assertThat(broken.render()).containsOnlyOnce("help: ")
                .contains("help: did you mean `" + modifier + "`?");
        assertThat(loadOver(corrected.replace("\\n", "\n"), lower).codes())
                .filteredOn(code -> !(modifier.equals("required") && code.equals("XINI1310"))).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a word that means no modifier clearly, or whose line would not load with it, gets no question")
    @ValueSource(strings = {
            "port 80", "oven temperature = 1", "locale k = 2", "locals k = 2", "opens k = 2", "finale k = 2",
            "finals k = 2", "overrode k = 2", "overtime k = 2", "overline k = 2", "overwrite k = 2", "repaired k = 2",
            "retired k = 2", "rewired k = 2", "vocal k = 2", "focal k = 2", "penal k = 2", "pen k = 2", "pin k = 2",
            "level k = 2", "legal k = 2", "loyal k = 2", "local-host k = 2", "socket k = 2", "secure k = 2",
            "secrte k = 2", "Secret_ k = 2", "sacred k = 2", "decorated k = 2", "voltage k = 2", "read k = 2",
            "overide k", "overide k 2", "overide my key = 2", "read-only overide k = 2", "overide read-only k = 2",
            "overide(app) k = 2", "requird k = 2", "requird k: int = 2", "requird [db]", "depricated k = 2",
            "overide = 2", "depricated() k = 2", "depricated(old) k = 2", "depricated(\"a\", \"b\") k = 2",
            "depricated(\"a\",) k = 2", "depricated(\"a\" k = 2", "depricated(\"a) k = 2", "opne() k = ${ 1 }",
            "opne(app,) k = ${ 1 }", "opne(app lib) k = ${ 1 }", "opne(app. ) k = ${ 1 }", "opne(,app) k = ${ 1 }"
    })
    void noModifierIsGuessed(@NotNull final String line) {
        final XiniLoadResult result = loadOver(line, "k = 1\n[db]\nx = 1");

        assertThat(result.render()).doesNotContain("did you mean");
    }

    @Test
    @DisplayName("beside a secret, two files that differ only in the word before a key give the same report")
    void noModifierIsNamedBesideASecret() {
        for (final String lower : List.of("secret password = \"hunter2\"\nk = 1", "# a secrte\nk = 1")) {
            assertThat(loadOver("overide k = 2", lower).render()).isEqualTo(loadOver("abcdefg k = 2", lower).render())
                    .contains("help: a line is `key = value`").doesNotContain("hunter2");
        }
        assertThat(loadOver("overide k = 2", "k = 1").render())
                .isNotEqualTo(loadOver("abcdefg k = 2", "k = 1").render());
    }
}
