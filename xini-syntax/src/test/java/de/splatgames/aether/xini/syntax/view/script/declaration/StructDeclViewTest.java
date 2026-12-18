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
 * Verifies accessors of {@link StructDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructDeclViewTest {

    /**
     * Reads direct metadata, fields and closing syntax.
     */
    @Test
    @DisplayName("StructDeclView exposes a public named-field declaration")
    void exposesComponents() {
        final StructDeclView view = ScriptViewTest.documentView(
                "script { @deprecated pub struct Pair { left: int, right: string } }\n", StructDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.isPub()).isTrue();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Pair");
            assertThat(token.range().start()).isEqualTo(32);
            assertThat(token.range().end()).isEqualTo(36);
        });
        assertThat(view.fields()).extracting(field -> field.nameToken().text()).containsExactly("left", "right");
        assertThat(view.fields()).isUnmodifiable();
        assertThat(view.isClosed()).isTrue();
    }

    /**
     * Returns no fields when recovery could not enter a matched field list.
     */
    @Test
    @DisplayName("StructDeclView remains total over an unclosed declaration")
    void recoversMissingBody() {
        final StructDeclView view = ScriptViewTest.documentView("script { struct S\n", StructDeclView.TYPE);

        assertThat(view.fields()).isEmpty();
        assertThat(view.isClosed()).isFalse();
    }
}
