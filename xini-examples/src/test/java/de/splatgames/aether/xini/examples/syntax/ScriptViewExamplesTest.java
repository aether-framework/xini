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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies the script-view example as executable documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptViewExamplesTest {

    @Test
    @DisplayName("the public parse keeps computed bodies opaque")
    void publicParseIsOpaque() {
        assertEquals("opaque", ScriptViewExamples.structuredBody());
    }

    @Test
    @DisplayName("a structured item block exposes its function declaration")
    void structuredItems() {
        assertEquals("double", ScriptViewExamples.structuredItems());

        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "app.xini", "script {\n  fn double(x: int) -> int = x * 2;\n}\n"));
        final XiniParse parse = XiniLanguage.xini().parse(unit);
        final FileView file = new FileView(parse.tree().root());
        final ScriptBlockView block = file.rootSection().scriptBlocks().getFirst();
        assertNull(ItemBlockBodyView.find(block));
    }
}
