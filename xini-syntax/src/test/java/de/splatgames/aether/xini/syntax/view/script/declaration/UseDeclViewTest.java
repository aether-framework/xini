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
 * Verifies accessors of {@link UseDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UseDeclViewTest {

    /**
     * Reads a module path, imported name and alias.
     */
    @Test
    @DisplayName("UseDeclView exposes one named import")
    void exposesComponents() {
        final UseDeclView view = ScriptViewTest.documentView(
                "script { @allow use app.base::Environment as Env; }\n", UseDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.module()).extracting(token -> token.text()).containsExactly("app", "base");
        assertThat(view.module()).extracting(token -> token.range().start()).containsExactly(20, 24);
        assertThat(view.module()).isUnmodifiable();
        assertThat(view.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("Environment");
        assertThat(view.aliasToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Env");
            assertThat(token.range().start()).isEqualTo(45);
            assertThat(token.range().end()).isEqualTo(48);
        });
    }

    /**
     * Returns null for omitted imported and alias names.
     */
    @Test
    @DisplayName("UseDeclView remains total over an incomplete import")
    void recoversMissingComponents() {
        final UseDeclView view = ScriptViewTest.documentView("script { use app::; }\n", UseDeclView.TYPE);

        assertThat(view.module()).extracting(token -> token.text()).containsExactly("app");
        assertThat(view.nameToken()).isNull();
        assertThat(view.aliasToken()).isNull();
    }
}
