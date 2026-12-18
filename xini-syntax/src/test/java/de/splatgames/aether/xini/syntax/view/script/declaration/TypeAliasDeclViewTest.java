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
 * Verifies accessors of {@link TypeAliasDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeAliasDeclViewTest {

    /**
     * Reads metadata and the complete aliased type.
     */
    @Test
    @DisplayName("TypeAliasDeclView exposes its target type")
    void exposesComponents() {
        final TypeAliasDeclView view = ScriptViewTest.documentView(
                "script { @deprecated pub type Pair = (int, string); }\n", TypeAliasDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.isPub()).isTrue();
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("Pair");
            assertThat(token.range().start()).isEqualTo(30);
            assertThat(token.range().end()).isEqualTo(34);
        });
        assertThat(view.target()).isInstanceOf(TupleTypeView.class);
    }

    /**
     * Returns no target when type recovery inserted an error child.
     */
    @Test
    @DisplayName("TypeAliasDeclView returns null for a recovered target")
    void recoversMissingTarget() {
        final TypeAliasDeclView view = ScriptViewTest.documentView("script { type T = ; }\n", TypeAliasDeclView.TYPE);

        assertThat(view.target()).isNull();
    }
}
