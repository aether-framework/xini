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
 * Verifies error and warning directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MessageDirectiveViewTest {

    @Test
    @DisplayName("error and warning directives expose quoted messages without decoding")
    void exposesMessageKinds() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#error \"stop\"\n#warning 'careful'\n"))).tree().root());
        final MessageDirectiveView error = (MessageDirectiveView) file.header().directives().get(0);
        final MessageDirectiveView warning = (MessageDirectiveView) file.header().directives().get(1);

        assertThat(error.isError()).isTrue();
        assertThat(error.message().text()).isEqualTo("\"stop\"");
        assertThat(warning.isError()).isFalse();
        assertThat(warning.message().text()).isEqualTo("'careful'");
        assertThat(error).hasToString("MessageDirectiveView[ERROR_DIRECTIVE@0..13]");
    }

    @Test
    @DisplayName("unquoted message text is excluded from recovered access")
    void excludesRecoveredMessage() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#error private-message\n"))).tree().root());
        final MessageDirectiveView directive = (MessageDirectiveView) file.header().directives().getFirst();

        assertThat(directive.message()).isNull();
        assertThat(directive.isWellFormed()).isFalse();
        assertThat(directive.toString()).doesNotContain("private-message");
    }
}
