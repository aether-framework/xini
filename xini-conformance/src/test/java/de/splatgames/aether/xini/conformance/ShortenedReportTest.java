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
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a shortened report depends on the structure of the files only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
final class ShortenedReportTest {

    /**
     * Number of compared pairs of files.
     */
    private static final int PAIRS = 250;

    /**
     * Lines with a place {@code @} for a value and {@code %} for a word before a key.
     */
    private static final List<String> LINES = List.of("private pw = @", "@private pw = @", "privat pw = \"@\"",
            "secrte pw = @", "sekret pw = '@'", "secret pw = @\nabcdefg z = 1", "private pw =\n% hunter = abc",
            "private pw = @\n% hunter = abc", "@private pw =\n% hunter = abc", "private [db]\npw = @",
            "secret pw =\n% hunter = abc", "private pw: string = [@, 1]", "private pw = ${ \"@\" }", "private @ = 1",
            "port @", "overide private pw = @", "overide pw = @", "overide pw = \"@\"", "overide pw = [@]",
            "#if defined(X)\nprivate pw = @\n#endif", "#if defined(X)\nprivate pw =\n% hunter = abc\n#endif");

    /**
     * Values of one length.
     */
    private static final List<String> VALUES = List.of("hunter22", "secret12", "secretly", "regret01", "magret_x",
            "overide1", "finl_abc", "openopen");

    /**
     * Words of one length that are no modifier.
     */
    private static final List<String> WORDS = List.of("finl", "funl", "fnal", "opne", "oper", "abcd", "secr", "loca");

    /**
     * Lines that stand around the compared ones.
     */
    private static final List<String> OTHERS = List.of("k = 1", "overide k = 2", "fianl m = 1", "t: duration = 5",
            "msg = \"text\"", "# a note", "s = ${ 1 }", "b = \"\"\"\n    x\n    \"\"\"", "abcdefg n = 1", "q = \"open",
            "#if defined(Y)\nfianl u = 1\n#endif", "fn g() -> int = 1", "[other]");

    /**
     * Loads two files.
     *
     * @param upper lines of the file that includes the other one
     * @param lower lines of the included file
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String upper, @NotNull final String lower) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\n" + upper + "\n",
                "lib.xini", "#xini 1\n#scripts allow\n" + lower + "\n")), "app.xini"));
    }

    /**
     * Picks one element.
     *
     * @param random source of the choice
     * @param from elements to choose from
     * @return the element
     */
    @NotNull
    private static String pick(@NotNull final Random random, @NotNull final List<String> from) {
        return from.get(random.nextInt(from.size()));
    }

    /**
     * Writes a few lines around a place {@code §}.
     *
     * @param random source of the choices
     * @return the lines
     */
    @NotNull
    private static String surroundings(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        for (int count = random.nextInt(3); count > 0; count--) {
            text.append(pick(random, OTHERS)).append('\n');
        }
        text.append('§');
        for (int count = random.nextInt(3); count > 0; count--) {
            text.append('\n').append(pick(random, OTHERS));
        }
        return text.toString();
    }

    @Test
    @DisplayName("two files of the same structure give the same report")
    void theSameStructureGivesTheSameReport() {
        final Random random = new Random(20_261_223L);
        for (int pair = 0; pair < PAIRS; pair++) {
            final String line = pick(random, LINES);
            final String around = surroundings(random);
            final String other = surroundings(random).replace("§", "k = 1");
            final boolean above = random.nextBoolean();
            final String[] reports = new String[2];
            for (int side = 0; side < 2; side++) {
                final String written = line.startsWith("@")
                        ? "@" + line.substring(1).replace("@", pick(random, VALUES))
                        : line.replace("@", pick(random, VALUES));
                final String text = around.replace("§", written.replace("%", pick(random, WORDS)));
                reports[side] = (above ? load(text, other) : load(other, text)).render();
            }

            assertThat(reports[0]).as("%s in %s beside %s", line, around, other).isEqualTo(reports[1]);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a modifier is named only when every unknown word of the load is clearly a misspelled modifier")
    @ValueSource(strings = {"port 80", "private n = 1", "@private n = 1", "@note n = 1", "secret n = 1", "secrte n = 1",
            "overide a b = 1", "read-only fianl n = 1", "n = \"text", "n: = 1", "[db", "n = [1", "= 1", "n",
            "s = ${ 1 + }", "s = ${ 1", "#if defined(X)\nprivate n = 1\n#endif", "#if defined(X)\n@note n = 1\n#endif",
            "#endif", "#if defined(X)\nn = \"text\n#endif", "# a secrte", "overide secret = 1"})
    void oneUnclearWordKeepsTheGeneralHelp(@NotNull final String line) {
        for (final XiniLoadResult result : List.of(load("overide k = 2\n" + line, "k = 1"),
                load("overide k = 2", "k = 1\n" + line))) {
            assertThat(result.codes()).contains("XINI1300");
            assertThat(result.render()).contains("help: a line is `key = value`").doesNotContain("did you mean");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("lines without a mistake, and other clear misspellings, keep the question")
    @ValueSource(strings = {"n = 1", "fianl n = 1", "s = ${ 1 }", "n = \"text\"", "# a note", "fn g() -> int = 1",
            "#if defined(X)\nfianl n = 1\n#endif", "t: duration = 5"})
    void clearWordsKeepTheQuestion(@NotNull final String line) {
        for (final XiniLoadResult result : List.of(load("overide k = 2\n" + line, "k = 1"),
                load("overide k = 2", "k = 1\n" + line))) {
            assertThat(result.render()).contains("help: did you mean `override`?").doesNotContain("a line is");
        }
    }
}
