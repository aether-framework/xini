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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies token-preserving canonical layout for structured script forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptFormattingTest {

    /**
     * Header that opts a file into structured script parsing under formatter defaults.
     */
    @NotNull
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Formats representative expressions, statements, items, comments and lexical boundaries twice.
     *
     * @param name descriptive row name
     * @param body source after the common allow header
     * @param expectedBody expected source after that header
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("formattingCases")
    @DisplayName("structured scripts receive stable canonical layout")
    void formatsStructuredScripts(@NotNull final String name,
                                  @NotNull final String body, @NotNull final String expectedBody) {
        final String input = ALLOW + body;
        final String expected = ALLOW + expectedBody;
        final XiniFormatter formatter = XiniFormatter.create();

        final XiniFormatResult first = format(formatter, input);
        final XiniFormatResult second = format(formatter, first.text());

        assertThat(first.status()).as(name + ": " + first.diagnostics().stream()
                        .map(diagnostic -> diagnostic.code().id()).toList())
                .isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(first.status()).isEqualTo(input.equals(expected)
                ? XiniFormatResult.Status.UNCHANGED : XiniFormatResult.Status.FORMATTED);
        assertThat(first.text()).isEqualTo(expected);
        assertThat(second.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(second.text()).isEqualTo(expected);
    }

    /**
     * Keeps scripts opaque unless both parser policy and file header select structure.
     */
    @Test
    @DisplayName("script structure policy controls eligibility without changing opaque text")
    void honorsScriptStructurePolicy() {
        final String noDirective = "#xini 1\nx = ${ a+  b }\n";
        final String denied = "#xini 1\n#scripts deny\nx = ${ a+  b }\n";
        final String text = "#xini 1\n#scripts text\nx = ${ a+  b }\n";
        final String conditionalDirective = "#xini 1\n#if A\n#scripts allow\n#endif\nx = ${ a+  b }\n";
        final XiniFormatOptions structured = XiniFormatOptions.builder()
                .parseOptions(XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED))
                .build();

        assertThat(format(XiniFormatter.create(), noDirective).text()).isEqualTo(noDirective);
        assertThat(format(XiniFormatter.create(), denied).text()).isEqualTo(denied);
        assertThat(format(XiniFormatter.create(), text).text()).isEqualTo(text);
        assertThat(format(XiniFormatter.create(), conditionalDirective).text()).isEqualTo(conditionalDirective);
        assertThat(format(XiniFormatter.create(structured), text).text())
                .isEqualTo("#xini 1\n#scripts text\nx = ${ a + b }\n");
    }

    /**
     * Uses the structure already present in the public parse overload.
     */
    @Test
    @DisplayName("parse overload keeps scripts from an opaque parse verbatim")
    void honorsStructureOfSuppliedParse() {
        final String input = ALLOW + "x = ${ a+  b }\n";
        final SourceUnit unit = unit(input);
        final XiniParse opaque = XiniLanguage.xini(XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.OPAQUE)).parse(unit);

        final XiniFormatResult result = XiniFormatter.create().format(opaque);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(result.text()).isEqualTo(input);
    }

    /**
     * Applies the configured blank-line cap inside a multi-line script group.
     */
    @Test
    @DisplayName("script blank lines obey the formatter cap")
    void honorsScriptBlankLineCap() {
        final String input = ALLOW + "x = ${\nlet a=1;\n\n\n\na\n}\n";
        final XiniFormatter none = XiniFormatter.create(XiniFormatOptions.builder().maxBlankLines(0).build());
        final XiniFormatter two = XiniFormatter.create(XiniFormatOptions.builder().maxBlankLines(2).build());

        assertThat(format(none, input).text()).isEqualTo(ALLOW + "x = ${\n    let a = 1;\n    a\n}\n");
        assertThat(format(two, input).text()).isEqualTo(ALLOW + "x = ${\n    let a = 1;\n\n\n    a\n}\n");
    }

    /**
     * Keeps an open continuation before a group in source token order.
     */
    @Test
    @DisplayName("continuation before a group never moves behind the closer")
    void preservesContinuationBeforeGroupOrder() {
        final String input = ALLOW + "script {\npub\n enum E {\n A,\n B\n}\n}\n";

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).isEqualTo(ALLOW + """
                script {
                    pub
                        enum E {
                        A,
                        B
                    }
                }
                """);
        assertThat(format(XiniFormatter.create(), result.text()).text()).isEqualTo(result.text());
    }

    /**
     * Keeps the complete section containing malformed structured script syntax.
     */
    @Test
    @DisplayName("script syntax errors retain their enclosing section")
    void keepsScriptErrorSection() {
        final String input = ALLOW + "[s]\nx = ${ a + }\ny=1\n";

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(result.text()).isEqualTo(input);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).contains("XINI7000");
    }

    /**
     * Preserves the selected physical line ending and the byte-order mark while adding script indentation.
     */
    @Test
    @DisplayName("script layout retains CRLF and BOM file conventions")
    void preservesCrLfAndBom() {
        final String input = "﻿#xini 1\r\n#scripts allow\r\nx = ${\r\n a+1\r\n}\r\n";
        final String expected = "﻿#xini 1\r\n#scripts allow\r\nx = ${\r\n    a + 1\r\n}\r\n";

        assertThat(format(XiniFormatter.create(), input).text()).isEqualTo(expected);
    }

    /**
     * Exercises deeply nested script groups within a fixed test bound.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("deeply nested script groups avoid repeated subtree scans")
    void formatsDeepScriptGroupsWithinBound() {
        final int depth = 256;
        final String input = ALLOW + "x = ${ " + "(\n".repeat(depth) + "1" + "\n)".repeat(depth) + " }\n";
        final XiniFormatOptions options = XiniFormatOptions.builder()
                .parseOptions(XiniParseOptions.defaults()
                        .withLimits(SyntaxLimits.defaults().withMaxNesting(SyntaxLimits.MAX_NESTING_CEILING))
                        .withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS))
                .build();
        final XiniFormatter formatter = XiniFormatter.create(options);

        final XiniParse parse = XiniLanguage.xini(options.parseOptions()).parse(unit(input));
        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).isEmpty();
        final XiniFormatResult first = format(formatter, input);
        final XiniFormatResult second = format(formatter, first.text());

        assertThat(first.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(second.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(second.text()).isEqualTo(first.text());
    }

    /**
     * Exercises a large flat statement body within a fixed test bound.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("large statement bodies use one precomputed line-break index")
    void formatsLargeStatementBodyWithinBound() {
        final String input = largeStatementBody(50_000);

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).startsWith(ALLOW + "x = ${\n    let x = 1;\n")
                .endsWith("    x\n}\n");
    }

    /**
     * Exercises a deep left-associative chain without repeatedly walking its red-node spine.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("long left-deep binary chains use indexed script ranges")
    void formatsLongLeftDeepBinaryChainWithinBound() {
        final String input = leftDeepBinaryChain(16_000);
        final XiniFormatter formatter = XiniFormatter.create();

        final XiniFormatResult first = format(formatter, input);
        final XiniFormatResult second = format(formatter, first.text());

        assertThat(first.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(second.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(second.text()).isEqualTo(first.text());
    }

    /**
     * Keeps a source line break inside an interpolation without adding structural group-boundary breaks around it.
     */
    @Test
    @DisplayName("interpolations retain their existing physical line count")
    void doesNotAddBreaksInsideInterpolation() {
        final String input = ALLOW + "x = ${ \"a\\{ f(1,\n2) }b\" }\n";

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).contains("\"a\\{f(1,").doesNotContain("f(\n").doesNotContain("\n    )}b\"");
        assertThat(format(XiniFormatter.create(), result.text()).text()).isEqualTo(result.text());
    }

    /**
     * Avoids structural group breaks in the outer interpolation after a nested interpolation has closed.
     */
    @Test
    @DisplayName("nested interpolations do not add group boundary breaks")
    void doesNotAddBreaksInsideNestedInterpolation() {
        final String input = ALLOW + "x = ${ \"a\\{ \"\\{ y }\" + f(\n1) }b\" }\n";

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).contains("+ f(1)}b\"");
        assertThat(format(XiniFormatter.create(), result.text()).text()).isEqualTo(result.text());
    }

    /**
     * Keeps interpolation physical lines inside a text block verbatim while their indentation semantics are unresolved.
     */
    @Test
    @DisplayName("text-block interpolation retains source indentation")
    void keepsTextBlockInterpolationVerbatim() {
        final String input = ALLOW + "x = ${ \"\"\"\n  a \\{ f(1,\n2) } b\n  \"\"\" }\n";

        final XiniFormatResult result = format(XiniFormatter.create(), input);

        assertThat(result.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).contains("  a \\{ f(1,\n2) } b\n  \"\"\"");
        assertThat(format(XiniFormatter.create(), result.text()).text()).isEqualTo(result.text());
    }

    /**
     * Formats structured nodes when trailing line comments follow direct punctuation tokens.
     */
    @Test
    @DisplayName("trailing line comments do not make structured scripts verbatim")
    void formatsStructuresWithTrailingLineComments() {
        final String function = ALLOW + "script {\nfn g(x:int)->int { // body\n    x+1\n  }\n}\n";
        final String call = ALLOW + "x = ${ f(a+1, // t\n b+2) }\n";
        final String statement = ALLOW + "x = ${\nlet a=1; // t\na\n}\n";

        assertThat(format(XiniFormatter.create(), function).text()).isEqualTo(ALLOW + """
                script {
                    fn g(x: int) -> int { // body
                        x + 1
                    }
                }
                """);
        assertThat(format(XiniFormatter.create(), call).text()).isEqualTo(ALLOW + """
                x = ${
                    f(
                        a + 1, // t
                        b + 2
                    )
                }
                """);
        assertThat(format(XiniFormatter.create(), statement).text()).isEqualTo(ALLOW + """
                x = ${
                    let a = 1; // t
                    a
                }
                """);
    }

    /**
     * Supplies literal source and output pairs derived from the language's script forms.
     *
     * @return ordered formatting rows
     */
    @NotNull
    private static Stream<Arguments> formattingCases() {
        return Stream.of(
                Arguments.of("condition and script shared kinds",
                        "#if X>1&&defined(Y)\n#endif\nx = ${ a>1&&b }\n",
                        "#if X > 1 && defined(Y)\n#endif\nx = ${ a > 1 && b }\n"),
                Arguments.of("postfix and prefix expression", "x = ${ t.0.1+1.max()- -1 }\n",
                        "x = ${ t.0.1 + 1.max() - -1 }\n"),
                Arguments.of("line function", "fn f (a:int)->int=a*2\n",
                        "fn f(a: int) -> int = a * 2\n"),
                Arguments.of("line check", "check valid = self.c>0&&f(2)==4\n",
                        "check valid = self.c > 0 && f(2) == 4\n"),
                Arguments.of("compact interpolation", "x = ${ \"a\\{ b  +  c }d\" }\n",
                        "x = ${ \"a\\{b + c}d\" }\n"),
                Arguments.of("multi-line statements", "x = ${let a=1;let b = [1,2,3];\n a+b.len() }\n",
                        "x = ${\n    let a = 1;\n    let b = [1, 2, 3];\n    a + b.len()\n}\n"),
                Arguments.of("postfix continuation", "x = ${ x\n    .map(|v| v + 1)\n    .len() }\n",
                        "x = ${\n    x\n        .map(|v| v + 1)\n        .len()\n}\n"),
                Arguments.of("range glue", "x = ${ for i in 0 .. 10 { } }\n",
                        "x = ${ for i in 0 .. 10 {} }\n"),
                Arguments.of("nested type glue", "fn f(x: List<List<int> >)=x.len()\n",
                        "fn f(x: List<List<int> >) = x.len()\n"),
                Arguments.of("prefix glue", "x = ${ - |v| v }\n", "x = ${ - |v| v }\n"),
                Arguments.of("negative prefix glue", "x = ${ - -1 }\n", "x = ${ - -1 }\n"),
                Arguments.of("binary prefix", "x = ${ a - -b }\n", "x = ${ a - -b }\n"),
                Arguments.of("numeric field glue", "x = ${ x.0 .1 }\n", "x = ${ x.0 .1 }\n"),
                Arguments.of("single symbol remains data", "x = ${  NAME  }\n", "x = ${ NAME }\n"),
                Arguments.of("joint symbol", "x = ${ os.null }\n", "x = ${ os.null }\n"),
                Arguments.of("spaced whole symbol", "x = ${ os . null }\n", "x = ${ os . null }\n"),
                Arguments.of("non-symbol chain", "x = ${ a . b + 1 }\n", "x = ${ a.b + 1 }\n"),
                Arguments.of("empty braces", "x = ${ for i in 0..10 { } }\n", "x = ${ for i in 0..10 {} }\n"),
                Arguments.of("text block token", "x = ${ f(\"\"\"\n  a\n  \"\"\") }\n",
                        "x = ${ f(\"\"\"\n  a\n  \"\"\") }\n"),
                Arguments.of("line comment", "x = ${ a /* k */ + b // e\n }\n",
                        "x = ${\n    a /* k */ + b // e\n}\n"),
                Arguments.of("dangling call comment", "x = ${ f(/* none */) }\n",
                        "x = ${ f(/* none */) }\n"),
                Arguments.of("blank-line cap", "x = ${\n  let a = 1;\n\n\n\n  a\n}\n",
                        "x = ${\n    let a = 1;\n\n    a\n}\n"),
                Arguments.of("glued shifts", "x = ${ a >= b >> c }\n", "x = ${ a >= b >> c }\n"),
                Arguments.of("shift assignment", "x = ${ let mut z = 1; z >>= 2; z }\n",
                        "x = ${ let mut z = 1; z >>= 2; z }\n"),
                Arguments.of("unit spelling", "x = ${ 1minute30sec + 5.min }\n",
                        "x = ${ 1minute30sec + 5.min }\n"),
                Arguments.of("match expression", "x = ${ match x { 1 => \"a\", _ => { \"b\" } } }\n",
                        "x = ${ match x { 1 => \"a\", _ => { \"b\" } } }\n"),
                Arguments.of("script declarations",
                        """
                        script {
                          pub fn g(x: int) -> int { if x > 1 { x } else { 0 } }
                          struct P { x: int, y: int }
                          enum E { A, B(int), C { z: int } }
                        }
                        """,
                        """
                        script {
                            pub fn g(x: int) -> int { if x > 1 { x } else { 0 } }
                            struct P { x: int, y: int }
                            enum E { A, B(int), C { z: int } }
                        }
                        """),
                Arguments.of("joint declaration groups",
                        "script { @deprecated (\"x\") extern env (\"HOME\",);"
                                + " struct S { callback: fn (int) -> int } enum E { B (int) } }\n",
                        "script { @deprecated(\"x\") extern env(\"HOME\",);"
                                + " struct S { callback: fn(int) -> int } enum E { B(int) } }\n"),
                Arguments.of("own-level call break", "check c = f(\n1)\n",
                        "check c = f(\n    1\n)\n"),
                Arguments.of("deep break does not break outer call", "x = ${ f(g(\n1\n)) }\n",
                        "x = ${\n    f(g(\n        1\n    ))\n}\n"),
                Arguments.of("closure block hugs call", "x = ${ xs.map(|v| {\n v+1\n}) }\n",
                        "x = ${\n    xs.map(|v| {\n        v + 1\n    })\n}\n"),
                Arguments.of("brace structural statements", "x = ${ { let a=1; let b=2;\n a+b } }\n",
                        "x = ${\n    {\n        let a = 1;\n        let b = 2;\n        a + b\n    }\n}\n"),
                Arguments.of("own-line comment", "x = ${\n // lead\n let a=1;\n a\n}\n",
                        "x = ${\n    // lead\n    let a = 1;\n    a\n}\n"),
                Arguments.of("dangling brace comment", "x = ${ { // only\n } }\n",
                        "x = ${\n    {\n        // only\n    }\n}\n"),
                Arguments.of("block-comment token line", "x = ${ f(/* a\n b */) }\n",
                        "x = ${ f(/* a\n b */) }\n"),
                Arguments.of("multi-line trailing block comment remains stable",
                        "x = ${\n    let a = 1; /* note\n       more */\n    a\n}\n",
                        "x = ${\n    let a = 1; /* note\n       more */\n    a\n}\n"),
                Arguments.of("own-line block comment that would lose its alignment keeps its declaration",
                        "x = ${\n  /* one\n     two */\n        a\n}\nk   =    1\n",
                        "x = ${\n  /* one\n     two */\n        a\n}\nk = 1\n"),
                Arguments.of("own-line block comment already in place lets its script be laid out",
                        "x = ${\n    /* one\n       two */\n        a\n}\n",
                        "x = ${\n    /* one\n       two */\n    a\n}\n"),
                Arguments.of("whole plain identifier symbol chain", "x = ${ a . b }\n", "x = ${ a.b }\n"),
                Arguments.of("self field chain", "check c = self . port\n", "check c = self.port\n"),
                Arguments.of("glued operator closure", "x = ${ a+|x|x }\n", "x = ${ a +| x | x }\n"),
                Arguments.of("binary closure", "x = ${ a * |x| x }\n", "x = ${ a * |x| x }\n"),
                Arguments.of("comment after binary operator", "x = ${ a + /* c */ b }\n",
                        "x = ${ a + /* c */ b }\n"),
                Arguments.of("comment after comma", "x = ${ f(a, /* c */ b) }\n",
                        "x = ${ f(a, /* c */ b) }\n"),
                Arguments.of("comment after opener", "x = ${ [1, /* c */] }\n",
                        "x = ${ [1, /* c */] }\n"),
                Arguments.of("comment in empty match brace group", "x = ${ match x { /* c */ } }\n",
                        "x = ${ match x { /* c */ } }\n"),
                Arguments.of("line comment after function keyword", "script {\n    fn // c\n    g() -> int { 1 }\n}\n",
                        "script {\n    fn // c\n    g() -> int { 1 }\n}\n"),
                Arguments.of("dangling inner brace comment", "x = ${ { /* c */ } }\n",
                        "x = ${ { /* c */ } }\n"),
                Arguments.of("dangling call brace comment", "x = ${ f({ /* c */ }) }\n",
                        "x = ${ f({ /* c */ }) }\n"),
                Arguments.of("trailing comment retains following blank line",
                        "x = ${\n    let a = 1; // first\n\n    let b = 2;\n    a + b\n}\n",
                        "x = ${\n    let a = 1; // first\n\n    let b = 2;\n    a + b\n}\n"),
                Arguments.of("trailing block comment retains following blank line",
                        "x = ${\n    let a = 1; /* first */\n\n    let b = 2;\n    a + b\n}\n",
                        "x = ${\n    let a = 1; /* first */\n\n    let b = 2;\n    a + b\n}\n"),
                Arguments.of("type argument comma", "x = ${ let m: Map<string, int> = [:]; m }\n",
                        "x = ${ let m: Map<string, int> = [:]; m }\n"));
    }

    /**
     * Builds a computed body with the requested number of flat statements.
     *
     * @param statements number of let statements
     * @return complete script file
     */
    @NotNull
    private static String largeStatementBody(final int statements) {
        final StringBuilder source = new StringBuilder(ALLOW.length() + statements * 11 + 16);
        source.append(ALLOW).append("x = ${\n");
        for (int index = 0; index < statements; index++) {
            source.append("let x=1;\n");
        }
        return source.append("x\n}\n").toString();
    }

    /**
     * Builds one left-associative expression with the requested operand count.
     *
     * @param operands number of {@code a} operands
     * @return complete script file containing the binary chain
     */
    @NotNull
    private static String leftDeepBinaryChain(final int operands) {
        final StringBuilder source = new StringBuilder(ALLOW.length() + operands * 2 + 16);
        source.append(ALLOW).append("x = ${ a");
        for (int index = 1; index < operands; index++) {
            source.append("+a");
        }
        return source.append(" }\n").toString();
    }

    /**
     * Formats one standalone XINI source.
     *
     * @param formatter configured formatter
     * @param text complete source text
     * @return format result
     */
    @NotNull
    private static XiniFormatResult format(@NotNull final XiniFormatter formatter,
                                           @NotNull final String text) {
        return formatter.format(unit(text));
    }

    /**
     * Creates the source unit used by one test invocation.
     *
     * @param text complete source text
     * @return standalone source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("script.xini", text));
    }
}
