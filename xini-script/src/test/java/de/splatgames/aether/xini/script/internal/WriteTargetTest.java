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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies what a {@code mut fn} can assign.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class WriteTargetTest {
    private static final String BASE = """
            #xini 1
            #module base
            #scripts allow
            near: int = 1
            local hidden: int = 1
            final fixed: int = 1
            read-only held: int = 1
            """;
    private static final String ROOT = """
            #xini 1
            #include 'base.xini'
            #scripts allow
            top: int = 1
            held: int = 2
            final own: int = 1
            final [sealed]
            x: int = 1
            [s.sub]
            deep: int = 1
            [s]
            k: int = 1
            list: List<int> = [1, 2]
            port: u16 = 80
            sum: int = ${ 1 }
            volatile now: int = ${ 1 }
            check ok = true
            fn f() -> int = 1
            mut fn m() { }
            """;

    /**
     * Returns what the check of a {@code mut fn} in the section {@code s} says.
     *
     * @param statements the statements of the function
     * @return the reports, or the type of the function
     */
    @NotNull
    private static String verdict(@NotNull final String statements) {
        return KeyLoads.files("root.xini", ROOT + "mut fn v() { " + statements + " }\n", "base.xini", BASE)
                .verdict("s.v");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a data key can be written by every path that reaches it")
    @CsvSource({"self.k", "super.top", "root.top", "root.s.k", "self.sub.deep", "root.s.sub.deep", "root.near",
            "root.own", "root.sealed.x"})
    void writable(@NotNull final String path) {
        for (final String statement : List.of(path + " = 2;", path + " += 2;", "(" + path + ") = 2;",
                "((" + path + ")) -= 2;")) {
            assertThat(verdict(statement)).as(statement).isEqualTo("fn()");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("anything but a whole data key gives one report that names its kind")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            self           | XINI2605 cannot write `s`: it is a section
            self.sub       | XINI2605 cannot write `s.sub`: it is a section
            root           | XINI2605 cannot write `root`: it is a section
            self.sum       | XINI2605 cannot write `s.sum`: it is a computed value
            self.now       | XINI2605 cannot write `s.now`: it is a computed value
            self.f         | XINI2605 cannot write `s.f`: it is a function
            self.m         | XINI2605 cannot write `s.m`: it is a function
            self.ok        | XINI2605 cannot write `s.ok`: it is a `check`
            self.list[0]   | XINI2605 cannot write `s.list`: it is a part of a value
            self.list.x    | XINI2605 cannot write `s.list`: it is a part of a value
            base::near     | XINI2605 cannot write `near`: it is a key named through a module
            self.get("k")  | XINI2605 cannot write `self.get(...)`: it is a value found at run time
            root.get("k")  | XINI2605 cannot write `root.get(...)`: it is a value found at run time
            root.s.get("k") | XINI2605 cannot write `root.s.get(...)`: it is a value found at run time
            self.nope      | XINI2501 there is no key or section `s.nope`
            root.held      | XINI2603 cannot write `held`: it is `read-only`
            """)
    void refused(@NotNull final String place, @NotNull final String expected) {
        for (final String statement : List.of(place + " = 2;", place + " += 2;", "(" + place + ") = 2;",
                place + " = \"text\";", "(" + place + ") *= \"text\";")) {
            assertThat(verdict(statement).lines().toList()).as(statement).singleElement().asString()
                    .startsWith(expected);
        }
    }

    @Test
    @DisplayName("a final key can only be written by its own file")
    void finalKeys() {
        assertThat(verdict("root.fixed = 2;")).isEqualTo("XINI2604 cannot write `fixed`: it is `final` in `base`");
        assertThat(KeyLoads.files("root.xini", ROOT + "mut fn v() { root.fixed = 2; }\n", "base.xini",
                BASE.replace("#module base\n", "")).verdict("s.v"))
                .isEqualTo("XINI2604 cannot write `fixed`: it is `final` in `base.xini`");
        assertThat(KeyLoads.files("root.xini", ROOT + "mut fn v() { self.get(\"k\") = 1; }\n", "base.xini", BASE)
                .verdict("s.v")).isEqualTo("XINI2605 cannot write `self.get(...)`: it is a value found at run time");
        assertThat(KeyLoads.files("root.xini", "#xini 1\n#include 'base.xini'\n",
                "base.xini", BASE + "mut fn v() { root.fixed = 2; }\n").verdict("base.xini", "v")).isEqualTo("fn()");
    }

    @Test
    @DisplayName("the local key of another file is as unknown to a write as to a read")
    void localKeys() {
        assertThat(verdict("root.hidden = 2;")).startsWith("XINI2501 ").doesNotContain("\n");
        assertThat(verdict("root.hidden = 2;").lines().findFirst())
                .isEqualTo(verdict("let a = root.hidden;").lines().findFirst());
    }

    @Test
    @DisplayName("a key whose value is a reference to a symbol is a data key")
    void symbols() {
        assertThat(KeyLoads.script("#define NAME 1\nk: int = ${NAME}\nmut fn v() { self.k = 2; }\n").verdict("v"))
                .isEqualTo("fn()");
    }

    @Test
    @DisplayName("the receiver of a method is a value, so its field is no key")
    void receivers() {
        assertThat(KeyLoads.script("""
                script {
                struct P { x: int }
                impl P { fn v(self) -> int { self.x = 2; 1 } }
                }
                x: int = 1
                """).problems()).singleElement().asString().startsWith("XINI2311 ");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a place or a value that the parser rejected gives no second report")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            self. = 1;
            self.k = ;
            self. += 1;
            self.k += ;
            self..k = 1;
            (self.) = 1;
            self[] = 1;
            """)
    void incomplete(@Nullable final String statement) {
        assertThat(KeyLoads.files("root.xini", ROOT + "mut fn v() { " + statement + " }\n", "base.xini", BASE)
                .diagnostics("root.xini", "s.v")).allSatisfy(found ->
                assertThat(found.code().id()).startsWith("XINI21"));
    }
}
