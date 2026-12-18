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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ConstDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConstDeclViewTest {

    /**
     * Reads metadata, type and initializer from a constant declaration.
     */
    @Test
    @DisplayName("ConstDeclView exposes a typed constant initializer")
    void exposesComponents() {
        final ConstDeclView view = ScriptViewTest.documentView(
                "script { @volatile pub const LIMIT: int = 40 + 2; }\n", ConstDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.isPub()).isTrue();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("LIMIT");
            assertThat(token.range().start()).isEqualTo(29);
            assertThat(token.range().end()).isEqualTo(34);
        });
        assertThat(view.type()).isInstanceOf(NamedTypeView.class);
        assertThat(view.value()).isInstanceOf(BinaryExprView.class);
    }

    /**
     * Returns null for a recovered missing type and initializer.
     */
    @Test
    @DisplayName("ConstDeclView remains total over missing children")
    void recoversMissingComponents() {
        final ConstDeclView view = ScriptViewTest.documentView("script { const C: = ; }\n", ConstDeclView.TYPE);

        assertThat(view.type()).isNull();
        assertThat(view.value()).isNull();
    }
}
