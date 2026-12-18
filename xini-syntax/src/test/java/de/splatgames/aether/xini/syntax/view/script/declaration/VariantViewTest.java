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
 * Verifies accessors of {@link VariantView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VariantViewTest {

    /**
     * Distinguishes unit, tuple and named-field variant payloads.
     */
    @Test
    @DisplayName("VariantView exposes each variant form and direct payload")
    void exposesForms() {
        final String source = "script { enum E { Unit, Pair(int, string), Named { value: bool } } }\n";
        final EnumDeclView declaration = ScriptViewTest.documentView(source, EnumDeclView.TYPE);

        assertThat(declaration.variants()).hasSize(3);
        final VariantView unit = declaration.variants().get(0);
        assertThat(unit.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Unit");
            assertThat(token.range().start()).isEqualTo(18);
            assertThat(token.range().end()).isEqualTo(22);
        });
        assertThat(unit.form()).isEqualTo(VariantView.Form.UNIT);
        assertThat(unit.elements()).isEmpty();
        assertThat(unit.fields()).isEmpty();

        final VariantView tuple = declaration.variants().get(1);
        assertThat(tuple.form()).isEqualTo(VariantView.Form.TUPLE);
        assertThat(tuple.elements()).extracting(Object::getClass)
                .containsExactly(NamedTypeView.class, NamedTypeView.class);
        assertThat(tuple.fields()).isEmpty();

        final VariantView structure = declaration.variants().get(2);
        assertThat(structure.form()).isEqualTo(VariantView.Form.STRUCT);
        assertThat(structure.elements()).isEmpty();
        assertThat(structure.fields()).singleElement().satisfies(field ->
                assertThat(field.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("value"));
    }
}
