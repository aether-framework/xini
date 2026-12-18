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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link EnumDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EnumDeclViewTest {

    /**
     * Reads direct metadata, variants and closing syntax.
     */
    @Test
    @DisplayName("EnumDeclView exposes a public enumeration declaration")
    void exposesComponents() {
        final EnumDeclView view = ScriptViewTest.documentView(
                "script { @allow pub enum Choice { A, B(int) } }\n", EnumDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.isPub()).isTrue();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Choice");
            assertThat(token.range().start()).isEqualTo(25);
            assertThat(token.range().end()).isEqualTo(31);
        });
        assertThat(view.variants()).extracting(variant -> variant.nameToken().text()).containsExactly("A", "B");
        assertThat(view.variants()).isUnmodifiable();
        assertThat(view.isClosed()).isTrue();
    }

    /**
     * Returns no variants when recovery could not enter a matched list.
     */
    @Test
    @DisplayName("EnumDeclView remains total over an unclosed declaration")
    void recoversMissingBody() {
        final EnumDeclView view = ScriptViewTest.documentView("script { enum E\n", EnumDeclView.TYPE);

        assertThat(view.variants()).isEmpty();
        assertThat(view.isClosed()).isFalse();
    }
}
