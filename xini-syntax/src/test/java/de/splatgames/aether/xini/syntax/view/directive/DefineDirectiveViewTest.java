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
 * Verifies symbol-definition directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DefineDirectiveViewTest {

    @Test
    @DisplayName("definition names and bodies preserve token order")
    void exposesNameAndBody() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#define NAME(a) 1 'two'\n"))).tree().root());
        final DefineDirectiveView directive = (DefineDirectiveView) file.header().directives().getFirst();

        assertThat(directive.name().text()).isEqualTo("NAME(a)");
        assertThat(directive.body()).extracting(token -> token.text()).containsExactly("1", "'two'");
        assertThat(directive.body()).isNotSameAs(directive.body());
        assertThat(directive.isWellFormed()).isTrue();
    }

    @Test
    @DisplayName("an empty definition body is a fresh list")
    void exposesEmptyBody() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#define A\n"))).tree().root());
        final DefineDirectiveView directive = (DefineDirectiveView) file.header().directives().getFirst();

        assertThat(directive.body()).isEmpty();
        assertThat(directive.body()).isNotSameAs(directive.body());
        assertThat(directive).hasToString("DefineDirectiveView[DEFINE_DIRECTIVE@0..9]");
    }
}
