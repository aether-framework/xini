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
 * Verifies script-policy directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptsDirectiveViewTest {

    @Test
    @DisplayName("accepted script modes remain source tokens")
    void exposesAcceptedMode() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#scripts allow\n"))).tree().root());
        final ScriptsDirectiveView directive = (ScriptsDirectiveView) file.header().directives().getFirst();

        assertThat(directive.mode().text()).isEqualTo("allow");
        assertThat(directive.isWellFormed()).isTrue();
        assertThat(directive).hasToString("ScriptsDirectiveView[SCRIPTS_DIRECTIVE@0..14]");
    }

    @Test
    @DisplayName("unknown modes are excluded from direct-token access")
    void excludesUnknownMode() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#scripts private-mode\n"))).tree().root());
        final ScriptsDirectiveView directive = (ScriptsDirectiveView) file.header().directives().getFirst();

        assertThat(directive.mode()).isNull();
        assertThat(directive.arguments()).isEmpty();
        assertThat(directive.isWellFormed()).isFalse();
        assertThat(directive.toString()).doesNotContain("private-mode");
    }
}
