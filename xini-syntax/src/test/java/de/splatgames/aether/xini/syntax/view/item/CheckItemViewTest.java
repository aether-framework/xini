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

/**
 * Verifies check modifier, name and body access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckItemViewTest {

    /**
     * Covers named and nameless recovered checks.
     */
    @Test
    @DisplayName("check views expose modifiers names and opaque expressions")
    void exposesCheckForms() {
        final FileView file = file("secret check valid = self.count > 0\ncheck other = false\n");
        final CheckItemView named = file.rootSection().checks().get(0);
        final CheckItemView other = file.rootSection().checks().get(1);

        assertThat(named.modifiers()).extracting(modifier -> modifier.name()).containsExactly("secret");
        assertThat(named.nameToken()).isNotNull();
        assertThat(named.name()).isEqualTo("valid");
        assertThat(named.body().sourceText()).isEqualTo("= self.count > 0");
        assertThat(other.name()).isEqualTo("other");
        assertThat(named.toString()).doesNotContain("valid");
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
