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
 * Verifies symbol-removal directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UndefDirectiveViewTest {

    @Test
    @DisplayName("undef exposes exactly one direct symbol token")
    void exposesSymbolName() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#undef NAME\n"))).tree().root());
        final UndefDirectiveView directive = (UndefDirectiveView) file.header().directives().getFirst();

        assertThat(directive.name().text()).isEqualTo("NAME");
        assertThat(directive.arguments()).extracting(token -> token.text()).containsExactly("NAME");
        assertThat(directive.isWellFormed()).isTrue();
        assertThat(directive).hasToString("UndefDirectiveView[UNDEF_DIRECTIVE@0..11]");
    }

    @Test
    @DisplayName("missing undef names remain total recovered views")
    void toleratesMissingName() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#undef\n"))).tree().root());
        final UndefDirectiveView directive = (UndefDirectiveView) file.header().directives().getFirst();

        assertThat(directive.name()).isNull();
        assertThat(directive.isWellFormed()).isFalse();
    }
}
