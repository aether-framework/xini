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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which bodies may change keys, what a constant may do and what a check has to return.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class EffectRulesTest {
    private static final String UNUSED = "XINI2801";
    private static final String KEYS = "mut fn m() { }\nk: int = 1\n";

    /**
     * Returns the codes that an item of the root file causes.
     *
     * @param loads the load
     * @param query the query that checks the item
     * @param owner type of a method, or {@code null}
     * @param name name of the item
     * @return the codes in the order of the reports
     */
    @NotNull
    private static List<String> item(@NotNull final KeyLoads loads, @NotNull final QueryDef<ItemRef, ?> query,
                                     @Nullable final String owner, @NotNull final String name) {
        return loads.load().evaluator().accumulated(query, new ItemRef(loads.file("root.xini"), owner, name),
                        Accumulator.DIAGNOSTICS).stream().filter(found -> found.code() != null)
                .map(found -> Objects.requireNonNull(found.code(), "code").id())
                .filter(code -> code.startsWith("XINI2") && !code.equals(UNUSED)).toList();
    }

    /**
     * Returns the codes that a body with some statements causes.
     *
     * @param body what the body is
     * @param statements the statements
     * @return the codes in the order of the reports
     */
    @NotNull
    private static List<String> codes(@NotNull final String body, @NotNull final String statements) {
        return switch (body) {
            case "computed" -> key("v: int = ${ " + statements + " 1 }");
            case "check" -> key("check v = { " + statements + " true }");
            case "fn" -> key("fn v() -> int { " + statements + " 1 }");
            case "mut fn" -> key("mut fn v() { " + statements + " }");
            case "item" -> item(KeyLoads.script("script {\nfn v() -> int { " + statements + " 1 }\n}\n" + KEYS),
                    XiniScriptQueries.FUNCTION_BODY, null, "v");
            case "method" -> item(KeyLoads.script("script {\nstruct P { x: int }\nimpl P { fn v(self) -> int { "
                    + statements + " 1 } }\n}\n" + KEYS), XiniScriptQueries.METHOD_BODY, "P", "v");
            case "constant" -> constant(statements + " 1", "");
            default -> throw new AssertionError(body);
        };
    }

    /**
     * Returns the codes that a key {@code v} causes.
     *
     * @param line the line of the key
     * @return the codes in the order of the reports
     */
    @NotNull
    private static List<String> key(@NotNull final String line) {
        return KeyLoads.script(KEYS + line + "\n").diagnostics("root.xini", "v").stream()
                .map(found -> Objects.requireNonNull(found.code(), "code").id())
                .filter(code -> !code.equals(UNUSED)).toList();
    }

    /**
     * Returns the codes that a constant causes.
     *
     * @param value statements and value of the constant
     * @param items further items of the file
     * @return the codes in the order of the reports
     */
    @NotNull
    private static List<String> constant(@NotNull final String value, @NotNull final String items) {
        return item(KeyLoads.script("script {\n" + items + "\nconst V: int = { " + value + " };\n}\n" + KEYS),
                XiniScriptQueries.CONSTANT_BODY, null, "V");
    }

    @ParameterizedTest(name = "{0}: {1} in a closure {2}")
    @DisplayName("a write, a call of a mut fn and its mention give one report that fits the body")
    @CsvSource(delimiter = '|', textBlock = """
            computed | write   | no  | XINI2601
            computed | call    | no  | XINI2602
            computed | mention | no  | XINI2618
            computed | write   | yes | XINI2609
            computed | call    | yes | XINI2609
            computed | mention | yes | XINI2618
            check    | write   | no  | XINI2601
            check    | call    | no  | XINI2602
            check    | mention | no  | XINI2618
            check    | write   | yes | XINI2609
            check    | call    | yes | XINI2609
            check    | mention | yes | XINI2618
            fn       | write   | no  | XINI2601
            fn       | call    | no  | XINI2602
            fn       | mention | no  | XINI2618
            fn       | write   | yes | XINI2609
            fn       | call    | yes | XINI2609
            fn       | mention | yes | XINI2618
            item     | write   | no  | XINI2601
            item     | call    | no  | XINI2602
            item     | mention | no  | XINI2618
            item     | write   | yes | XINI2609
            item     | call    | yes | XINI2609
            item     | mention | yes | XINI2618
            method   | write   | no  | XINI2601
            method   | call    | no  | XINI2602
            method   | mention | no  | XINI2618
            method   | write   | yes | XINI2609
            method   | call    | yes | XINI2609
            method   | mention | yes | XINI2618
            constant | write   | no  | XINI2317
            constant | call    | no  | XINI2317
            constant | mention | no  | XINI2317
            constant | write   | yes | XINI2317
            constant | call    | yes | XINI2317
            constant | mention | yes | XINI2317
            mut fn   | write   | no  |
            mut fn   | call    | no  |
            mut fn   | mention | no  | XINI2618
            mut fn   | write   | yes | XINI2609
            mut fn   | call    | yes | XINI2609
            mut fn   | mention | yes | XINI2618
            """)
    void places(@NotNull final String body, @NotNull final String action, @NotNull final String closure,
                @Nullable final String code) {
        final String statement = switch (action) {
            case "write" -> "root.k = 2;";
            case "call" -> "root.m();";
            case "mention" -> "let g = root.m;";
            default -> throw new AssertionError(action);
        };
        final String statements = "yes".equals(closure) ? "let c = || { " + statement + " };" : statement;

        assertThat(codes(body, statements)).isEqualTo(code == null ? List.of() : List.of(code));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the message names the body that cannot call a mut fn")
    @CsvSource(delimiter = '|', textBlock = """
            v: int = ${ self.m(); 1 }      | a computed value
            check v = { self.m(); true }   | a check
            fn v() -> int { self.m(); 1 }  | a function
            """)
    void callers(@NotNull final String line, @NotNull final String context) {
        assertThat(KeyLoads.script(KEYS + line + "\n").verdict("v"))
                .startsWith("XINI2602 `mut fn` `m` cannot be called from " + context);
    }

    @Test
    @DisplayName("the arguments of a refused call are still checked")
    void arguments() {
        assertThat(KeyLoads.script("mut fn m(a: int) { }\nv: int = ${ self.m(nope); 1 }\n")
                .diagnostics("root.xini", "v")).extracting(found -> found.code().id())
                .containsExactlyInAnyOrder("XINI2602", "XINI2201");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a constant calls nothing of the file and has no effect")
    @CsvSource(delimiter = '~', textBlock = """
            f()                                  ~ XINI2317
            let g = f; 1                         ~ XINI2317
            let g = || f(); 1                    ~ XINI2317
            [1].map(h).len()                     ~ XINI2317
            P { x: 1 }.n()                       ~ XINI2317
            P::one()                             ~ XINI2317
            let g = P::one; 1                    ~ XINI2208
            debug("a"); 1                        ~ XINI2317
            f() + f()                            ~ XINI2317,XINI2317
            [1].map(|x| x + 1).len()             ~
            let s = "a".len(); s + OTHER         ~
            P { x: 1 }.x                         ~
            """)
    void constants(@NotNull final String value, @Nullable final String codes) {
        assertThat(constant(value, """
                struct P { x: int }
                impl P {
                    fn n(self) -> int = self.x;
                    fn one() -> int = 1;
                }
                const OTHER: int = 2;
                fn f() -> int = 1;
                fn h(a: int) -> int = a;
                """)).isEqualTo(codes == null ? List.of() : List.of(codes.split(",")));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a check returns a boolean or a result without a value whose error is a text")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            true                                           |
            self.k > 0                                     |
            Ok(())                                         |
            Err("x")                                       |
            if self.k > 0 { Ok(()) } else { Err("x") }     |
            { let a = self.k; a > 1 }                      |
            { let a: Result<int, string> = Ok(1); a?; Ok(()) } |
            1                                              | XINI2318
            "a"                                            | XINI2318
            Ok(1)                                          | XINI2318
            Err(1)                                         | XINI2318
            { }                                            | XINI2318
            nope                                           | XINI2201
            """)
    void verdicts(@NotNull final String body, @Nullable final String code) {
        assertThat(key("check v = " + body)).isEqualTo(code == null ? List.of() : List.of(code));
    }

    @Test
    @DisplayName("the message of a check names the type that was found")
    void verdictText() {
        assertThat(KeyLoads.script("check v = 1\n").verdict("v"))
                .startsWith("XINI2318 a check must be `boolean` or `Result<(), string>`, found `int`");
    }
}
