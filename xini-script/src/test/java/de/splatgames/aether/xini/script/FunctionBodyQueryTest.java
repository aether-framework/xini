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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the query of one checked function body.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionBodyQueryTest {

    @Test
    @DisplayName("the query returns the checked body, parameters and signature of the named function")
    void checksTheNamedFunction() {
        final Script script = Script.of("""
                fn twice(x: int) -> int { x * 2 }
                fn other() -> string { "a" }
                """);

        final HirFunction function = script.body("twice");

        assertAll(
                () -> assertThat(function.symbol().name().text()).isEqualTo("twice"),
                () -> assertThat(function.parameters()).singleElement()
                        .satisfies(parameter -> assertThat(parameter.name()).isEqualTo("x")),
                () -> assertThat(function.body().type()).isEqualTo(CheckType.INT),
                () -> assertThat(((HirExpr.Block) function.body()).tail()).isInstanceOfSatisfying(
                        HirExpr.Binary.class,
                        binary -> assertThat(binary.operator()).isSameAs(BinaryOperator.MULTIPLY)),
                () -> assertThat(script.codes("twice")).isEmpty());
    }

    @Test
    @DisplayName("type errors of the body accumulate on the query of that function only")
    void accumulatesDiagnosticsPerFunction() {
        final Script script = Script.of("""
                fn bad() -> int { true }
                fn good() -> int { 1 }
                """);

        assertAll(
                () -> assertThat(script.body("bad")).isNotNull(),
                () -> assertThat(script.codes("bad")).containsExactly("XINI2301"),
                () -> assertThat(script.codes("good")).isEmpty());
    }

    @Test
    @DisplayName("a second read returns the memoised tree and reports nothing again")
    void memoisesTheResult() {
        final Script script = Script.of("fn bad() -> int { true }\n");

        final HirFunction first = script.body("bad");

        assertAll(
                () -> assertThat(script.body("bad")).isSameAs(first),
                () -> assertThat(script.codes("bad")).hasSize(1));
    }

    @Test
    @DisplayName("of two functions with one name the accepted declaration is checked")
    void checksTheAcceptedDeclaration() {
        final Script script = Script.of("""
                fn same() -> int { 1 }
                fn same() -> string { "a" }
                """);

        assertAll(
                () -> assertThat(script.body("same").body().type()).isEqualTo(CheckType.INT),
                () -> assertThat(script.body("same").signature().result()).isEqualTo(CheckType.INT));
    }

    @Test
    @DisplayName("a decomposed and a composed spelling of one name are the same key")
    void normalizesTheName() {
        final Script script = Script.of("fn café() -> int { 1 }\n");

        assertAll(
                () -> assertThat(new ItemRef(script.file(), "café"))
                        .isEqualTo(new ItemRef(script.file(), "café")),
                () -> assertThat(script.body("café")).isSameAs(script.body("café")));
    }

    @Test
    @DisplayName("a name that is no accepted function is an argument error")
    void rejectsOtherNames() {
        final Script script = Script.of("""
                const LIMIT: int = 1;
                struct Point { x: int }
                fn known() -> int { 1 }
                """);

        assertAll(List.of("missing", "LIMIT", "Point", "").stream().map(name -> () ->
                assertThatExceptionOfType(QueryFailedException.class).isThrownBy(() -> script.body(name))
                        .havingCause().isInstanceOf(IllegalArgumentException.class)
                        .withMessage("the file declares no accepted function of that name: " + name)));
    }

    @Test
    @DisplayName("a file whose script is not analysed has no functions")
    void rejectsFunctionsOfDeniedFiles() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts text\nscript { fn f() -> int { 1 } }\n");
        final ItemRef key = new ItemRef(new FileKey(load.key(), load.key().root()), "f");

        assertThatExceptionOfType(QueryFailedException.class)
                .isThrownBy(() -> load.evaluator().get(XiniScriptQueries.FUNCTION_BODY, key))
                .withCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an item key rejects null components")
    void rejectsNullComponents() {
        final FileKey file = Script.of("").file();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new ItemRef(null, "f")),
                () -> assertThatNullPointerException().isThrownBy(() -> new ItemRef(file, null)));
    }

    /**
     * One loaded file with an executable script block.
     *
     * @param file key of the file
     * @param evaluator evaluator of the load
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Script(@NotNull FileKey file, @NotNull QueryEvaluator evaluator) {

        /**
         * Loads one script block.
         *
         * @param items items of the script block
         * @return the loaded script
         */
        @NotNull
        static Script of(@NotNull final String items) {
            final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                    "#xini 1\n#scripts allow\n\nscript {\n" + items + "}\n");
            return new Script(new FileKey(load.key(), load.key().root()), load.evaluator());
        }

        /**
         * Reads the checked body of one function.
         *
         * @param name function name
         * @return checked function
         */
        @NotNull
        HirFunction body(@NotNull final String name) {
            return this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, new ItemRef(this.file, name));
        }

        /**
         * Lists the codes the body query itself reported, without those of the queries below it.
         *
         * @param name function name
         * @return diagnostic ids in report order
         */
        @NotNull
        List<String> codes(@NotNull final String name) {
            return this.evaluator.accumulated(XiniScriptQueries.FUNCTION_BODY, new ItemRef(this.file, name),
                    Accumulator.DIAGNOSTICS).stream().map(diagnostic -> diagnostic.code().id()).toList();
        }
    }
}
