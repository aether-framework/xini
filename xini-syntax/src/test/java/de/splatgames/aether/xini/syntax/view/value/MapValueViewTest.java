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
 * Verifies map entry and closure access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapValueViewTest {

    @Test
    @DisplayName("map views expose entries and distinguish wrong or absent closers")
    void exposesMapForms() {
        final MapValueView closed = value("a = { one = 1, \"two\" = [2] }\n");
        final MapValueView wrong = value("b = { one = 1]\n");
        final MapValueView open = value("c = { one = 1");

        assertThat(closed.entries()).hasSize(2);
        assertThat(closed.entries()).extracting(entry -> entry.keyToken().text())
                .containsExactly("one", "\"two\"");
        assertThat(closed.isClosed()).isTrue();
        assertThat(wrong.isClosed()).isFalse();
        assertThat(open.isClosed()).isFalse();
        assertThat(closed.toString()).doesNotContain("one", "two");
    }

    @Test
    @DisplayName("map descriptors reject entry nodes")
    void rejectsForeignNodes() {
        final FileView file = file("private = { a = 1 }\n");
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(MapValueView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new MapValueView(entry.syntax()))
                .withMessageNotContaining("private");
    }

    /**
     * Returns the first root entry's concrete map view.
     *
     * @param text source text
     * @return map value view
     */
    @NotNull
    private static MapValueView value(@NotNull final String text) {
        return (MapValueView) file(text).rootSection().entries().getFirst().value();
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
