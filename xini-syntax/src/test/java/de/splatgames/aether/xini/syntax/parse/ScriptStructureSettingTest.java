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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Verifies public script-structure selection and conditional header decisions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptStructureSettingTest {

    /**
     * Keeps bodies token-only and suppresses script parser diagnostics under the default setting.
     */
    @Test
    @DisplayName("opaque mode preserves script bodies without parsing them")
    void opaqueModeIsInert() {
        final Parsed parsed = parse("script { trait X { } }\nx = ${ null + 1 }\n", ScriptStructure.OPAQUE);

        assertThat(parsed.dump()).doesNotContain("FN_DECL@", "NAME_EXPR@", "ERROR@");
        assertThat(parsed.codes()).noneMatch(code -> code.startsWith("XINI21"));
    }

    /**
     * Structures section heads, item blocks and computed values only when explicitly selected.
     */
    @Test
    @DisplayName("structured mode parses every script body without executing it")
    void structuredModeParsesBodies() {
        final String text = """
                fn f(x: int) -> int = x
                check ok = true
                script { fn g() = 1; }
                x = ${ let y = 1; y }
                """;
        final Parsed parsed = parse(text, ScriptStructure.STRUCTURED);

        assertThat(parsed.codes()).isEmpty();
        assertThat(parsed.dump()).contains("PARAM_LIST@", "FN_DECL@", "LET_STMT@");
        assertThat(parsed.dump().split("SCRIPT_BODY@", -1)).hasSize(5);
    }

    /**
     * Keeps unmatched expression openers after rejected reference prefixes inside parse recovery.
     */
    @Test
    @DisplayName("unmatched reference-prefixed openers remain diagnostics")
    void unmatchedReferencePrefixedOpenersDoNotThrow() {
        final List<String> structured = List.of(
                "x = ${ &( }\n",
                "x = ${ *[ }\n",
                "fn f() = *[\nk = 1\n");
        for (final String text : structured) {
            assertThatCode(() -> parse(text, ScriptStructure.STRUCTURED)).as(text).doesNotThrowAnyException();
        }
        final String headerControlled = "#xini 1\n#scripts allow\nx = ${ &( }\n";
        assertThatCode(() -> parse(headerControlled, ScriptStructure.WHEN_HEADER_ALLOWS))
                .as(headerControlled)
                .doesNotThrowAnyException();
    }

    /**
     * Requires whole-body symbol scans to contribute their own bounded cancellation polls.
     */
    @Test
    @DisplayName("symbol body scans poll cancellation independently")
    void symbolBodyScansPollCancellation() {
        final String suffix = ".a".repeat(2_048);
        final int symbolPolls = cancellationPolls("x = ${ null" + suffix + " }\n");

        assertThat(symbolPolls).isGreaterThanOrEqualTo(39);
    }

    /**
     * Grants structure only to the first valid direct allow request before any decisive header obstacle.
     */
    @Test
    @DisplayName("header-controlled mode follows the direct first scripts request")
    void headerRequestDecidesOnce() {
        final String body = "script { fn f() = 1; }\n";
        final List<String> structured = List.of(
                "#xini 1\n#scripts allow\n" + body,
                "#scripts allow\n" + body,
                "#xini 1\n#define A\n#scripts allow\n" + body,
                "#xini 2\n#scripts allow\n" + body);
        for (final String text : structured) {
            assertThat(parse(text, ScriptStructure.WHEN_HEADER_ALLOWS).dump()).as(text).contains("FN_DECL@");
        }

        final List<String> opaque = List.of(
                body,
                "#xini 1\n#scripts deny\n" + body,
                "#xini 1\n#scripts text\n" + body,
                "#xini 1\n#scripts allow extra\n#scripts allow\n" + body,
                "#xini 1\n#scripts \"allow\"\n" + body,
                "#xini 1\n#if A\n#scripts allow\n#endif\n" + body,
                "#xini 1\n#if A\n#endif\n#scripts allow\n" + body,
                "#xini 1\n#scripts deny\n#scripts allow\n" + body,
                "#xini 1\nk = 1\n#scripts allow\n" + body);
        for (final String text : opaque) {
            assertThat(parse(text, ScriptStructure.WHEN_HEADER_ALLOWS).dump()).as(text).doesNotContain("FN_DECL@");
        }
    }

    /**
     * Counts cancellation checks performed while parsing one structured body.
     *
     * @param text complete XINI source
     * @return cancellation checks observed by the caller token
     */
    private static int cancellationPolls(@NotNull final String text) {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("structure-cancellation.xini", text));
        final XiniParse parsed = XiniLanguage.xini(options).parse(unit, cancellation);
        assertThat(parsed.tree().text()).isEqualTo(text);
        return polls.get();
    }

    /**
     * Parses one source through a public language instance and renders stable observations.
     *
     * @param text complete XINI source
     * @param structure requested script structure
     * @return tree dump and diagnostic identifiers
     */
    @NotNull
    private static Parsed parse(@NotNull final String text, @NotNull final ScriptStructure structure) {
        final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(structure);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("structure.xini", text));
        final XiniParse parse = XiniLanguage.xini(options).parse(unit);
        final List<String> codes = parse.diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();
        return new Parsed(SyntaxDump.indented(parse.tree().root()), codes);
    }

    /**
     * Carries structure-test observations.
     *
     * @param dump indented lossless tree
     * @param codes diagnostic identifiers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Parsed(@NotNull String dump, @NotNull List<String> codes) {
    }
}
