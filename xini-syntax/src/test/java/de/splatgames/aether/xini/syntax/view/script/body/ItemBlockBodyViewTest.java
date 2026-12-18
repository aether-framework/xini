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

package de.splatgames.aether.xini.syntax.view.script.body;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies discovery and accessors of {@link ItemBlockBodyView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ItemBlockBodyViewTest {

    /**
     * Finds a structured item block and reads declarations in document order.
     */
    @Test
    @DisplayName("ItemBlockBodyView finds and exposes structured declarations")
    void findsStructuredBody() {
        final String source = "script { const A: int = 1; fn f() = A; }\n";
        final ScriptBlockView block = new ScriptBlockView(
                ScriptViewTest.documentNode(source, XiniKind.SCRIPT_BLOCK));
        final ItemBlockBodyView view = ItemBlockBodyView.find(block);

        assertThat(view).isNotNull();
        assertThat(view.items()).extracting(Object::getClass)
                .containsExactly(ConstDeclView.class, FnDeclView.class);
        assertThat(view.items()).isUnmodifiable();
        assertThat(view.syntax().range().start()).isEqualTo(9);
        assertThat(view.syntax().range().end()).isEqualTo(38);
    }

    /**
     * Rejects opaque and empty script-block bodies.
     */
    @Test
    @DisplayName("ItemBlockBodyView rejects opaque and empty bodies")
    void rejectsOpaqueAndEmptyBodies() {
        final String source = "script { fn f() = 1; }\n";
        final ScriptBlockView opaque = new ScriptBlockView(
                ScriptViewTest.opaqueNode(source, XiniKind.SCRIPT_BLOCK));
        final ScriptBlockView empty = new ScriptBlockView(
                ScriptViewTest.documentNode("script { }\n", XiniKind.SCRIPT_BLOCK));

        assertThat(ItemBlockBodyView.find(opaque)).isNull();
        assertThat(ItemBlockBodyView.find(empty)).isNull();
        assertThatNullPointerException().isThrownBy(() -> ItemBlockBodyView.find(null));
    }
}
