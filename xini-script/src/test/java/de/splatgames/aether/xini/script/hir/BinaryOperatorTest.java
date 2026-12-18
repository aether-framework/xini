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

package de.splatgames.aether.xini.script.hir;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the spelling and the classification of every infix operator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BinaryOperatorTest {

    @Test
    @DisplayName("every operator has its source spelling")
    void spellsEveryOperator() {
        assertThat(BinaryOperator.values()).extracting(BinaryOperator::symbol).containsExactly(
                "+", "-", "*", "/", "%", "+%", "-%", "*%", "+|", "-|", "*|", "&", "|", "^", "<<", ">>",
                "==", "!=", "<", "<=", ">", ">=", "&&", "||");
        assertThat(BinaryOperator.values()).hasSize(24);
    }

    @Test
    @DisplayName("exactly the six comparisons are comparisons")
    void classifiesComparisons() {
        assertThat(Arrays.stream(BinaryOperator.values()).filter(BinaryOperator::isComparison))
                .containsExactly(BinaryOperator.EQUAL, BinaryOperator.NOT_EQUAL, BinaryOperator.LESS,
                        BinaryOperator.LESS_EQUAL, BinaryOperator.GREATER, BinaryOperator.GREATER_EQUAL);
    }

    @Test
    @DisplayName("exactly && and || short-circuit")
    void classifiesShortCircuit() {
        assertThat(Arrays.stream(BinaryOperator.values()).filter(BinaryOperator::isShortCircuit))
                .containsExactly(BinaryOperator.AND, BinaryOperator.OR);
    }
}
