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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link NameExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NameExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("NameExprView exposes its direct syntax components")
    void exposesComponents() {
        final NameExprView view = ScriptViewTest.view("app.prod::root", NameExprView.TYPE);
        assertThat(view.isQualified()).isTrue();
        assertThat(view.qualifier()).extracting(token -> token.text()).containsExactly("app", "prod");
        assertThat(view.names()).extracting(token -> token.text()).containsExactly("root");
    }

    /**
     * Exposes a keyword-shaped direct symbol name without treating recovery as a missing name.
     */
    @Test
    @DisplayName("keyword-shaped symbol names remain visible")
    void exposesKeywordShapedSymbolName() {
        final NameExprView view = ScriptViewTest.view("match", NameExprView.TYPE);

        assertThat(view.syntax().containsError()).isFalse();
        assertThat(view.names()).extracting(token -> token.text()).containsExactly("match");
    }
}
