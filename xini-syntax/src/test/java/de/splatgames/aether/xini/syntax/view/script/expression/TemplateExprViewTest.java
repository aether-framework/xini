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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies accessors of {@link TemplateExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TemplateExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("TemplateExprView exposes its direct syntax components")
    void exposesComponents() {
        final TemplateExprView view = ScriptViewTest.view("\"a \\{name} b\"", TemplateExprView.TYPE);
        assertThat(view.partCount()).isEqualTo(3);
        assertThat(view.textAt(0)).isNotNull();
        assertThat(view.interpolationAt(1)).isNotNull();
        assertThat(view.textAt(2)).isNotNull();
        assertThat(view.isTextBlock()).isFalse();
        assertThat(view.isTerminated()).isTrue();
        assertThatThrownBy(() -> view.textAt(3)).isInstanceOf(IndexOutOfBoundsException.class);
    }
}
