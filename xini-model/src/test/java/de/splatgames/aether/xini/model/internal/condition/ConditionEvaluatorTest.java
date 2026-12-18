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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies total condition checking, short-circuit evaluation, and iterative depth handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionEvaluatorTest {

    @ParameterizedTest(name = "{0} selects {1}")
    @CsvSource(delimiter = '|', textBlock = """
            true | selected
            false | fallback
            !false | selected
            true && false | fallback
            'false || true' | selected
            1 == 1 | selected
            1 != 2 | selected
            1 < 2 | selected
            2 <= 2 | selected
            3 > 2 | selected
            3 >= 3 | selected
            '"a" == "a"' | selected
            '"a" != "b"' | selected
            true == false | fallback
            """)
    @DisplayName("well-typed operators produce literal branch outcomes")
    void wellTypedOperatorsSelectOneBranch(@NotNull final String condition, @NotNull final String selected) {
        final Observation observation = observe(condition, XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(observation.codes()).isEmpty(),
                () -> assertThat(observation.paths()).containsExactly(XiniPath.of(selected)),
                () -> assertThat(observation.outcomes()).containsExactly(
                        selected.equals("selected") ? ConditionResult.Outcome.TAKEN
                                : ConditionResult.Outcome.NOT_TAKEN,
                        selected.equals("selected") ? ConditionResult.Outcome.NOT_TAKEN
                                : ConditionResult.Outcome.TAKEN));
    }

    @ParameterizedTest(name = "{0} reports XINI1722")
    @CsvSource(delimiter = '|', textBlock = """
            !1 | XINI1722
            1 && true | XINI1722
            'true || "x"' | XINI1722
            '1 == "1"' | XINI1722
            '"b" > "a"' | XINI1722
            true < false | XINI1722
            """)
    @DisplayName("known incompatible operands are rejected statically")
    void incompatibleOperandsAreRejected(@NotNull final String condition, @NotNull final String code) {
        final Observation observation = observe(condition, XiniSymbols.of("Linux", "amd64", 25));

        assertAll(
                () -> assertThat(observation.codes()).containsExactly(code),
                () -> assertThat(observation.paths()).isEmpty(),
                () -> assertThat(observation.outcomes()).containsOnly(ConditionResult.Outcome.ERROR));
    }

    @ParameterizedTest(name = "{0} is not boolean")
    @CsvSource(delimiter = '|', textBlock = """
            1 | XINI1723
            '"x"' | XINI1723
            """)
    @DisplayName("a non-boolean condition uses the dedicated result-type diagnostic")
    void nonBooleanConditionsAreRejected(@NotNull final String condition, @NotNull final String code) {
        final Observation observation = observe(condition, XiniSymbols.of("Linux", "amd64", 25));

        assertThat(observation.codes()).containsExactly(code);
    }

    @Test
    @DisplayName("undefined symbols are reported only at dynamically evaluated positions")
    void undefinedSymbolsHonorShortCircuiting() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25);
        final Observation guarded = observe("defined(X) && X > 1", symbols);
        final Observation evaluated = observe("X == 1 || true", symbols);
        final Observation skipped = observe("true || X == 1", symbols);

        assertAll(
                () -> assertThat(guarded.codes()).isEmpty(),
                () -> assertThat(guarded.paths()).containsExactly(XiniPath.of("fallback")),
                () -> assertThat(evaluated.codes()).containsExactly("XINI1721"),
                () -> assertThat(evaluated.outcomes()).containsOnly(ConditionResult.Outcome.ERROR),
                () -> assertThat(skipped.codes()).isEmpty(),
                () -> assertThat(skipped.paths()).containsExactly(XiniPath.of("selected")));
    }

    @Test
    @DisplayName("signed-long boundaries distinguish the valid minimum from overflowing magnitudes")
    void signedLongBoundariesAreChecked() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25);
        final Observation minimum = observe("-9223372036854775808 < 0", symbols);
        final Observation overflow = observe("9223372036854775808 > 0", symbols);
        final Observation hexadecimal = observe("0x8000000000000000 > 0", symbols);

        assertAll(
                () -> assertThat(minimum.codes()).isEmpty(),
                () -> assertThat(minimum.paths()).containsExactly(XiniPath.of("selected")),
                () -> assertThat(overflow.codes()).containsExactly("XINI1724"),
                () -> assertThat(hexadecimal.codes()).containsExactly("XINI1724"));
    }

    @Test
    @DisplayName("two-hundred-thousand-operand logical spines do not consume the Java stack")
    void deepLogicalSpinesAreIterative() {
        runOnSmallStack(chain("true", "false", " || "), XiniPath.of("selected"));
        runOnSmallStack(chain("false", "true", " && "), XiniPath.of("fallback"));
    }

    /**
     * Runs one complete parse and evaluation on a deliberately small stack.
     *
     * @param condition deep condition source
     * @param expected selected key path
     */
    private static void runOnSmallStack(@NotNull final String condition, @NotNull final XiniPath expected) {
        ProcessorTime.within(Duration.ofSeconds(20), 262_144L, () -> {
            final Observation observation = observe(condition, XiniSymbols.of("Linux", "amd64", 25), true);
            assertThat(observation.codes()).isEmpty();
            assertThat(observation.paths()).containsExactly(expected);
        });
    }

    /**
     * Builds a left-associative logical source with exactly two hundred thousand operands.
     *
     * @param first first operand
     * @param rest every later operand
     * @param operator binary operator including spaces
     * @return bounded generated condition text
     */
    @NotNull
    private static String chain(@NotNull final String first, @NotNull final String rest,
                                @NotNull final String operator) {
        final StringBuilder result = new StringBuilder(1_800_000);
        result.append(first);
        for (int index = 1; index < 200_000; index++) {
            result.append(operator).append(rest);
        }
        return result.toString();
    }

    /**
     * Evaluates one expression through the public query graph and snapshots literal facts.
     *
     * @param condition condition source without its directive prefix
     * @param symbols host symbol table
     * @return branch outcomes, diagnostic codes, and active paths
     */
    @NotNull
    private static Observation observe(@NotNull final String condition, @NotNull final XiniSymbols symbols) {
        return observe(condition, symbols, false);
    }

    /**
     * Evaluates one expression with an optional larger generated-input allowance.
     *
     * @param condition condition source without its directive prefix
     * @param symbols host symbol table
     * @param large whether to raise the finite file-size limit for a generated depth case
     * @return branch outcomes, diagnostic codes, and active paths
     */
    @NotNull
    private static Observation observe(@NotNull final String condition, @NotNull final XiniSymbols symbols,
                                       final boolean large) {
        final String source = "#xini 1\n#if " + condition
                + "\nselected = 1\n#else\nfallback = 1\n#endif\n";
        final ModelLoads.Load load = ModelLoads.load("app.xini", source, options -> {
            final var withSymbols = options.withSymbols(symbols);
            return large ? withSymbols.withLimits(withSymbols.limits().withMaxFileBytes(4_000_000)) : withSymbols;
        });
        final FileKey file = new FileKey(load.key(), load.key().root());
        final var active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final var snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final List<String> codes = load.evaluator().accumulated(
                        XiniModelQueries.ACTIVE_ITEMS, file, Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
        return new Observation(active.conditions().stream().map(ConditionResult::outcome).toList(),
                codes, snapshot.entries().stream().map(ResolvedEntry::path).toList());
    }

    /**
     * Retains literal evaluator observations.
     *
     * @param outcomes branch outcomes
     * @param codes diagnostic identifiers
     * @param paths active snapshot paths
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Observation(@NotNull List<ConditionResult.Outcome> outcomes,
                               @NotNull List<String> codes, @NotNull List<XiniPath> paths) {
    }
}
