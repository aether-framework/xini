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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the inclusive repeated-error bound exposed by syntax limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxRepeatedErrorsLimitTest {

    @Test
    @DisplayName("two errors at one parser position complete at the minimum bound")
    void twoErrorsCompleteAtMinimum() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxRepeatedErrors(2);
        final XiniParse parse = ParserSupport.parseXini("[a\n= x\n", limits);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0020@0..1", "XINI0024@3..4");
        assertThat(parse.tree().text()).isEqualTo("[a\n= x\n");
    }

    @Test
    @DisplayName("a repeated-error bound below two is rejected")
    void rejectsBoundBelowMinimum() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> SyntaxLimits.defaults().withMaxRepeatedErrors(1));
    }
}
