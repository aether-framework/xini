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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.CpuCost;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the search for the name that was meant does not walk all names for each name that fails.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(240)
class NameSearchCostTest {

    /**
     * Number of declarations and of failing names of the small load.
     */
    private static final int FEW = 250;

    /**
     * A file with many declarations and as many values that each name something that does not exist.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Mistake {
        /**
         * A path behind a type that does not exist.
         */
        UNKNOWN_OWNER("enum E%d { A }", "Mxde::A", ""),
        /**
         * A function of another file that no import brings in.
         */
        MISSING_USE("fn f%d() -> int = 1;", "helper()", ""),
        /**
         * A function that nothing declares.
         */
        UNKNOWN_NAME("fn f%d() -> int = 1;", "helpr()", ""),
        /**
         * A type that does not exist.
         */
        UNKNOWN_TYPE("struct S%d { a: int }", "{ let x: Mxde = 1; x }", ""),
        /**
         * A variant written without its enum.
         */
        UNKNOWN_VARIANT("enum E%d { A }", "Fsat", ""),
        /**
         * A module that does not exist.
         */
        UNKNOWN_MODULE("fn f%d() -> int = 1;", "app.lbi::helper()", ""),
        /**
         * A name that a module does not have.
         */
        UNKNOWN_EXPORT("fn f%d() -> int = 1;", "app.lib::helpr()", ""),
        /**
         * A name that does not exist, in the values of constants.
         */
        UNKNOWN_IN_CONSTANT("const C%d: int = Cx;", "1", "");

        /**
         * One declaration, with a place for its number.
         */
        @NotNull private final String declaration;
        /**
         * Script of one value.
         */
        @NotNull private final String value;
        /**
         * Further lines of the script block.
         */
        @NotNull private final String extra;

        /**
         * Stores the shape of the file.
         *
         * @param declaration one declaration
         * @param value script of one value
         * @param extra further lines
         */
        Mistake(@NotNull final String declaration, @NotNull final String value, @NotNull final String extra) {
            this.declaration = declaration;
            this.value = value;
            this.extra = extra;
        }

        /**
         * Writes the load.
         *
         * @param count number of declarations and of values
         * @return the files
         */
        @NotNull
        Map<String, String> files(final int count) {
            final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\n#include 'lib.xini'\n");
            text.append("script {\n").append(this.extra);
            for (int index = 0; index < count; index++) {
                text.append(String.format(this.declaration, index)).append('\n');
            }
            text.append("}\n");
            for (int index = 0; index < count; index++) {
                text.append('k').append(index).append(" = ${ ").append(this.value).append(" }\n");
            }
            return Map.of("root.xini", text.toString(), "lib.xini",
                    "#xini 1\n#scripts allow\n#module app.lib\nscript {\nfn helper() -> int = 1;\n}\n");
        }
    }

    /**
     * Creates the test.
     */
    NameSearchCostTest() {
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("eight times as many failing names cost at most twelve times as much")
    @EnumSource(Mistake.class)
    void isLinear(@NotNull final Mistake mistake) {
        final ScriptLoads.Load sample = ScriptLoads.files(mistake.files(2), "root.xini");
        assertThat(sample.evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, sample.key(),
                Accumulator.DIAGNOSTICS)).as("diagnostics of the shape").hasSizeGreaterThanOrEqualTo(2);
        CpuCost.of(() -> check(mistake, FEW));
        final long few = CpuCost.of(() -> check(mistake, FEW));
        final long all = CpuCost.of(() -> check(mistake, 8 * FEW));

        assertThat((double) all / few).as("%d ms for %d, %d ms for %d", few / 1_000_000, FEW, all / 1_000_000,
                8 * FEW).isLessThan(12.0);
    }

    /**
     * Prepares one check of a load.
     *
     * @param mistake what is wrong
     * @param count number of declarations and of values
     * @return the check
     */
    @NotNull
    private static Runnable check(@NotNull final Mistake mistake, final int count) {
        final ScriptLoads.Load load = ScriptLoads.files(mistake.files(count), "root.xini");
        return () -> load.evaluator().get(XiniScriptQueries.SCRIPT_CHECK, load.key());
    }
}
