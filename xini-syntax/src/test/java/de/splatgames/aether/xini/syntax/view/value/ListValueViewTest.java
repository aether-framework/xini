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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies list element and closure access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ListValueViewTest {

    @Test
    @DisplayName("list views expose values and distinguish wrong or absent closers")
    void exposesListForms() {
        final FileView closedFile = file("a = [1, \"x\", [2], { k = 3 }]\n");
        final ListValueView closed = (ListValueView) closedFile.rootSection().entries().getFirst().value();
        final ListValueView wrong = (ListValueView) file("b = [1}\n").rootSection().entries().getFirst().value();
        final ListValueView open = (ListValueView) file("c = [1").rootSection().entries().getFirst().value();

        assertThat(closed.elements()).hasSize(4);
        assertThat(closed.elements()).extracting(value -> value.getClass().getSimpleName()).containsExactly(
                "PlainValueView", "StringValueView", "ListValueView", "MapValueView");
        assertThat(closed.isClosed()).isTrue();
        assertThat(wrong.isClosed()).isFalse();
        assertThat(open.isClosed()).isFalse();
    }

    @Test
    @DisplayName("equal list spellings at different positions remain distinct")
    void positionedListsHashApart() {
        final FileView file = file("a = [1]\na = [1]\n");
        final ListValueView first = (ListValueView) file.rootSection().entries().get(0).value();
        final ListValueView second = (ListValueView) file.rootSection().entries().get(1).value();

        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
        assertThat(first.toString()).isEqualTo("ListValueView[LIST_VALUE@4..7]");
        assertThat(ListValueView.TYPE.cast(file.rootSection().entries().getFirst().syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ListValueView(file.rootSection().entries().getFirst().syntax()))
                .withMessageNotContaining("[1]");
    }

    /**
     * Parses XINI text into a file view.
     *
     * @param text source text
     * @return parsed file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
    }
}
