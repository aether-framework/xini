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
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies discovery and accessors of {@link FunctionBodyView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FunctionBodyViewTest {

    /**
     * Finds a structured line body and reads its head and expression.
     */
    @Test
    @DisplayName("FunctionBodyView finds and exposes a structured line body")
    void findsStructuredLineBody() {
        final String source = "fn double(x: int) -> int = x * 2\n";
        final FunctionItemView item = new FunctionItemView(
                ScriptViewTest.documentNode(source, XiniKind.FN_ITEM));
        final FunctionBodyView view = FunctionBodyView.find(item);

        assertThat(view).isNotNull();
        assertThat(view.parameters()).isNotNull().satisfies(parameters ->
                assertThat(parameters.parameters()).hasSize(1));
        assertThat(view.returnType()).isInstanceOf(NamedTypeView.class);
        assertThat(view.expression()).isInstanceOf(BinaryExprView.class);
        assertThat(view.block()).isNull();
        assertThat(view.isLineBody()).isTrue();
        assertThat(view.syntax().range().start()).isEqualTo(9);
        assertThat(view.syntax().range().end()).isEqualTo(32);
    }

    /**
     * Distinguishes structured block bodies from opaque bodies.
     */
    @Test
    @DisplayName("FunctionBodyView rejects opaque bodies and exposes a structured block")
    void distinguishesOpaqueAndBlockBodies() {
        final String source = "fn f() { 1 }\n";
        final FunctionItemView structured = new FunctionItemView(
                ScriptViewTest.documentNode(source, XiniKind.FN_ITEM));
        final FunctionItemView opaque = new FunctionItemView(
                ScriptViewTest.opaqueNode(source, XiniKind.FN_ITEM));
        final FunctionBodyView view = FunctionBodyView.find(structured);

        assertThat(view).isNotNull();
        assertThat(view.isLineBody()).isFalse();
        assertThat(view.block()).isNotNull();
        assertThat(view.expression()).isNull();
        assertThat(FunctionBodyView.find(opaque)).isNull();
        assertThatNullPointerException().isThrownBy(() -> FunctionBodyView.find(null));
    }
}
