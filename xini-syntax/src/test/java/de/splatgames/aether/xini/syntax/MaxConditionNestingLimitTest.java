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

import de.splatgames.aether.nodes.parse.InputStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies explicit and parser-derived condition-expression nesting bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxConditionNestingLimitTest {

    /**
     * Closed conditional group with two parenthesized condition levels.
     */
    private static final String INPUT = "#if ((a))\n#endif\n";

    @Test
    @DisplayName("two condition levels complete at a bound of two")
    void twoLevelsCompleteAtTwo() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxConditionNesting(2);
        final XiniParse parse = ParserSupport.parseXini(INPUT, limits);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.status()).isEqualTo(InputStatus.COMPLETE);
        assertThat(parse.tree().text()).isEqualTo(INPUT);
    }

    @Test
    @DisplayName("the second condition level reports at a bound of one")
    void secondLevelReportsAtOne() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxConditionNesting(1);
        final XiniParse parse = ParserSupport.parseXini(INPUT, limits);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1725@5..6");
        assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        assertThat(parse.tree().text()).isEqualTo(INPUT);
    }

    @Test
    @DisplayName("parser nesting reserves one level for condition parsing")
    void parserNestingDerivesEffectiveConditionBound() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(2).withMaxConditionNesting(8);
        final XiniParse parse = ParserSupport.parseXini(INPUT, limits);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1725@5..6");
        assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        assertThat(parse.tree().text()).isEqualTo(INPUT);
    }

    /**
     * Verifies that an unterminated condition still observes its nesting bound.
     */
    @Test
    @DisplayName("an unterminated condition reports its nesting limit")
    void unterminatedConditionReportsNestingLimit() {
        final String input = "#if " + "(".repeat(70) + "a";
        final XiniParse parse = ParserSupport.parseXini(input);

        assertThat(ParserSupport.codes(parse)).contains("XINI1725@68..69");
        assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        assertThat(parse.tree().text()).isEqualTo(input);
    }
}
