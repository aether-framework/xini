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

package de.splatgames.aether.xini.syntax.view.item;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies opaque script-body text and descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptBodyViewTest {

    /**
     * Verifies that exterior trivia is excluded and descriptions hide source.
     */
    @Test
    @DisplayName("script body views retain only their semantic source range")
    void exposesSourceTextWithoutLeakingItThroughDescription() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "a = ${  marker + 1  }\n"))).tree().root());
        final ComputedValueView value = (ComputedValueView) file.rootSection().entries().getFirst().value();
        final ScriptBodyView body = value.body();

        assertThat(body.sourceText()).isEqualTo("marker + 1");
        assertThat(body.isEmpty()).isFalse();
        assertThat(body.toString()).startsWith("ScriptBodyView[SCRIPT_BODY@").doesNotContain("marker");
    }
}
