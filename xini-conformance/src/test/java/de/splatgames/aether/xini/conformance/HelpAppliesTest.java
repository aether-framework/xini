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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a file loads once the help of its error is followed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class HelpAppliesTest {

    /**
     * Everything before the tested script.
     */
    private static final String BEFORE = """
            #xini 1
            #scripts allow
            script {
                struct Pt { width: int, height: int }
                impl Pt { fn square(a: int) -> Pt = Pt { width: a, height: a }; }
                enum Mode { Fast, Slow, Custom(int) }
                const LIMIT: int = 5;
                fn half(x: int) -> int = x / 2;
            }
            top: int = 1
            [server]
            slots: int = 4
            fn twice(x: int) -> int = x * 2
            """;

    /**
     * Loads a file with one script.
     *
     * @param script the script
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String script) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", BEFORE + "v = ${ " + script + " }\n"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the help names what is written instead, and the file loads with it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let count = 1; cuont             | cuont    | count
            let mut count = 1; cuont = 2; count | cuont | count
            LIMTI                            | LIMTI    | LIMIT
            hafl(2)                          | hafl     | half
            mxa(1, 2)                        | mxa      | max
            let e: int? = null; e.is_none() | null | None
            slots * 4                        | slots    | self.slots
            top + 1                          | top      | root.top
            twice(2)                         | twice    | self.twice
            self.slot                        | slot     | slots
            Pt { widht: 1, height: 2 }.width | widht    | width
            let widht = 1; Pt { height: 2, widht }.width | widht } | width: widht }
            Pt::square(1).widht              | widht    | width
            Pt::sqaure(1).width              | sqaure   | square
            5.to_strng()                     | to_strng | to_string
            Mode::Fsat == Mode::Slow         | Fsat     | Fast
            Mode::Cutsom(1) == Mode::Slow    | Cutsom   | Custom
            int::MXA                         | MXA      | MAX
            let mut counts = [1]; cuonts[0] = 2; counts.len() | cuonts | counts
            [1].map(haf).len()               | haf      | half
            let width = 1; Pt { widht, height: 3 }.width | widht | width
            """)
    void theCorrectedFileLoads(@NotNull final String script, @NotNull final String wrong,
                               @NotNull final String right) {
        final XiniLoadResult broken = load(script);
        final String offered = right.replace(" }", "");
        final int last = script.lastIndexOf(wrong);
        final String corrected = script.substring(0, last) + right + script.substring(last + wrong.length());

        // the parser has its own error for `null`
        assertThat(broken.codes()).filteredOn(code -> !code.equals("XINI2106")).hasSize(1);
        assertThat(broken.render()).contains("= help: ").contains("`" + offered + "`");
        assertThat(load(corrected).codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a broken path ends in an error and offers no name")
    @ValueSource(strings = {"::slots", "self.", "slots.", "Mode::", "Pt { : 1 }"})
    void brokenPathsOfferNothing(@NotNull final String script) {
        final XiniLoadResult result = load(script);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.codes()).doesNotContain("XINI3026");
        assertThat(result.render()).doesNotContain("did you mean");
    }

    @Test
    @DisplayName("the value of a constant is offered another constant, never the constant itself")
    void constantsAreNotTheirOwnValue() {
        final String text = "#xini 1\n#scripts allow\nscript {\n    const LIMIT: int = LIMTI;\n%s}\n";
        final XiniLoadResult alone = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.formatted("")));
        final XiniLoadResult beside = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.formatted(
                "    const LIMITS: int = 5;\n    const LIMTIS: int = 6;\n")));

        assertThat(alone.render()).contains("cannot find `LIMTI` in this scope").doesNotContain("did you mean");
        assertThat(beside.render()).contains("cannot find `LIMTI` in this scope").contains("did you mean `LIMTIS`?");
    }
}
