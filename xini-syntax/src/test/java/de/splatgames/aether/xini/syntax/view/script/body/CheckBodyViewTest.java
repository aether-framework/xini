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
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies discovery and accessors of {@link CheckBodyView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckBodyViewTest {

    /**
     * Finds a structured check body and reads its expression.
     */
    @Test
    @DisplayName("CheckBodyView finds and exposes a structured check")
    void findsStructuredBody() {
        final String source = "check positive = self.value > 0\n";
        final CheckItemView item = new CheckItemView(
                ScriptViewTest.documentNode(source, XiniKind.CHECK_ITEM));
        final CheckBodyView view = CheckBodyView.find(item);

        assertThat(view).isNotNull();
        assertThat(view.expression()).isInstanceOf(BinaryExprView.class);
        assertThat(view.syntax().range().start()).isEqualTo(15);
        assertThat(view.syntax().range().end()).isEqualTo(31);
    }

    /**
     * Rejects the token-only body produced by opaque parsing.
     */
    @Test
    @DisplayName("CheckBodyView rejects an opaque body")
    void rejectsOpaqueBody() {
        final String source = "check positive = true\n";
        final CheckItemView opaque = new CheckItemView(
                ScriptViewTest.opaqueNode(source, XiniKind.CHECK_ITEM));

        assertThat(CheckBodyView.find(opaque)).isNull();
        assertThatNullPointerException().isThrownBy(() -> CheckBodyView.find(null));
    }
}
