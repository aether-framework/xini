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
 * Verifies accessors of {@link FnDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FnDeclViewTest {

    /**
     * Reads attributes, visibility, head types and an expression body.
     */
    @Test
    @DisplayName("FnDeclView exposes an equals-bodied declaration")
    void exposesExpressionDeclaration() {
        final FnDeclView view = ScriptViewTest.documentView(
                "script { @volatile pub fn double(x: int) -> int = x * 2; }\n", FnDeclView.TYPE);

        assertThat(view.attributes()).singleElement().satisfies(attribute ->
                assertThat(attribute.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("volatile"));
        assertThat(view.isPub()).isTrue();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("double");
            assertThat(token.range().start()).isEqualTo(26);
            assertThat(token.range().end()).isEqualTo(32);
        });
        assertThat(view.parameters()).isNotNull();
        assertThat(view.returnType()).isInstanceOf(NamedTypeView.class);
        assertThat(view.expression()).isInstanceOf(BinaryExprView.class);
        assertThat(view.block()).isNull();
    }

    /**
     * Distinguishes a block body from an equals-introduced expression body.
     */
    @Test
    @DisplayName("FnDeclView exposes a block-bodied declaration")
    void exposesBlockDeclaration() {
        final FnDeclView view = ScriptViewTest.documentView("script { fn f() { 1 } }\n", FnDeclView.TYPE);

        assertThat(view.isPub()).isFalse();
        assertThat(view.returnType()).isNull();
        assertThat(view.block()).isNotNull();
        assertThat(view.expression()).isNull();
    }
}
