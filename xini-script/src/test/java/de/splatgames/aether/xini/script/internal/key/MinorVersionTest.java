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
package de.splatgames.aether.xini.script.internal.key;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the header of a file decides which methods its scripts can call.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class MinorVersionTest {

    /**
     * Header of a file that uses version 1.1.
     */
    private static final String NEWER = "#xini 1.1\n#scripts allow\n";
    /**
     * Declarations that the rows use.
     */
    private static final String ITEMS = """
            [server.tls]
            port = 1
            [own]
            to_string = 5
            script {
                struct P { x: int }
                struct Own { x: int }
                impl Own { fn to_string(self) -> int { self.x } fn type_name() -> int { 1 } }
                struct Field { to_string: int }
                enum E { A, B(int) }
                struct G { x: int }
                impl G { fn to_string(self) -> string { "g" } }
                struct NoSelf { x: int }
                impl NoSelf { fn to_string() -> string { "n" } }
                struct Extra { x: int }
                impl Extra { fn to_string(self, a: int) -> string { "e" } }
            }
            """;

    /**
     * Checks one expression as the value of a key.
     *
     * @param header header of the file
     * @param expression the expression
     * @return the type, or what is reported with its help
     */
    @NotNull
    private static String verdict(@NotNull final String header, @NotNull final String expression) {
        return KeyLoads.files("root.xini", header + "r = ${ " + expression + " }\n" + ITEMS).verdict("r");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("to_string and type_name exist for every value from version 1.1 on")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            [1].to_string() ~ string ~ XINI2209 no field or method `to_string` on type `List<int>`
            (1, "a").to_string() ~ string ~ XINI2209 no field or method `to_string` on type `(int, string)`
            1.type_name() ~ string ~ XINI2209 no field or method `type_name` on type `int`
            P { x: 1 }.to_string() ~ string ~ XINI2209 no field or method `to_string` on type `P`
            P { x: 1 }.type_name() ~ string ~ XINI2209 no field or method `type_name` on type `P`
            E::B(1).to_string() ~ string ~ XINI2209 no field or method `to_string` on type `E`
            Field { to_string: 1 }.to_string() ~ string ~ XINI2209 no field or method `to_string` on type `Field`
            (|x: int| x).type_name() ~ string ~ XINI2209 no field or method `type_name` on type `fn(int) -> int`
            root.server.tls.to_string() ~ string ~ XINI2501 there is no key or section `server.tls.to_string`
            root.server.tls.type_name() ~ string ~ XINI2501 there is no key or section `server.tls.type_name`
            self.to_string() ~ string ~ XINI2501 there is no key or section `to_string`
            """)
    void everyValue(@NotNull final String expression, @NotNull final String newer, @NotNull final String older) {
        assertThat(verdict(NEWER, expression)).isEqualTo(newer);
        assertThat(verdict(KeyLoads.ALLOW, expression)).isEqualTo(older + " | raise the header to `#xini 1.1`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("what a type has itself is the same in both versions")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            1.to_string() ~ string
            Own { x: 1 }.to_string() ~ int
            Own { x: 1 }.type_name() ~ XINI2208 expected a method, found associated function `type_name`
            P { x: 1 }.nope() ~ XINI2209 no field or method `nope` on type `P`
            P { x: 1 }.to<int>() ~ XINI2209 no field or method `to` on type `P`
            P { x: 1 }.to_string ~ XINI2209 no field or method `to_string` on type `P`
            [1].nope() ~ XINI2209 no field or method `nope` on type `List<int>`
            root.own.to_string() ~ XINI2306 `int` is not a function
            root.server.tls.nope() ~ XINI2501 there is no key or section `server.tls.nope`
            """)
    void unchanged(@NotNull final String expression, @NotNull final String verdict) {
        assertThat(verdict(KeyLoads.ALLOW, expression)).isEqualTo(verdict);
        assertThat(verdict(NEWER, expression)).isEqualTo(verdict);
    }

    @Test
    @DisplayName("each body is checked under the version of its own file")
    void everyFileHasItsOwnVersion() {
        final String body = "#module lib\n#scripts allow\nscript {\npub fn f(xs: List<int>) -> string "
                + "{ xs.to_string() }\n}\nlist = ${ [1].to_string() }\n";
        final KeyLoads older = KeyLoads.files("root.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\n"
                + "r = ${ lib::f([1]) }\nown = ${ [1].to_string() }\n", "lib.xini", "#xini 1.1\n" + body);
        final KeyLoads newer = KeyLoads.files("root.xini", "#xini 1.1\n#scripts allow\n#include 'lib.xini'\n"
                + "r = ${ [1].to_string() }\n", "lib.xini", "#xini 1\n" + body);

        assertThat(older.verdict("r")).isEqualTo("string");
        assertThat(older.verdict("own")).startsWith("XINI2209 ");
        assertThat(older.verdict("lib.xini", "list")).isEqualTo("string");
        assertThat(newer.verdict("r")).isEqualTo("string");
        assertThat(newer.verdict("lib.xini", "list")).startsWith("XINI2209 ");
        assertThat(newer.checked()).anyMatch(line -> line.startsWith("XINI2209 "));
        assertThat(older.reportedBug()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value without a text form is reported with the call that gives one, from version 1.1 on")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            { let xs = [1]; "\\{xs}" } ~ write `xs.to_string()`
            { let o = Some([1]); "\\{o}" } ~ write `o.to_string()`
            "\\{root.server.tls}" ~ write `root.server.tls.to_string()`
            "\\{[1]}" ~ convert it with `to_string()`
            "\\{(1, 2)}" ~ convert it with `to_string()`
            { let a234567890123456789012345678901234567890123456789012345678901234 = [1]; \
            "\\{a234567890123456789012345678901234567890123456789012345678901234}" } ~ write \
            `a234567890123456789012345678901234567890123456789012345678901234.to_string()`
            { let a2345678901234567890123456789012345678901234567890123456789012345 = [1]; \
            "\\{a2345678901234567890123456789012345678901234567890123456789012345}" } ~ convert it with `to_string()`
            """)
    void notDisplayable(@NotNull final String expression, @NotNull final String help) {
        assertThat(verdict(NEWER, expression)).startsWith("XINI2316 ").endsWith("convert it first | " + help);
        assertThat(verdict(KeyLoads.ALLOW, expression)).startsWith("XINI2316 ").endsWith("; convert it first");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a declared type gets the to_string help unless its own method of that name hides the call")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            { let o = G { x: 1 }; "\\{o}" } ~ XINI2316 `G` cannot be written as text; convert it first \
            | write `o.to_string()`
            { let o = P { x: 1 }; "\\{o}" } ~ XINI2316 `P` cannot be written as text; convert it first \
            | write `o.to_string()`
            { let o = E::A; "\\{o}" } ~ XINI2316 `E` cannot be written as text; convert it first \
            | write `o.to_string()`
            { let o = Own { x: 1 }; "\\{o}" } ~ XINI2316 `Own` cannot be written as text; convert it first
            { let o = NoSelf { x: 1 }; "\\{o}" } ~ XINI2316 `NoSelf` cannot be written as text; convert it first
            { let o = Extra { x: 1 }; "\\{o}" } ~ XINI2316 `Extra` cannot be written as text; convert it first
            """)
    void helpUnlessAnOwnMethodHidesTheCall(@NotNull final String expression, @NotNull final String verdict) {
        assertThat(verdict(NEWER, expression)).isEqualTo(verdict);
    }

    @Test
    @DisplayName("a secret script gets no help that tells something about its names")
    void secretScripts() {
        final String missing = "secret r = ${ [1].to_string() }\n";
        final String shown = "secret r = ${ { let xs = [1]; \"\\{xs}\" } }\n";

        assertThat(KeyLoads.script(missing).verdict("r")).startsWith("XINI2209 ").doesNotContain("|", "1.1");
        assertThat(KeyLoads.files("root.xini", NEWER + shown).verdict("r")).startsWith("XINI2316 ")
                .doesNotContain("|", "xs");
    }

    @Test
    @DisplayName("Any is no type, but a file can declare one")
    void anyIsNoType() {
        final String items = "script {\nfn f(a: Any) -> int { 1 }\n}\nr = ${ f(1) }\n";

        assertThat(KeyLoads.files("root.xini", NEWER + items).checked()).contains("XINI2202 unknown type `Any` | "
                + "`Any` only declares what all types share; use `Value` for a value whose type is not known");
        assertThat(KeyLoads.files("root.xini", NEWER + "script {\nstruct Any { x: int }\n"
                + "fn f(a: Any) -> int { a.x }\n}\nr = ${ f(Any { x: 1 }) }\n").verdict("r")).isEqualTo("int");
    }
}
