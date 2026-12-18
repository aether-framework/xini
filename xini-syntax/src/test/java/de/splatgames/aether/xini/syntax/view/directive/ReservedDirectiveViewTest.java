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
 * Verifies reserved directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReservedDirectiveViewTest {

    @Test
    @DisplayName("reserved directives are always malformed and hide recovered arguments")
    void isNeverWellFormed() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#pragma private-value\n"))).tree().root());
        final ReservedDirectiveView directive = (ReservedDirectiveView) file.header().directives().getFirst();

        assertThat(directive.keyword().text()).isEqualTo("#pragma");
        assertThat(directive.arguments()).isEmpty();
        assertThat(directive.isWellFormed()).isFalse();
        assertThat(directive).hasToString("ReservedDirectiveView[RESERVED_DIRECTIVE@0..21]");
        assertThat(directive.toString()).doesNotContain("private-value");
    }
}
