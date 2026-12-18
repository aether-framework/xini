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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the empty layout resolver and immutable declared-layout records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VariantTypesTest {

    @Test
    @DisplayName("the empty resolver knows no layout and rejects null arguments")
    void resolvesNothing() {
        final XiniType type = XiniType.named("Node");

        assertAll(
                () -> assertThat(VariantTypes.NONE.layout(type, "Node")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> VariantTypes.NONE.layout(null, "Node")),
                () -> assertThatNullPointerException().isThrownBy(() -> VariantTypes.NONE.layout(type, null)));
    }

    @Test
    @DisplayName("layouts defensively copy non-optional field types")
    void copiesLayouts() {
        final List<XiniType> source = new ArrayList<>(List.of(XiniType.INT, XiniType.STRING));
        final VariantTypes.Layout layout = new VariantTypes.Layout(false, 7, source);
        source.clear();

        assertAll(
                () -> assertThat(layout.isStruct()).isFalse(),
                () -> assertThat(layout.tag()).isEqualTo(7),
                () -> assertThat(layout.fieldTypes()).containsExactly(XiniType.INT, XiniType.STRING),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> layout.fieldTypes().add(XiniType.BOOLEAN)));
    }

    @Test
    @DisplayName("layouts reject invalid tags field counts nulls and optional fields")
    void rejectsInvalidLayouts() {
        final List<XiniType> tooMany = new ArrayList<>();
        for (int index = 0; index <= XiniVariant.MAX_FIELDS; index++) {
            tooMany.add(XiniType.INT);
        }

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new VariantTypes.Layout(false, -1, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new VariantTypes.Layout(false, XiniVariant.MAX_FIELDS + 1, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new VariantTypes.Layout(false, 0, tooMany)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new VariantTypes.Layout(false, 0, List.of(XiniType.INT.optional()))),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new VariantTypes.Layout(false, 0, null)));
    }
}
