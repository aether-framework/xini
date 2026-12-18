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

package de.splatgames.aether.xini.syntax.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;

/**
 * Verifies the bounded marker scan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkerScanTest {

    @Test
    @DisplayName("find recognizes canonical versions on line one or behind a shebang")
    void findsCanonicalVersions() {
        assertThat(MarkerScan.find("#xini 1.0\n", true)).isEqualTo(new MarkerScan.Marker(0, 9, 1, 0));
        assertThat(MarkerScan.find("#!x\r\n#xini 2\r", true)).isEqualTo(new MarkerScan.Marker(5, 12, 2, 0));
        assertThat(MarkerScan.find(Character.toString(0xFEFF) + "#xini 1", true))
                .isEqualTo(new MarkerScan.Marker(1, 8, 1, 0));
    }

    @Test
    @DisplayName("find distinguishes malformed candidates from ordinary comments")
    void distinguishesCandidates() {
        assertThat(MarkerScan.find("#xini one", true)).isEqualTo(new MarkerScan.Marker(0, 9, -1, -1));
        assertThat(MarkerScan.find("#xini(1)", true)).isEqualTo(new MarkerScan.Marker(0, 8, -1, -1));
        assertThat(MarkerScan.find("#xini=1", true)).isNull();
        assertThat(MarkerScan.find(" #xini 1", true)).isNull();
        assertThat(MarkerScan.find("#!x", true)).isNull();
    }

    @Test
    @DisplayName("find rejects noncanonical versions and candidate spellings")
    void rejectsMalformedMarkersAndOrdinaryComments() {
        for (final String text : new String[]{
                "#xini 01", "#xini 0", "#xini 1.", "#xini 1.00", "#xini 10000", "#xini 1.10000",
                "#xini +1", "#xini " + Character.toString(0x0661),
                "#xini 1" + Character.toString(0x00A0), "#xini 1" + Character.toString(0x0085),
                "#xini 1" + Character.toString(0x001A)}) {
            assertThat(MarkerScan.find(text, true)).isEqualTo(new MarkerScan.Marker(0, text.length(), -1, -1));
        }
        for (final String text : new String[]{
                "#xinifoo", "#XINI", "# xini", "#!",
                Character.toString(0xFEFF) + Character.toString(0xFEFF) + "#xini 1"}) {
            assertThat(MarkerScan.find(text, true)).isNull();
        }
    }

    @Test
    @DisplayName("marker position handles decoder marks and both shebang modes")
    void locatesAllowedMarkerPositions() {
        assertThat(MarkerScan.position(Character.toString(0xFEFF) + "#xini 1", true)).isEqualTo(1);
        assertThat(MarkerScan.position(Character.toString(0xFEFF) + "#xini 1", false)).isZero();
        assertThat(MarkerScan.position("#!x" + Character.toString(10) + "#xini 1", true)).isEqualTo(4);
        assertThat(MarkerScan.position("#!x", true)).isEqualTo(-1);
    }

    @Test
    @DisplayName("find accepts canonical blank-separated markers and terminators")
    void acceptsCanonicalBlankSeparatedMarkers() {
        assertThat(MarkerScan.find("#xini  1   ", true)).isEqualTo(new MarkerScan.Marker(0, 11, 1, 0));
        assertThat(MarkerScan.find("#xini\t1\t\r\n", true)).isEqualTo(new MarkerScan.Marker(0, 8, 1, 0));
    }

    @Test
    @DisplayName("find distinguishes malformed candidates from non-marker spellings")
    void distinguishesMalformedAndNonMarkerSpellings() {
        for (final String text : new String[]{"#xini", "#xini 1.0.0", "#xini 1.01", "#xini 1 ; note"}) {
            assertThat(MarkerScan.find(text, true)).isEqualTo(new MarkerScan.Marker(0, text.length(), -1, -1));
        }
        for (final String text : new String[]{"#xini: 1", "#xini = 1", "#xini1", "#!x\n#!y\n#xini 1", "#!\n"}) {
            assertThat(MarkerScan.find(text, true)).isNull();
        }
        assertThat(MarkerScan.find("#!\r#xini 1", true)).isEqualTo(new MarkerScan.Marker(3, 10, 1, 0));
    }

    @Test
    @DisplayName("marker-line validation rejects ranges outside the text")
    void rejectsInvalidRanges() {
        assertThat(MarkerScan.isMarkerLine("#xini", 0, 5)).isTrue();
        assertThat(MarkerScan.isMarkerLine("#xini 1  ", 0, 9)).isTrue();
        assertThat(MarkerScan.isMarkerLine("#xini (note)", 0, 12)).isTrue();
        assertThat(MarkerScan.isMarkerLine("#xini: 1", 0, 8)).isFalse();
        assertThatIndexOutOfBoundsException().isThrownBy(() -> MarkerScan.isMarkerLine("x", 0, 2));
    }

    @Test
    @Timeout(60)
    @DisplayName("an unterminated million-character first line remains bounded")
    void scansLongFirstLine() {
        final String text = "a".repeat(1_000_000);

        assertThat(MarkerScan.find(text, true)).isNull();
    }
}
