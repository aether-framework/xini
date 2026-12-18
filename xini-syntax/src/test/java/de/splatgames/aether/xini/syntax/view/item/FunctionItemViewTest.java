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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies function modifier, name and body access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FunctionItemViewTest {

    /**
     * Covers ordinary, writing and nameless recovered functions.
     */
    @Test
    @DisplayName("function views expose modifiers writing markers names and bodies")
    void exposesFunctionForms() {
        final FileView file = file("open mut fn rotate() { }\nfn plain() = 1\n");
        final FunctionItemView writing = file.rootSection().functions().get(0);
        final FunctionItemView plain = file.rootSection().functions().get(1);

        assertThat(writing.modifiers()).extracting(modifier -> modifier.name()).containsExactly("open");
        assertThat(writing.isWriting()).isTrue();
        assertThat(writing.name()).isEqualTo("rotate");
        assertThat(writing.body().sourceText()).isEqualTo("() { }");
        assertThat(plain.modifiers()).isEmpty();
        assertThat(plain.modifiers()).isNotSameAs(plain.modifiers());
        assertThat(plain.isWriting()).isFalse();
        assertThat(plain.nameToken()).isNotNull();
        assertThatThrownBy(() -> plain.modifiers().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(writing.toString()).doesNotContain("rotate");
    }

    /**
     * Parses one XINI source into a file view.
     *
     * @param text source text
     * @return parsed file
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
    }
}
