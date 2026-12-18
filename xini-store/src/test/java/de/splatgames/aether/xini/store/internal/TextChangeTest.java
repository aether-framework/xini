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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable source-coordinate changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextChangeTest {

    /**
     * Rejects negative coordinates and an overflowing exclusive end.
     */
    @Test
    void rejectsNegativeAndOverflowingRanges() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TextChange.of(-1, 0, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TextChange.of(0, -1, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> TextChange.of(Integer.MAX_VALUE, 1, "x")));
    }

    /**
     * Rejects the sole no-op representation.
     */
    @Test
    void rejectsAChangeThatChangesNothing() {
        assertThatIllegalArgumentException().isThrownBy(() -> TextChange.of(1, 0, ""));
    }

    /**
     * Keeps confidential replacement characters out of descriptions.
     */
    @Test
    void toStringShowsNoReplacementText() {
        final String marker = "secret-marker-9173";
        final String rendered = TextChange.of(4, 2, marker).toString();
        assertThat(rendered).isEqualTo("TextChange[offset=4, length=2, replacement=18 chars]");
        for (int index = 0; index <= marker.length() - 4; index++) {
            assertThat(rendered).doesNotContain(marker.substring(index, index + 4));
        }
    }

    /**
     * Includes replacement content in structural hashes.
     */
    @Test
    void hashesApartForEqualOffsets() {
        final TextChange first = TextChange.of(2, 1, "a");
        final TextChange second = TextChange.of(2, 1, "b");
        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.end()).isEqualTo(3),
                () -> assertThat(first.delta()).isZero(),
                () -> assertThat(first.isInsertion()).isFalse(),
                () -> assertThat(TextChange.of(2, 1, "").isDeletion()).isTrue());
    }
}
