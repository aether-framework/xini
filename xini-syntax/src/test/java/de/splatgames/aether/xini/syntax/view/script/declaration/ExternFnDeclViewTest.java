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
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ExternFnDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExternFnDeclViewTest {

    /**
     * Reads attributes, a function name, parameters and return type.
     */
    @Test
    @DisplayName("ExternFnDeclView exposes a typed host function")
    void exposesComponents() {
        final ExternFnDeclView view = ScriptViewTest.documentView(
                "script { @volatile extern fn host(value: int) -> string; }\n", ExternFnDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("host");
            assertThat(token.range().start()).isEqualTo(29);
            assertThat(token.range().end()).isEqualTo(33);
        });
        assertThat(view.parameters()).isNotNull().satisfies(parameters ->
                assertThat(parameters.parameters()).hasSize(1));
        assertThat(view.returnType()).isInstanceOf(NamedTypeView.class);
    }

    /**
     * Returns null for a recovered missing return type.
     */
    @Test
    @DisplayName("ExternFnDeclView remains total over an erroneous return type")
    void recoversMissingReturnType() {
        final ExternFnDeclView view = ScriptViewTest.documentView(
                "script { extern fn f() -> ; }\n", ExternFnDeclView.TYPE);

        assertThat(view.parameters()).isNotNull();
        assertThat(view.returnType()).isNull();
    }
}
