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
 * Verifies top-level script-block modifier, body and closure access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptBlockViewTest {

    /**
     * Covers closed and unterminated script blocks.
     */
    @Test
    @DisplayName("script block views distinguish present and missing closing braces")
    void exposesScriptBlocks() {
        final ScriptBlockView closed = file("open script {\nlet marker = 1;\n}\n")
                .rootSection().scriptBlocks().getFirst();
        final ScriptBlockView open = file("script {\nlet marker = 1;\n")
                .rootSection().scriptBlocks().getFirst();

        assertThat(closed.modifiers()).extracting(modifier -> modifier.name()).containsExactly("open");
        assertThat(closed.body().sourceText()).isEqualTo("let marker = 1;");
        assertThat(closed.isClosed()).isTrue();
        assertThat(open.isClosed()).isFalse();
        assertThat(open.toString()).doesNotContain("marker");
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
