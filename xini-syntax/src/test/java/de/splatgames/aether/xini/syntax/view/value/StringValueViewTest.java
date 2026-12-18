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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies all four undecoded string-value forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StringValueViewTest {

    @Test
    @DisplayName("every quoted token form maps to its stable form constant")
    void exposesStringForms() {
        final String text = "a = \"x\"\nb = 'y'\nc = \"\"\"\nz\n\"\"\"\nd = '''\nw\n'''\n";
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
        final StringValueView string = value(file, 0);
        final StringValueView raw = value(file, 1);
        final StringValueView block = value(file, 2);
        final StringValueView rawBlock = value(file, 3);

        assertThat(StringValueView.Form.values()).containsExactly(
                StringValueView.Form.STRING, StringValueView.Form.RAW_STRING,
                StringValueView.Form.TEXT_BLOCK, StringValueView.Form.RAW_TEXT_BLOCK);
        assertThat(string.form()).isEqualTo(StringValueView.Form.STRING);
        assertThat(raw.form()).isEqualTo(StringValueView.Form.RAW_STRING);
        assertThat(block.form()).isEqualTo(StringValueView.Form.TEXT_BLOCK);
        assertThat(rawBlock.form()).isEqualTo(StringValueView.Form.RAW_TEXT_BLOCK);
        assertThat(string.token()).isNotNull();
        assertThat(string.rawText()).isEqualTo("\"x\"");
        assertThat(string.toString()).doesNotContain("x");
    }

    @Test
    @DisplayName("string descriptors reject entry nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "hidden = \"value\"\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(StringValueView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new StringValueView(entry.syntax()))
                .withMessageNotContaining("hidden")
                .withMessageNotContaining("value");
    }

    /**
     * Returns one root entry's concrete string view.
     *
     * @param file parsed file view
     * @param index entry index
     * @return string value view
     */
    @NotNull
    private static StringValueView value(@NotNull final FileView file, final int index) {
        return (StringValueView) file.rootSection().entries().get(index).value();
    }
}
