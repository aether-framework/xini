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
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link FieldDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldDeclViewTest {

    /**
     * Reads the field name and full script type.
     */
    @Test
    @DisplayName("FieldDeclView exposes its direct name and type")
    void exposesComponents() {
        final FieldDeclView view = ScriptViewTest.documentView(
                "script { struct Pair { value: (int, string) } }\n", FieldDeclView.TYPE);

        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("value");
            assertThat(token.range().start()).isEqualTo(23);
            assertThat(token.range().end()).isEqualTo(28);
        });
        assertThat(view.type()).isInstanceOf(TupleTypeView.class);
    }

    /**
     * Returns no type when field recovery inserted an error child.
     */
    @Test
    @DisplayName("FieldDeclView returns null for a recovered type")
    void recoversMissingType() {
        final FieldDeclView view = ScriptViewTest.documentView("script { struct S { value: } }\n", FieldDeclView.TYPE);

        assertThat(view.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("value");
        assertThat(view.type()).isNull();
    }
}
