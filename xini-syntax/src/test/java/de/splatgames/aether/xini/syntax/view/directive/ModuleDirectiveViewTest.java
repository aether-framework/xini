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

package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies module directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleDirectiveViewTest {

    @Test
    @DisplayName("module names retain their source spelling")
    void exposesModuleName() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#module app.base\n"))).tree().root());
        final ModuleDirectiveView directive = (ModuleDirectiveView) file.header().directives().getFirst();

        assertThat(directive.name().text()).isEqualTo("app.base");
        assertThat(directive.arguments()).extracting(token -> token.text()).containsExactly("app.base");
        assertThat(directive.isWellFormed()).isTrue();
        assertThat(directive).hasToString("ModuleDirectiveView[MODULE_DIRECTIVE@0..16]");
    }
}
