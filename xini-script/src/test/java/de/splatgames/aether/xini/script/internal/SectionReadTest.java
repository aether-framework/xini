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

import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the methods of a section and the patterns on a value whose type is known at run time only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SectionReadTest {
    private static final String KEYS = "a = 1\n[server]\nport = 8080\n[server.tls]\non = true\n[use]\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a section has the methods that list and look up keys")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            root.server.keys()                      ~ List<string>
            root.server.sections()                  ~ List<string>
            root.keys().len()                       ~ int
            self.has("a")                           ~ bool
            super.has("a")                          ~ bool
            let s = root.server; s.has("port")      ~ bool
            let s = self; s.keys()                  ~ List<string>
            root.get("a") == None                   ~ bool
            """)
    void methods(@NotNull final String body, @NotNull final String expected) {
        assertThat(KeyLoads.script(KEYS + "v = ${ " + body + " }\n").verdict("use.v")).startsWith(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a section in a local has no fields, and a wrong call of its methods is an error of the program")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            let s = root.server; s.port         ~ XINI2209
            let s = root.server; s.gone()       ~ XINI2209
            root.server.has(1)                  ~ XINI2301
            root.server.has()                   ~ XINI2305
            root.get("a").gone()                ~ XINI2209
            root.server                         ~ XINI2308
            root.get("a")                       ~ XINI2308
            match root.get("a") { Some(v) => v.gone(), _ => 0 } ~ XINI2209
            match root.get("a") { Some(v) => v.gone, _ => 0 }   ~ XINI2209
            """)
    void wrongUse(@NotNull final String body, @NotNull final String code) {
        final KeyLoads loads = KeyLoads.script(KEYS + "v = ${ " + body + " }\n");

        assertThat(loads.diagnostics("root.xini", "use.v")).singleElement()
                .satisfies(found -> assertThat(found.code().id()).isEqualTo(code));
    }

    @Test
    @DisplayName("a lookup by name is a call on the section, and the script counts as one with dynamic reads")
    void shape() {
        final KeyLoads loads = KeyLoads.script(KEYS + "v = ${ root.server.has(\"port\") }\nw = ${ root.a }\n");
        final HirExpr call = loads.check("use.v").body().body().tail();

        assertThat(call).isInstanceOfSatisfying(HirExpr.CallBuiltin.class,
                found -> assertThat(found.arguments().getFirst()).isInstanceOf(HirExpr.SectionRead.class));
        assertThat(loads.check("use.v").reads().hasDynamicReads()).isTrue();
        assertThat(loads.check("use.w").reads().hasDynamicReads()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a variant of `Value` gives its value the type that it holds")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            Value::Bool(v)          ~ bool
            Value::Int(v)           ~ long
            Value::UInt(v)          ~ u64
            Value::Float(v)         ~ double
            Value::Char(v)          ~ char
            Value::Text(v)          ~ string
            Value::Duration(v)      ~ duration
            Value::Size(v)          ~ size
            Value::Other(v)         ~ string
            Value::Int(v @ 1 ..= 9) ~ long
            """)
    void payloads(@NotNull final String pattern, @NotNull final String type) {
        assertThat(KeyLoads.script("a = 1\nv = ${ match root.get(\"a\") { Some(" + pattern
                + ") => Some(v), _ => None } }\n").verdict("v")).isEqualTo(type + "?");
    }

    @Test
    @DisplayName("a list and a map hold values again")
    void nestedValues() {
        assertThat(KeyLoads.script("""
                a = 1
                v = ${
                  match root.get("a") {
                    Some(Value::List(vs)) => match vs.first() { Some(Value::Int(n)) => n, _ => 0L },
                    Some(Value::Map(m)) => match m.get("x") { Some(Value::Int(n)) => n, _ => 1L },
                    _ => 2L
                  }
                }
                """).verdict("v")).isEqualTo("long");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a match on a `Value` has an arm for the rest, as later versions add variants")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            Value::Int(_) => 1, _ => 2 ~ int
            Value::Int(_) => 1 \
            ~ XINI2401 this `match` has no arm for `Value::Bool(_)`, `Value::UInt(_)`, `Value::Float(_)` and more
            Value::Bool(_) => 1, Value::Int(_) => 2, Value::UInt(_) => 3, Value::Float(_) => 4, Value::Char(_) => 5, \
            Value::Text(_) => 6, Value::Duration(_) => 7, Value::Size(_) => 8, Value::List(_) => 9, \
            Value::Map(_) => 10, Value::Other(_) => 11 \
            ~ XINI2409 this `match` has no arm for the variants that later versions add to `Value`; add an arm for `_`
            Value::Bool(true) => 1, Value::Bool(false) => 2, _ => 3 ~ int
            Value::Gone(_) => 1, _ => 2 ~ XINI2209
            Value::Int => 1, _ => 2 ~ XINI2208
            Value::Int(_, _) => 1, _ => 2 ~ XINI2305 `Value::Int` takes 1 argument, but gets 2
            Value::Int("x") => 1, _ => 2 ~ XINI2405
            1 => 1, _ => 2 ~ XINI2405
            """)
    void arms(@NotNull final String arms, @NotNull final String expected) {
        assertThat(KeyLoads.script("a = 1\nv = ${ match root.get(\"a\") { None => 0, Some(x) => match x { "
                + arms + " } } }\n").verdict("v")).startsWith(expected);
    }

    @Test
    @DisplayName("the file cannot declare a type with the name `Value`")
    void ownValue() {
        final KeyLoads loads = KeyLoads.script("""
                script {
                  enum Value { Gone }
                }
                v = ${ match root.get("v") { Some(Value::Gone) => 1, _ => 2 } }
                """);

        assertThat(loads.verdict("v")).contains("XINI2203 `Value` is defined more than once", "XINI2209 no ");
    }
}
