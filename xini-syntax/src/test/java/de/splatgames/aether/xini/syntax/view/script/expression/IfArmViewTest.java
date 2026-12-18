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
 * Verifies accessors of {@link IfArmView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IfArmViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("IfArmView exposes its direct syntax components")
    void exposesComponents() {
        final IfArmView view = ScriptViewTest.view("if true { 1 }", IfArmView.TYPE);
        assertThat(view.condition()).isNotNull();
        assertThat(view.letCondition()).isNull();
        assertThat(view.block()).isNotNull();
    }

    /**
     * Distinguishes a block-valued condition from the final arm body.
     */
    @Test
    @DisplayName("IfArmView preserves both block-valued condition and body slots")
    void distinguishesBlockConditionFromBody() {
        final IfArmView view = ScriptViewTest.view("if { true } { 1 }", IfArmView.TYPE);
        final ExprView condition = view.condition();
        final BlockExprView block = view.block();

        assertThat(condition).isInstanceOf(BlockExprView.class);
        assertThat(block).isNotNull();
        assertThat(condition.syntax().range().end()).isLessThan(block.syntax().range().start());
    }
}
