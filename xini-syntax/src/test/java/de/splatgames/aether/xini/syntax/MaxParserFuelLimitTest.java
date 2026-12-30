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

package de.splatgames.aether.xini.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the inclusive parser-fuel bound and bounded malformed-condition recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxParserFuelLimitTest {

    @Test
    @DisplayName("fuel sixteen parses every unmatched condition-parenthesis depth like the default")
    void minimumFuelMatchesDefaultsForUnmatchedConditions() {
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        for (int count = 1; count <= 20; count++) {
            final String input = "#if " + "(".repeat(count) + "a";
            final XiniParse defaults = ParserSupport.parseXini(input);
            final XiniParse bounded = ParserSupport.parseXini(input, minimum);
            final String end = Integer.toString(count + 5);

            assertThat(ParserSupport.dump(bounded)).as("parentheses %s", count)
                    .isEqualTo(ParserSupport.dump(defaults));
            assertThat(ParserSupport.codes(bounded)).as("parentheses %s", count)
                    .containsExactly("XINI1712@0..3", "XINI1720@" + end + ".." + end)
                    .noneMatch(code -> code.startsWith("XINI0040@"));
            assertThat(bounded.diagnostics().get(1).message().toPlainString())
                    .isEqualTo("this condition is not valid: expected `)`");
            assertThat(bounded.tree().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("a closed conditional group keeps only the condition diagnostic")
    void closedGroupsKeepOnlyConditionFailure() {
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        for (int count = 1; count <= 20; count++) {
            final String input = "#if " + "(".repeat(count) + "a\n#endif\n";
            final XiniParse defaults = ParserSupport.parseXini(input);
            final XiniParse bounded = ParserSupport.parseXini(input, minimum);
            final String end = Integer.toString(count + 5);

            assertThat(ParserSupport.dump(bounded)).as("parentheses %s", count)
                    .isEqualTo(ParserSupport.dump(defaults));
            assertThat(ParserSupport.codes(bounded)).as("parentheses %s", count)
                    .containsExactly("XINI1720@" + end + ".." + end)
                    .noneMatch(code -> code.startsWith("XINI0040@"));
            assertThat(bounded.tree().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("balanced parentheses with an invalid condition do not exhaust fuel")
    void balancedParenthesesWithConditionErrorMatchDefaults() {
        final String input = "#if " + "(".repeat(7) + "a b" + ")".repeat(7);
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        final XiniParse defaults = ParserSupport.parseXini(input);
        final XiniParse bounded = ParserSupport.parseXini(input, minimum);

        assertThat(ParserSupport.dump(bounded)).isEqualTo(ParserSupport.dump(defaults));
        assertThat(bounded.diagnostics()).isEqualTo(defaults.diagnostics());
        assertThat(ParserSupport.codes(bounded)).containsExactly("XINI1712@0..3", "XINI1720@13..14")
                .noneMatch(code -> code.startsWith("XINI0040@"));
        assertThat(bounded.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("matched and cross-line parentheses retain deterministic diagnostics")
    void parenthesisRecoveryStaysLineBounded() {
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        for (final String input : List.of("#if (a) && ((b", "#if ((a\n)\n")) {
            final XiniParse defaults = ParserSupport.parseXini(input);
            final XiniParse bounded = ParserSupport.parseXini(input, minimum);

            assertThat(ParserSupport.dump(bounded)).as(input).isEqualTo(ParserSupport.dump(defaults));
            assertThat(bounded.diagnostics()).as(input).isEqualTo(defaults.diagnostics());
            assertThat(ParserSupport.codes(bounded)).noneMatch(code -> code.startsWith("XINI0040@"));
            assertThat(bounded.tree().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("minimum fuel completes known nested failure paths")
    void minimumFuelCompletesNestedFailurePaths() {
        final String closures = "|a| |b| |c| |d| |e| |f| |g| |h| |i| |j| |k| |l| |m| |n| |o| x";
        final String generics = "x = ${ a<b<c<d<e<f<g<h<i<j>>>>>>>> }\n";
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        for (final String input : List.of(
                "x = ${ " + closures + " }\n",
                "x = ${ " + "(".repeat(14) + "a" + ")".repeat(14) + " }\n",
                "x = ${ " + "(".repeat(15) + "a" + ")".repeat(15) + " }\n",
                "x = ${ " + "(".repeat(16) + "a" + ")".repeat(16) + " }\n",
                generics)) {
            final XiniParseOptions options = XiniParseOptions.defaults()
                    .withScriptStructure(ScriptStructure.STRUCTURED)
                    .withLimits(minimum);
            final XiniParse bounded = XiniLanguage.xini(options).parse(ParserSupport.unit(input));
            final XiniParse defaults = XiniLanguage.xini(
                            XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED))
                    .parse(ParserSupport.unit(input));

            assertThat(ParserSupport.dump(bounded)).as(input).isEqualTo(ParserSupport.dump(defaults));
            assertThat(bounded.diagnostics()).as(input).isEqualTo(defaults.diagnostics());
            assertThat(ParserSupport.codes(bounded)).noneMatch(code -> code.startsWith("XINI0040@"));
            assertThat(bounded.tree().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("matched condition parentheses continue to consume progress at minimum fuel")
    void matchedConditionParenthesesCompleteAtMinimumFuel() {
        final String input = "#if " + "(".repeat(19) + "a" + ")".repeat(19) + "\n#endif\n";
        final SyntaxLimits minimum = SyntaxLimits.defaults().withMaxParserFuel(16);
        final XiniParse parse = ParserSupport.parseXini(input, minimum);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("fuel below sixteen is rejected")
    void rejectsFuelBelowMinimum() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> SyntaxLimits.defaults().withMaxParserFuel(15));
    }
}
