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

package de.splatgames.aether.xini.syntax.view.condition;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies condition expression forms, operands and retained tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionExpressionViewTest {

    @Test
    @DisplayName("binary symbol and literal expressions expose their direct structure")
    void accessesExpressionForms() {
        final ConditionExpressionView binary = expression("#if xini.impl == '0.1.0'\n#endif\n");
        final ConditionExpressionView symbol = binary.operands().getFirst();
        final ConditionExpressionView literal = binary.operands().getLast();

        assertThat(binary.form()).isEqualTo(ConditionExpressionView.Form.BINARY);
        assertThat(binary.operator().text()).isEqualTo("==");
        assertThat(binary.operands()).hasSize(2);
        assertThat(symbol.form()).isEqualTo(ConditionExpressionView.Form.SYMBOL);
        assertThat(symbol.symbolName()).isEqualTo("xini.impl");
        assertThat(symbol.symbolParts()).extracting(token -> token.text()).containsExactly("xini", "impl");
        assertThat(literal.form()).isEqualTo(ConditionExpressionView.Form.LITERAL);
        assertThat(literal.literal().text()).isEqualTo("'0.1.0'");
        assertThatThrownBy(() -> binary.operands().add(symbol)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("defined and prefix forms contain one direct operand")
    void accessesUnaryForms() {
        final ConditionExpressionView prefix = expression("#if !defined(FEATURE)\n#endif\n");
        final ConditionExpressionView defined = prefix.operands().getFirst();

        assertThat(prefix.form()).isEqualTo(ConditionExpressionView.Form.PREFIX);
        assertThat(prefix.operator().text()).isEqualTo("!");
        assertThat(defined.form()).isEqualTo(ConditionExpressionView.Form.DEFINED);
        assertThat(defined.operands()).singleElement().satisfies(
                operand -> assertThat(operand.symbolName()).isEqualTo("FEATURE"));
    }

    /**
     * Parses and returns the first condition expression.
     *
     * @param source complete conditional source
     * @return first condition expression
     */
    @NotNull
    private static ConditionExpressionView expression(@NotNull final String source) {
        return ConditionalGroupViewTest.group(source).branches().getFirst().directive().condition().expression();
    }
}
