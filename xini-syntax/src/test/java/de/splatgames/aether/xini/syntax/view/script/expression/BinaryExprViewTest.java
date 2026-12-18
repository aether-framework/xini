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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link BinaryExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BinaryExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("BinaryExprView exposes its direct syntax components")
    void exposesComponents() {
        final BinaryExprView view = ScriptViewTest.view("1 + 2", BinaryExprView.TYPE);
        assertThat(view.operator()).isNotNull().extracting(token -> token.text()).isEqualTo("+");
        assertThat(view.left()).isInstanceOf(LiteralExprView.class);
        assertThat(view.right()).isInstanceOf(LiteralExprView.class);
    }

    /**
     * Reads parser-glued operators by their emitted token kinds.
     */
    @Test
    @DisplayName("BinaryExprView recognizes glued binary operators")
    void recognizesGluedOperators() {
        final BinaryExprView shift = ScriptViewTest.view("a >> b", BinaryExprView.TYPE);
        final BinaryExprView comparison = ScriptViewTest.view("a >= b", BinaryExprView.TYPE);

        assertThat(shift.operator()).isNotNull().extracting(token -> token.text()).isEqualTo(">>");
        assertThat(comparison.operator()).isNotNull().extracting(token -> token.text()).isEqualTo(">=");
    }
}
