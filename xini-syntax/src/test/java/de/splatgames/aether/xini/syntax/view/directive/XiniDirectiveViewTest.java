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
 * Verifies marker directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniDirectiveViewTest {

    @Test
    @DisplayName("marker versions are direct arguments and positioned views remain distinct")
    void exposesVersionAndPositionIdentity() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#xini 1\n#xini 1\n"))).tree().root());
        final XiniDirectiveView first = (XiniDirectiveView) file.header().directives().get(0);
        final XiniDirectiveView second = (XiniDirectiveView) file.header().directives().get(1);

        assertThat(first.version().text()).isEqualTo("1");
        assertThat(first.isWellFormed()).isTrue();
        assertThat(first).hasToString("XiniDirectiveView[XINI_DIRECTIVE@0..7]");
        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }
}
