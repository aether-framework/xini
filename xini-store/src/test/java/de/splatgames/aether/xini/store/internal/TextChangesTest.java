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

import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered application and offset mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextChangesTest {

    /**
     * Applies disjoint replacement and insertion coordinates against old text.
     */
    @Test
    void appliesInOrder() {
        final List<TextChange> changes = List.of(TextChange.of(1, 2, "XY Z"), TextChange.of(6, 0, "!"));
        assertAll(
                () -> assertThat(TextChanges.apply("abcdef", changes)).isEqualTo("aXY Zdef!"),
                () -> assertThat(TextChanges.newLength(6, changes)).isEqualTo(9));
    }

    /**
     * Preserves list order for insertions sharing an old offset.
     */
    @Test
    void keepsTwoInsertionsAtOneOffsetInListOrder() {
        final List<TextChange> changes = List.of(TextChange.of(1, 0, "A"), TextChange.of(1, 0, "B"));
        assertThat(TextChanges.apply("xy", changes)).isEqualTo("xABy");
    }

    /**
     * Rejects ranges that share an old character.
     */
    @Test
    void rejectsOverlap() {
        final List<TextChange> changes = List.of(TextChange.of(1, 2, "x"), TextChange.of(2, 1, "y"));
        assertThatIllegalArgumentException().isThrownBy(() -> TextChanges.apply("abcd", changes));
    }

    /**
     * Rejects a change boundary between surrogate halves.
     */
    @Test
    void rejectsABoundaryInsideASurrogatePair() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> TextChanges.apply("a😀b", List.of(TextChange.of(2, 0, "x"))));
    }

    /**
     * Rejects a change boundary between CR and LF.
     */
    @Test
    void rejectsABoundaryInsideCrLf() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> TextChanges.apply("a\r\nb", List.of(TextChange.of(2, 0, "x"))));
    }

    /**
     * Applies exact requested text even when it forms a CRLF terminator at a replacement seam.
     */
    @Test
    void appliesNewCrLfSeams() {
        assertAll(
                () -> assertThat(TextChanges.apply("a=1\n\nb=2\n", List.of(TextChange.of(4, 0, "c=3\r"))))
                        .isEqualTo("a=1\nc=3\r\nb=2\n"),
                () -> assertThat(TextChanges.apply("a=1\rb=2\n\nc=3\n", List.of(TextChange.of(4, 4, ""))))
                        .isEqualTo("a=1\r\nc=3\n"),
                () -> assertThat(TextChanges.apply("a=1\rb=2\r", List.of(TextChange.of(4, 0, "\nc=3"))))
                        .isEqualTo("a=1\r\nc=3b=2\r"));
    }

    /**
     * Rejects a source range beyond the input.
     */
    @Test
    void rejectsAChangeBehindTheEnd() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> TextChanges.apply("abc", List.of(TextChange.of(3, 1, "x"))));
    }

    /**
     * Returns equal text for an empty immutable change list.
     */
    @Test
    @SuppressWarnings("UnnecessaryStringBuilder") // Verifies a non-String CharSequence is materialized.
    void emptyListReturnsTheText() {
        final CharSequence text = new StringBuilder("abc");
        assertThat(TextChanges.apply(text, List.of())).isEqualTo("abc");
    }

    /**
     * Maps boundaries before, at and behind replacements and insertions.
     */
    @Test
    void mapsOffsetsAroundChanges() {
        final List<TextChange> changes = List.of(
                TextChange.of(1, 2, "WXYZ"), TextChange.of(4, 0, "!"), TextChange.of(4, 0, "?"));
        final int[][] cases = {{0, 0}, {1, 1}, {3, 5}, {4, 8}, {5, 9}};
        for (final int[] item : cases) {
            assertThat(TextChanges.mapOffset(changes, item[0])).as("old offset %s", item[0]).isEqualTo(item[1]);
        }
    }

    /**
     * Uses negative one for an old offset strictly inside replacement text.
     */
    @Test
    void mapOffsetInsideAChangeIsMinusOne() {
        assertThat(TextChanges.mapOffset(List.of(TextChange.of(1, 3, "x")), 2)).isEqualTo(-1);
    }

    /**
     * Polls cancellation during a long change list.
     */
    @Test
    void cancellationStopsApply() {
        final List<TextChange> changes = new ArrayList<>();
        for (int index = 0; index < 2_000; index++) {
            changes.add(TextChange.of(index, 0, "x"));
        }
        assertThatThrownBy(() -> TextChanges.apply("a".repeat(2_000), changes, () -> true))
                .isInstanceOf(CancelledException.class);
    }
}
