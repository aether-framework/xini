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
 * Verifies accessors of {@link ParamView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParamViewTest {

    /**
     * Reads the parameter name and full script type.
     */
    @Test
    @DisplayName("ParamView exposes its direct name and type")
    void exposesComponents() {
        final ParamView view = ScriptViewTest.documentView("fn f(value: (int, string)) = value\n", ParamView.TYPE);

        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("value");
            assertThat(token.range().start()).isEqualTo(5);
            assertThat(token.range().end()).isEqualTo(10);
        });
        assertThat(view.type()).isInstanceOf(TupleTypeView.class);
    }

    /**
     * Returns no type when the parameter's type is an error node.
     */
    @Test
    @DisplayName("ParamView returns null for a recovered type")
    void recoversMissingType() {
        final ParamView view = ScriptViewTest.documentView("script { fn f(value:) = 1; }\n", ParamView.TYPE);

        assertThat(view.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("value");
        assertThat(view.type()).isNull();
    }
}
