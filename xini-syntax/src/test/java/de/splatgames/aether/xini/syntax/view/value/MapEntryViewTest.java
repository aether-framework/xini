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
 * Verifies map-entry key, delimiter and value access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapEntryViewTest {

    @Test
    @DisplayName("bare, quoted, empty and recovered map entries remain distinguishable")
    void exposesEntryForms() {
        final MapValueView map = map("x = { bare = 1, \"quoted\" = \"v\", empty =, broken }");
        final MapEntryView bare = map.entries().get(0);
        final MapEntryView quoted = map.entries().get(1);
        final MapEntryView empty = map.entries().get(2);
        final MapEntryView broken = map.entries().get(3);

        assertThat(bare.keyToken().text()).isEqualTo("bare");
        assertThat(bare.isQuotedKey()).isFalse();
        assertThat(bare.hasDelimiter()).isTrue();
        assertThat(bare.value()).isInstanceOf(PlainValueView.class);
        assertThat(quoted.isQuotedKey()).isTrue();
        assertThat(quoted.value()).isInstanceOf(StringValueView.class);
        assertThat(empty.hasDelimiter()).isTrue();
        assertThat(empty.value()).isNull();
        assertThat(broken.keyToken()).isNull();
        assertThat(broken.hasDelimiter()).isFalse();
        assertThat(bare.toString()).doesNotContain("bare");
    }

    @Test
    @DisplayName("map-entry descriptors reject map nodes")
    void rejectsForeignNodes() {
        final MapValueView map = map("private = { a = 1 }");

        assertThat(MapEntryView.TYPE.cast(map.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new MapEntryView(map.syntax()))
                .withMessageNotContaining("private");
    }

    /**
     * Returns the first root entry's map value.
     *
     * @param text source text
     * @return map value view
     */
    @NotNull
    private static MapValueView map(@NotNull final String text) {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
        return (MapValueView) file.rootSection().entries().getFirst().value();
    }
}
