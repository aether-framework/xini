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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies blocks, bindings, conditionals and short-circuit operators of compiled code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpressionsTest {

    @ParameterizedTest(name = "{1}")
    @DisplayName("a short-circuit operator evaluates its right side only if it decides")
    @CsvSource(delimiter = '~', textBlock = """
            false ~ false && 1 / z == 1
            XINI3002 ~ true && 1 / z == 1
            true ~ true || 1 / z == 1
            XINI3002 ~ false || 1 / z == 1
            true ~ true && true
            false ~ true && false
            true ~ false || true
            false ~ false || false
            """)
    void shortCircuits(@NotNull final String expected, @NotNull final String expression) {
        assertThat(CompileSupport.run("boolean", "let z = 0; " + expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("blocks, bindings and assignments keep the value of their own binding")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ 3 ~ let a = 1; let a = a + 2; a
            int ~ 1 ~ let a = 1; { let a = 5; a; } a
            int ~ 6 ~ let a = 1; let b = { let a = 5; a }; a + b
            string ~ x ~ let a = 1; let a = "x"; a
            int ~ 7 ~ let mut a = 1; a = a + 6; a
            int ~ 8 ~ let mut a = 2; a *= 4; a
            int ~ 5 ~ let mut a = 1; { a = 5; } a
            boolean ~ false ~ let mut a = true; a = !a; a
            double ~ 2.5 ~ let mut a = 1.0; a += 1.5; a
            string ~ xy ~ let mut a = "x"; a += "y"; a
            int ~ 2 ~ let _ = 1; 2
            int ~ XINI3002 ~ let z = 0; let _ = 1 / z; 2
            int ~ XINI3002 ~ let z = 0; 1 / z; 2
            boolean ~ true ~ let u = { let a = 1; }; u == ()
            () ~ () ~ let a = 1;
            () ~ () ~ ()
            int ~ 9 ~ { { 9 } }
            """)
    void runsBlocks(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(CompileSupport.run(type, body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}: {2}")
    @DisplayName("an if runs the first branch whose condition holds and evaluates no condition after it")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ 10 ~ if n == 1 { 10 } else if 1 / z == 1 { 20 } else { 30 }
            int ~ 20 ~ if n == 2 { 10 } else if n == 1 { 20 } else if 1 / z == 1 { 30 } else { 40 }
            int ~ 40 ~ if n == 2 { 10 } else if n == 3 { 20 } else if n == 4 { 30 } else { 40 }
            int ~ 11 ~ 1 + if n == 1 { 10 } else { 20 }
            int ~ 21 ~ 1 + if n == 2 { 10 } else { 20 }
            double ~ 2.0 ~ 0.5 + if n == 1 { 1.5 } else { 2.5 }
            boolean ~ true ~ true && if n == 1 { true } else { false }
            string ~ ab ~ "a" + if n == 1 { "b" } else { "c" }
            int ~ 5 ~ let mut r = 0; if n == 1 { r = 5; } r
            int ~ 0 ~ let mut r = 0; if n == 2 { r = 5; } r
            int ~ 6 ~ let mut r = 0; if n == 2 { r = 5; } else { r = 6; } r
            int ~ 7 ~ let mut r = 0; if n == 2 { r = 5; } else if n == 1 { r = 7; } r
            boolean ~ true ~ let u = if n == 2 { }; u == ()
            """)
    void runsConditionals(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(CompileSupport.run(type, "let n = 1; let z = 0; " + body)).isEqualTo(expected);
    }

    @Test
    @DisplayName("two hundred else-if branches run without nesting")
    void runsLongChains() {
        final StringBuilder body = new StringBuilder("let n = 199; ");
        for (int index = 0; index < 200; index++) {
            body.append("if n == ").append(index).append(" { ").append(index * 2).append(" } else ");
        }

        assertThat(CompileSupport.run("int", body + "{ -1 }")).isEqualTo("398");
    }

    @Test
    @DisplayName("a constant takes the value the compile source supplies")
    void readsConstants() {
        final CompileSupport.Checked checked = CompileSupport.check("const LIMIT: int = 5;", "int", "LIMIT * LIMIT");

        assertThat(CompileSupport.show(ClosureBackend
                .create(CompileSupport.source(Map.of("LIMIT", XiniValue.of(6))))
                .compileBody(checked.body(), "server.port", false, false)
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT))).isEqualTo("36");
    }

    @Test
    @DisplayName("values without a literal pass through slots, branches and the result")
    void carriesEveryScalar() {
        assertThat(passed(XiniValue.ofChar(0x1F600), CheckType.CHAR)).isEqualTo("\uD83D\uDE00");
        assertThat(passed(XiniValue.of(Duration.ofMillis(1500)), CheckType.DURATION)).isEqualTo("PT1.5S");
        assertThat(passed(XiniValue.ofSize(4096L), CheckType.SIZE)).isEqualTo("4096");
        assertThat(passed(XiniValue.of(0.1f), CheckType.FLOAT))
                .isEqualTo(CompileSupport.show(XiniValue.of(0.1f)));
    }

    /**
     * Sends a value through a binding and a value block.
     *
     * @param value value
     * @param type its type
     * @return the shown result
     */
    @NotNull
    private static String passed(@NotNull final XiniValue value, @NotNull final CheckType type) {
        final LocalId local = new LocalId(0, "v");
        final HirExpr read = new HirExpr.Local(local, type, CompileSupport.SPAN);
        final CheckedBody body = CompileSupport.body(List.of(
                new HirStmt.Let(local, false, new HirExpr.Literal(value, type, CompileSupport.SPAN),
                        CompileSupport.SPAN)),
                new HirExpr.Block(List.of(), read, type, CompileSupport.SPAN), type);
        return CompileSupport.outcome(body);
    }
}
