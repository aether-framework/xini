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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which meaning a name has that a file shares with the library module, and the path that is never hidden.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class OwnNamesCheckTest {
    @Test
    @DisplayName("an own function, constant or import wins over the function of the library")
    void ownNameWins() {
        assertAll(
                () -> assertThat(CheckSupport.newer("fn max(a: string) -> string = a;", "", "string",
                        "max(\"a\")").codes()).isEmpty(),
                () -> assertThat(CheckSupport.newer("const max: string = \"a\";", "", "string", "max").codes())
                        .isEmpty(),
                () -> assertThat(CheckSupport.newer("fn Some(a: int) -> int = a;", "", "int", "Some(1)").codes())
                        .isEmpty(),
                () -> assertThat(CheckSupport.newer("use xini.prelude::max as larger;", "", "int",
                        "larger(1, 2)").codes()).isEmpty(),
                () -> assertThat(CheckSupport.newer("use xini.prelude::None as nothing;", "", "int?",
                        "nothing").codes()).isEmpty()
        );
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "int | xini.prelude::max(1, 2)",
            "int? | xini.prelude::Some(1)",
            "int? | xini.prelude::None",
            "Result<int, string> | xini.prelude::Ok(1)",
            "u16 | xini.prelude::u16::MAX",
            "int | { let xini: int = 1; xini.prelude::max(xini, 2) }",
            "int | match xini.prelude::Some(3) { xini.prelude::Some(x) => x, xini.prelude::None => 0 }"})
    @DisplayName("the full path reaches the library although the file has taken every name")
    void pathIsNeverHidden(@NotNull final String result, @NotNull final String body) {
        final String own = """
                fn max(a: string) -> string = a;
                fn Some(a: int) -> int = a;
                fn Ok(a: int) -> int = a;
                fn None() -> int = 1;
                struct xini {}
                """;

        assertThat(CheckSupport.newer(own, "", result, body).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "XINI2201 | xini.prelude::mxa(1, 2)",
            "XINI2201 | xini.prelude::List",
            "XINI2201 | xini.prelude::NaN",
            "XINI2201 | xini.prelude::Nope::MAX",
            "XINI2208 | xini.prelude::max",
            "XINI2208 | match 1 { xini.prelude::max => 1, _ => 2 }",
            "XINI2208 | match 1 { xini.prelude::max(_) => 1, _ => 2 }",
            "XINI2209 | xini.prelude::u16::NOPE",
            "XINI2209 | xini.prelude::u16::MAX::b",
            "XINI2305 | Some",
            "XINI2305 | xini.prelude::Some"})
    @DisplayName("a path that leads to nothing usable is one error")
    void wrongPaths(@NotNull final String code, @NotNull final String body) {
        assertThat(CheckSupport.newer("", "", "int", body).codes()).containsExactly(code);
    }

    @Test
    @DisplayName("a wrong name behind the module gets the closest member as help")
    void suggestsMembers() {
        assertThat(CheckSupport.newer("", "", "int", "xini.prelude::clmp(1, 2, 3)").first("XINI2201").helps())
                .containsExactly("did you mean `clamp`?");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"xini.prelude::max(1, 2)", "xini.prelude::max", "xini.prelude::u16::MAX",
            "xini.prelude::nothing_like_it(1)", "match 1 { xini.prelude::None => 1, _ => 2 }",
            "{ let _a: xini.prelude::int = 1; 1 }"})
    @DisplayName("a 1.0 file has no path into the library and learns the version that has it")
    void olderFileHasNoPath(@NotNull final String body) {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", body);

        assertAll(
                () -> assertThat(outcome.codes()).containsExactly("XINI0008"),
                () -> assertThat(outcome.first("XINI0008").helps())
                        .containsExactly("raise the header to `#xini 1.1`")
        );
    }

    @Test
    @DisplayName("a hidden constructor in a pattern is an error that names the path")
    void hiddenConstructorInPattern() {
        final String own = "fn Some(a: int) -> int = a;\nfn None() -> int = 1;";
        final CheckSupport.Outcome some = CheckSupport.newer(own, "a: int?", "int", "match a { Some(_) => 1, _ => 2 }");
        final CheckSupport.Outcome none = CheckSupport.newer(own, "a: int?", "int", "match a { None => 1, _ => 2 }");

        assertAll(
                () -> assertThat(some.codes()).containsExactly("XINI2208"),
                () -> assertThat(some.first("XINI2208").helps()).containsExactly(
                        "a name of this file hides the constructor; write `xini.prelude::Some(...)`"),
                () -> assertThat(none.codes()).containsExactly("XINI2208"),
                () -> assertThat(none.first("XINI2208").helps()).containsExactly(
                        "a name of this file hides the constructor; write `xini.prelude::None`")
        );
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "use xini.prelude::clamp as None; | None | write `xini.prelude::None`",
            "use xini.prelude::clamp as Some; | Some | write `xini.prelude::Some(...)`",
            "fn Ok() -> int = 1; | Ok | write `xini.prelude::Ok(...)`",
            "use xini.prelude::clamp as NaN; | NaN | rename the declaration or the import",
            "fn Infinity() -> int = 1; | Infinity | rename the declaration or the import",
            "use xini.prelude::clamp as Some; | Some(_) | write `xini.prelude::Some(...)`"})
    @DisplayName("a word of the language that the file gives another meaning never becomes a variable of a pattern")
    void hiddenWordInPattern(@NotNull final String own, @NotNull final String pattern, @NotNull final String help) {
        final CheckSupport.Outcome outcome = CheckSupport.newer(own, "a: float?", "int",
                "match a { " + pattern + " => 1, _ => 2 }");

        assertAll(
                () -> assertThat(outcome.codes()).containsExactly("XINI2208"),
                () -> assertThat(outcome.first("XINI2208").helps()).singleElement().asString().endsWith(help)
        );
    }

    @Test
    @DisplayName("a 1.0 file that declares a word of patterns keeps the variable it had")
    void olderFileKeepsTheVariable() {
        assertThat(CheckSupport.bodyWith("fn NaN() -> int = 1;", "a: int", "int", "match a { NaN => NaN }").errors())
                .isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"larger(_)", "1..=larger", "clamp(_)", "1..=clamp"})
    @DisplayName("a function of the library in a pattern has the wrong kind and is not called unknown")
    void libraryFunctionInPattern(@NotNull final String pattern) {
        assertThat(CheckSupport.newer("use xini.prelude::max as larger;", "a: int", "int",
                "match a { " + pattern + " => 1, _ => 2 }").codes()).containsExactly("XINI2208");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "nothing | `nothing`",
            "nothing(_, _) | `nothing`",
            "xini.prelude::Some | `xini.prelude::Some`",
            "xini.prelude::Some() | `xini.prelude::Some`",
            "xini.prelude::None(_) | `xini.prelude::None`",
            "Some | `Some`"})
    @DisplayName("a report about a constructor in a pattern names it as the file writes it")
    void patternNamesTheWrittenWord(@NotNull final String pattern, @NotNull final String written) {
        final CheckSupport.Outcome outcome = CheckSupport.newer("use xini.prelude::Some as nothing;", "a: int?",
                "int", "match a { " + pattern + " => 1, _ => 2 }");

        assertAll(
                () -> assertThat(outcome.codes()).containsExactly("XINI2305"),
                () -> assertThat(outcome.first("XINI2305").message()).contains(written)
        );
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "xini.prelude::clamp::x | built-in function | `xini.prelude::clamp`",
            "xini.prelude::Some::x | constructor | `xini.prelude::Some`"})
    @DisplayName("a path that goes through a function of the library does not claim that the function is missing")
    void pathThroughFunction(@NotNull final String path, @NotNull final String kind, @NotNull final String name) {
        final CheckSupport.Outcome outcome = CheckSupport.newer("", "", "int", path);

        assertAll(
                () -> assertThat(outcome.codes()).containsExactly("XINI2208"),
                () -> assertThat(outcome.first("XINI2208").message()).contains(kind, name)
        );
    }

    @Test
    @DisplayName("a local that hides a check function is a warning in a 1.1 file only")
    void hiddenByLocals() {
        final String body = "let fail: int = assert; let f = |todo: int| todo; f(fail)";

        assertAll(
                () -> assertThat(CheckSupport.newer("", "assert: int", "int", body).codes())
                        .containsExactly("XINI2814", "XINI2814", "XINI2814"),
                () -> assertThat(CheckSupport.newer("", "assert: int", "int", "assert").first("XINI2814").message())
                        .isEqualTo("`assert` hides the check function `xini.prelude::assert`"),
                () -> assertThat(CheckSupport.body("assert: int", "int", body).codes()).isEmpty()
        );
    }

    @Test
    @DisplayName("an attribute on the function silences the warning for its locals")
    void silencedForLocals() {
        final String text = """
                #xini 1.1
                #scripts allow
                script {
                  @allow("shadowed-check")
                  fn t(assert: int) -> int { let fail: int = assert; fail }
                  fn u(assert: int) -> int { assert }
                }
                """;

        assertAll(
                () -> assertThat(CheckSupport.run(text, "t").codes()).isEmpty(),
                () -> assertThat(CheckSupport.run(text, "u").codes()).containsExactly("XINI2814")
        );
    }

    @Test
    @DisplayName("a declaration in one file never changes a bare name in another")
    void otherFilesKeepTheirNames() {
        final Map<String, String> files = Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include "lib.xini"
                        script { fn t() -> int = max(1, 2); }
                        """,
                "lib.xini", """
                        #xini 1.1
                        #module m
                        #scripts allow
                        script {
                          pub fn max(a: string) -> string = a;
                          fn u() -> string = max("a");
                        }
                        """);

        assertThat(CheckSupport.run(files, "app.xini", "t").codes()).isEmpty();
    }
}
