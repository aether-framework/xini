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
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link LetStmtView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LetStmtViewTest {

    /**
     * Reads mutability, pattern, type and initializer.
     */
    @Test
    @DisplayName("LetStmtView exposes a mutable typed binding")
    void exposesComponents() {
        final LetStmtView view = ScriptViewTest.view("let mut value: int = 1; value", LetStmtView.TYPE);

        assertThat(view.isMutable()).isTrue();
        assertThat(view.pattern()).isInstanceOf(BindingPatternView.class).satisfies(pattern ->
                assertThat(pattern.syntax().range().start()).isEqualTo(15));
        assertThat(view.type()).isInstanceOf(NamedTypeView.class);
        assertThat(view.value()).isInstanceOf(LiteralExprView.class);
    }

    /**
     * Returns null for a recovered missing initializer.
     */
    @Test
    @DisplayName("LetStmtView remains total over a missing initializer")
    void recoversMissingValue() {
        final LetStmtView view = ScriptViewTest.view("let value: int =; value", LetStmtView.TYPE);

        assertThat(view.isMutable()).isFalse();
        assertThat(view.pattern()).isNotNull();
        assertThat(view.type()).isNotNull();
        assertThat(view.value()).isNull();
    }
}
