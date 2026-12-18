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

package de.splatgames.aether.xini.syntax.view.entry;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies quoted and dotted modifier-argument access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierArgumentViewTest {

    @Test
    @DisplayName("open arguments preserve quoted and dotted forms")
    void exposesArgumentForms() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "open(app.core, \"local.ini\") x = 1\n"))).tree().root());
        final ModifierView modifier = file.rootSection().entries().getFirst().modifiers().getFirst();
        final ModifierArgumentView dotted = modifier.arguments().get(0);
        final ModifierArgumentView quoted = modifier.arguments().get(1);

        assertThat(modifier.hasArguments()).isTrue();
        assertThat(dotted.isQuoted()).isFalse();
        assertThat(dotted.quotedToken()).isNull();
        assertThat(dotted.nameTokens()).extracting(token -> token.text()).containsExactly("app", "core");
        assertThat(quoted.isQuoted()).isTrue();
        assertThat(quoted.quotedToken().text()).isEqualTo("\"local.ini\"");
        assertThat(quoted.nameTokens()).isEmpty();
        assertThat(dotted.toString()).startsWith("ModifierArgumentView[MODIFIER_ARGUMENT@");
    }

    @Test
    @DisplayName("argument descriptors reject entry nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "sensitive = 1\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(ModifierArgumentView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new ModifierArgumentView(entry.syntax()))
                .withMessageNotContaining("sensitive");
    }
}
