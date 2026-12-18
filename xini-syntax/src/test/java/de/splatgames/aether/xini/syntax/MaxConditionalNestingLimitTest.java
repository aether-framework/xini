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
 * Verifies the inclusive conditional-group nesting bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxConditionalNestingLimitTest {

    /**
     * Three closed nested conditional groups.
     */
    private static final String INPUT = """
            #if a
            #if a
            #if a
            x = 1
            #endif
            #endif
            #endif
            """;

    @Test
    @DisplayName("three groups complete at a bound of three")
    void threeGroupsCompleteAtThree() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxConditionalNesting(3);
        final XiniParse parse = ParserSupport.parseXini(INPUT, limits);

        assertThat(parse.diagnostics()).isEmpty();
        assertThat(parse.tree().text()).isEqualTo(INPUT);
        assertThat(parse.status()).isEqualTo(InputStatus.COMPLETE);
    }

    @Test
    @DisplayName("the third group reports the owned depth code at a bound of two")
    void thirdGroupReportsAtTwo() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxConditionalNesting(2);
        final XiniParse parse = ParserSupport.parseXini(INPUT, limits);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1713@12..15");
        assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        assertThat(parse.tree().text()).isEqualTo(INPUT);
    }
}
