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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies strings with interpolations: decoding, layout and displayable types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerTemplateTest {
    private static final String DECLARATIONS = "struct Point { x: int }";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("text parts are decoded and interpolations keep their types")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            n: int ~ string ~ "a\\{n}b" ~ `string:a, n, string:b`
            n: int ~ string ~ "\\{n}\\{n}" ~ `n, n`
            n: int ~ string ~ "\\{1}\\t\\{n}" ~ `int:1, string:\t, n`
            n: int ~ string ~ "x\\{"y\\{n}"}z" ~ `string:x, `string:y, n`, string:z`
            n: int ~ string ~ "\\uE000\\{n}b" ~ `string:\uE000, n, string:b`
            a: int? ~ string ~ "\\{a ?? 0}" ~ `(a ?? int:0)`
            """)
    void typesTemplates(@NotNull final String parameters, @NotNull final String type, @NotNull final String value,
                        @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, "int", "let v = " + value + "; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
        assertThat(CheckSupport.data(CheckSupport.letValue(outcome, 0))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("only scalars are displayable")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            xs: List<int> ~ let v = "\\{xs}"; 0 ~ 13 ~ XINI2316 \
            ~ `List<int>` cannot be written as text; convert it first
            a: int? ~ let v = "\\{a}"; 0 ~ 13 ~ XINI2316 ~ `int?` cannot be written as text; convert it first
            p: Point ~ let v = "\\{p}"; 0 ~ 13 ~ XINI2316 ~ `Point` cannot be written as text; convert it first
            @@ ~ let v = "\\{()}"; 0 ~ 13 ~ XINI2316 ~ `()` cannot be written as text; convert it first
            @@ ~ let v = "\\{nope}"; 0 ~ 13 ~ XINI2201 ~ `nope` is not defined
            n: int ~ let v = "\\{n} \\q"; 0 ~ 16 ~ XINI1001 ~ unknown escape sequence
            """)
    void reportsMistakes(@NotNull final String parameters, @NotNull final String body, final int column,
                         @NotNull final String code, @NotNull final String message) {
        final CheckSupport.Outcome outcome = check(parameters, "int", body);

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).isEqualTo(message);
        assertThat(outcome.first(code).column()).isEqualTo(column);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("every scalar, and an operand that never yields, is accepted")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            b: boolean, i: i8, u: u64, f: float, d: double, c: char, s: string ~ \
            let v = "\\{b}\\{i}\\{u}\\{f}\\{d}\\{c}\\{s}"; 0
            d: duration, z: size, t: datetime ~ let v = "\\{d}\\{z}\\{t}"; 0
            @@ ~ let v = "\\{return 1}"; 0
            """)
    void displaysScalars(@NotNull final String parameters, @NotNull final String body) {
        assertThat(check(parameters, "int", body).errors()).isEmpty();
    }

    @Test
    @DisplayName("the layout of a text block is taken from the whole template")
    void keepsTextBlockLayout() {
        final CheckSupport.Outcome outcome = check("n: int", "int",
                "let v = \"\"\"\n      a \\{n}\n        b\n      \\{n} c\n      \"\"\"; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.letValue(outcome, 0)))
                .isEqualTo("`string:a , n, string:\n  b\n, n, string: c\n`");
    }
}
