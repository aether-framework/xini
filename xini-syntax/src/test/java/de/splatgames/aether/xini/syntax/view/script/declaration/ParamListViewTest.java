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
 * Verifies accessors of {@link ParamListView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParamListViewTest {

    /**
     * Reads a receiver, named parameters and the closing delimiter.
     */
    @Test
    @DisplayName("ParamListView exposes receiver and named parameters")
    void exposesComponents() {
        final ParamListView view = ScriptViewTest.documentView(
                "script { impl S { fn get(self, x: int) = x; } }\n", ParamListView.TYPE);

        assertThat(view.selfToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("self");
            assertThat(token.range().start()).isEqualTo(25);
            assertThat(token.range().end()).isEqualTo(29);
        });
        assertThat(view.parameters()).singleElement().satisfies(parameter ->
                assertThat(parameter.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("x"));
        assertThat(view.parameters()).isUnmodifiable();
        assertThat(view.isClosed()).isTrue();
    }

    /**
     * Returns only components retained from a malformed parameter list.
     */
    @Test
    @DisplayName("ParamListView skips malformed parameter recovery nodes")
    void recoversMissingComponents() {
        final ParamListView view = ScriptViewTest.documentView("script { fn f(,) = 1; }\n", ParamListView.TYPE);

        assertThat(view.selfToken()).isNull();
        assertThat(view.parameters()).isEmpty();
        assertThat(view.isClosed()).isTrue();
    }
}
