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
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ExprStmtView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExprStmtViewTest {

    /**
     * Reads an expression and its direct semicolon terminator.
     */
    @Test
    @DisplayName("ExprStmtView exposes a terminated expression statement")
    void exposesComponents() {
        final ExprStmtView view = ScriptViewTest.view("call(); tail", ExprStmtView.TYPE);

        assertThat(view.expression()).isInstanceOf(CallExprView.class).satisfies(expression -> {
            assertThat(expression.syntax().range().start()).isEqualTo(7);
            assertThat(expression.syntax().range().end()).isEqualTo(13);
        });
        assertThat(view.hasSemicolon()).isTrue();
    }

    /**
     * Distinguishes an unterminated expression statement under recovery.
     */
    @Test
    @DisplayName("ExprStmtView reports an absent semicolon")
    void recoversMissingSemicolon() {
        final ExprStmtView view = ScriptViewTest.view("call() tail", ExprStmtView.TYPE);

        assertThat(view.expression()).isNotNull();
        assertThat(view.hasSemicolon()).isFalse();
    }
}
