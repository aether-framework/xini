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

package de.splatgames.aether.xini.syntax.view.script.type;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link NamedTypeView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NamedTypeViewTest {

    /**
     * Reads qualifiers, the terminal name, type arguments and optional markers.
     */
    @Test
    @DisplayName("NamedTypeView exposes a qualified parameterized optional type")
    void exposesComponents() {
        final NamedTypeView view = ScriptViewTest.documentView(
                "fn f(x: app.game::Map<string, int>? ?) = x\n", NamedTypeView.TYPE);

        assertThat(view.reference().syntax()).isSameAs(view.syntax());
        assertThat(view.qualifier()).extracting(token -> token.text()).containsExactly("app", "game");
        assertThat(view.qualifier()).extracting(token -> token.range().start()).containsExactly(8, 12);
        assertThat(view.qualifier()).isUnmodifiable();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Map");
            assertThat(token.range().start()).isEqualTo(18);
            assertThat(token.range().end()).isEqualTo(21);
        });
        assertThat(view.arguments()).hasSize(2).allSatisfy(argument ->
                assertThat(argument).isInstanceOf(NamedTypeView.class));
        assertThat(view.arguments()).isUnmodifiable();
        assertThat(view.optionalMarks()).isEqualTo(2);
    }
}
