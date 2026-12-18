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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the closed value-view descriptor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueViewTest {

    @Test
    @DisplayName("the union casts every value kind and rejects entry nodes")
    void unionCastsByKind() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "a=1\nb=\"x\"\nc=[1]\nd={ k = 1 }\ne=${ 2 }\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().get(0);
        final ValueView plain = entry.value();
        final ValueView string = file.rootSection().entries().get(1).value();
        final ValueView list = file.rootSection().entries().get(2).value();
        final ValueView map = file.rootSection().entries().get(3).value();
        final ValueView computed = file.rootSection().entries().get(4).value();

        assertThat(ValueView.TYPE.cast(plain.syntax())).isInstanceOf(PlainValueView.class);
        assertThat(ValueView.TYPE.cast(string.syntax())).isInstanceOf(StringValueView.class);
        assertThat(ValueView.TYPE.cast(list.syntax())).isInstanceOf(ListValueView.class);
        assertThat(ValueView.TYPE.cast(map.syntax())).isInstanceOf(MapValueView.class);
        assertThat(ValueView.TYPE.cast(computed.syntax())).isInstanceOf(ComputedValueView.class);
        assertThat(ValueView.TYPE.cast(entry.syntax())).isNull();
    }
}
