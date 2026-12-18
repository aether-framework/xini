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

package de.splatgames.aether.xini.syntax.view.script.statement;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link AssignStmtView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AssignStmtViewTest {

    /**
     * Reads the place, glued compound operator and value.
     */
    @Test
    @DisplayName("AssignStmtView exposes a compound assignment")
    void exposesComponents() {
        final AssignStmtView view = ScriptViewTest.view("value >>= 1; value", AssignStmtView.TYPE);

        assertThat(view.place()).isInstanceOf(NameExprView.class);
        assertThat(view.operator()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo(">>=");
            assertThat(token.range().start()).isEqualTo(13);
            assertThat(token.range().end()).isEqualTo(16);
        });
        assertThat(view.isCompound()).isTrue();
        assertThat(view.value()).isInstanceOf(LiteralExprView.class);
    }

    /**
     * Distinguishes simple assignment and a recovered missing value.
     */
    @Test
    @DisplayName("AssignStmtView remains total over a missing value")
    void recoversMissingValue() {
        final AssignStmtView view = ScriptViewTest.view("value =; value", AssignStmtView.TYPE);

        assertThat(view.operator()).isNotNull().extracting(token -> token.text()).isEqualTo("=");
        assertThat(view.isCompound()).isFalse();
        assertThat(view.value()).isNull();
    }

    /**
     * Does not reinterpret a recovered assignment place as its value.
     */
    @Test
    @DisplayName("AssignStmtView returns null for a recovered assignment place")
    void recoversInvalidPlace() {
        final AssignStmtView view = ScriptViewTest.view("a as T = 1; a", AssignStmtView.TYPE);

        assertThat(view.place()).isNull();
        assertThat(view.operator()).isNotNull().extracting(token -> token.text()).isEqualTo("=");
        assertThat(view.value()).isInstanceOf(LiteralExprView.class);
    }
}
