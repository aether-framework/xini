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
 * Verifies accessors of {@link WhileExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WhileExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("WhileExprView exposes its direct syntax components")
    void exposesComponents() {
        final WhileExprView ordinary = ScriptViewTest.view("while true { break }", WhileExprView.TYPE);
        final WhileExprView binding = ScriptViewTest.view("while let x = value { break }", WhileExprView.TYPE);
        assertThat(ordinary.condition()).isNotNull();
        assertThat(ordinary.letCondition()).isNull();
        assertThat(binding.condition()).isNull();
        assertThat(binding.letCondition()).isNotNull();
        assertThat(binding.body()).isNotNull();
    }

    /**
     * Distinguishes a block-valued condition from the final loop body.
     */
    @Test
    @DisplayName("WhileExprView preserves both block-valued condition and body slots")
    void distinguishesBlockConditionFromBody() {
        final WhileExprView view = ScriptViewTest.view("while { true } { break }", WhileExprView.TYPE);
        final ExprView condition = view.condition();
        final BlockExprView body = view.body();

        assertThat(condition).isInstanceOf(BlockExprView.class);
        assertThat(body).isNotNull();
        assertThat(condition.syntax().range().end()).isLessThan(body.syntax().range().start());
    }
}
