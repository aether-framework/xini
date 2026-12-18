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

package de.splatgames.aether.xini.store.internal;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies completed edit results and secret-safe descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditedTextTest {

    /**
     * Exposes immutable result fields and unchanged-coordinate mapping.
     */
    @Test
    void accessorsAndMapOffset() {
        final List<TextChange> mutable = new ArrayList<>();
        mutable.add(TextChange.of(1, 1, "XYZ"));
        final EditedText edited = new EditedText(3, "aXYZc", mutable);
        mutable.clear();
        assertAll(
                () -> assertThat(edited.oldLength()).isEqualTo(3),
                () -> assertThat(edited.text()).isEqualTo("aXYZc"),
                () -> assertThat(edited.changes()).containsExactly(TextChange.of(1, 1, "XYZ")),
                () -> assertThat(edited.isUnchanged()).isFalse(),
                () -> assertThat(edited.mapOffset(3)).isEqualTo(5));
    }

    /**
     * Omits edited and replacement text from its description.
     */
    @Test
    void toStringShowsNoText() {
        final String marker = "private-value-5831";
        final EditedText edited = new EditedText(1, marker, List.of(TextChange.of(0, 1, marker)));
        assertThat(edited.toString()).isEqualTo("EditedText[oldLength=1, newLength=18, changes=1]");
        for (int index = 0; index <= marker.length() - 4; index++) {
            assertThat(edited.toString()).doesNotContain(marker.substring(index, index + 4));
        }
    }
}
