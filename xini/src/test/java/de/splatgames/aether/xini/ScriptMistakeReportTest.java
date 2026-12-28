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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that one script mistake is reported once, in its own words.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ScriptMistakeReportTest {

    /**
     * Creates the test.
     */
    ScriptMistakeReportTest() {
    }

    @Test
    @DisplayName("the parameters of a refused generic list are not reported as unknown types")
    void refusedGenerics() {
        assertThat(codes("script { fn first<T, U>(x: T, y: U) -> T = x; }\n")).containsExactly("XINI2108");
    }

    @Test
    @DisplayName("turbofish type arguments are one mistake with their own words")
    void turbofish() {
        final XiniLoadResult result = load("a = ${ let x = 1; x.to::<int>() }\n");
        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI2106");
        assertThat(result.render()).contains("::<", "write `.to<...>(...)`, without `::`");
    }

    @Test
    @DisplayName("a method turbofish without a call is answered once")
    void turbofishWithoutCall() {
        assertThat(codes("a = ${ let x = 1.5; x.to::<int> }\n")).containsExactly("XINI2106");
    }

    @Test
    @DisplayName("a value nested too deeply is not also reported as unclear")
    void tooDeepOnce() {
        assertThat(codes("c = ${ " + "[".repeat(300) + "]".repeat(300) + ".len() }\n"))
                .containsExactly("XINI2118");
    }

    @Test
    @DisplayName("an unclear type beside a part that did not parse is still reported")
    void unclearBesideASyntaxError() {
        assertThat(codes("a = ${ let q = (1 +); let e = []; e.len() }\n"))
                .contains("XINI2100", "XINI2304");
    }

    @Test
    @DisplayName("a type outside a bound is named in words, not as code")
    void boundInWords() {
        assertThat(load("m = ${ min([1], [2]) }\n").render())
                .contains("expected a type with an order, but this is `List<int>`");
    }

    /**
     * Loads a script file.
     *
     * @param body text after the header
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String body) {
        return Xini.loader().scripts(ScriptMode.ALLOW)
                .tryLoad(XiniSource.text("k.xini", "#xini 1\n#scripts allow\n" + body));
    }

    /**
     * Loads a script file and returns the codes of its diagnostics.
     *
     * @param body text after the header
     * @return the codes in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final String body) {
        return load(body).diagnostics().stream().map(XiniDiagnostic::code).toList();
    }
}
