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

package de.splatgames.aether.xini.model.path.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dotted path scanning and first-problem reporting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathScannerTest {

    @Test
    @DisplayName("a path scan decodes quoted forms without normalising names")
    void scansNamesWithoutNormalising() {
        final PathScan scan = PathScanner.scanPath(" a . \"e\\u{301}\" . '*.md' ", 3);

        assertAll(
                () -> assertThat(scan.ok()).isTrue(),
                () -> assertThat(scan.names()).containsExactly("a", "e\u0301", "*.md"),
                () -> assertThat(scan.errorOffset()).isEqualTo(-1),
                () -> assertThat(scan.errorReason()).isEmpty());
    }

    @Test
    @DisplayName("the scanner reports stable offsets and reasons for malformed paths")
    void reportsReasonTable() {
        assertAll(
                () -> assertFailure("a..b", 2, "empty segment"),
                () -> assertFailure("-x", 0,
                        "character U+002D cannot start a segment; quote the segment"),
                () -> assertFailure("a/b", 1,
                        "unexpected character U+002F; expected '.' or the end of the path"),
                () -> assertFailure("\"abc", 0, "unterminated quoted segment"),
                () -> assertFailure("\"\"", 0, "empty segment"),
                () -> assertFailure("\"a\n\"", 2,
                        "character U+000A must be written as an escape in a quoted segment"),
                () -> assertFailure("'a\n'", 2, "character U+000A is not allowed in a raw segment"),
                () -> assertFailure("\"a\r\"", 2,
                        "character U+000D must be written as an escape in a quoted segment"),
                () -> assertFailure("'a\r'", 2, "character U+000D is not allowed in a raw segment"),
                () -> assertFailure("\"a\\q\"", 2, "invalid escape sequence"),
                () -> assertFailure("\"a\"" + (char) 0xD800, 3, "unpaired surrogate U+D800"));
    }

    @Test
    @DisplayName("all raw one-line control characters are refused in quoted segments")
    void rejectsRawControls() {
        final List<Integer> controls = List.of(0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005, 0x0006, 0x0007,
                0x0008, 0x000B, 0x000C, 0x000E, 0x000F, 0x0010, 0x0011, 0x0012, 0x0013, 0x0014, 0x0015, 0x0016,
                0x0017, 0x0018, 0x0019, 0x001A, 0x001B, 0x001C, 0x001D, 0x001E, 0x001F, 0x007F);

        for (final int control : controls) {
            final String quoted = "\"a" + (char) control + "b\"";
            final PathScan scan = PathScanner.scanPath(quoted, 1_024);
            assertAll(
                    () -> assertThat(scan.ok()).as(quoted).isFalse(),
                    () -> assertThat(scan.errorOffset()).as(quoted).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("all raw bidirectional controls are refused in quoted segments")
    void rejectsRawBidirectionalControls() {
        final List<Integer> controls = List.of(0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068,
                0x2069);

        for (final int control : controls) {
            final String quoted = "\"a" + new String(Character.toChars(control)) + "b\"";
            final PathScan scan = PathScanner.scanPath(quoted, 1_024);
            assertAll(
                    () -> assertThat(scan.ok()).as(quoted).isFalse(),
                    () -> assertThat(scan.errorOffset()).as(quoted).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("a segment scan accepts exactly one source form without surrounding blanks")
    void scansExactlyOneSegment() {
        assertAll(
                () -> assertThat(PathScanner.scanSegment("a").names()).containsExactly("a"),
                () -> assertThat(PathScanner.scanSegment("\"a.b\"").names()).containsExactly("a.b"),
                () -> assertSegmentFailure("a.b", 1,
                        "unexpected character U+002E; expected the end of the segment"),
                () -> assertSegmentFailure("\"a\"" + (char) 0xD83D, 3, "unpaired surrogate U+D83D"),
                () -> assertThat(PathScanner.scanSegment(" a").errorOffset()).isZero(),
                () -> assertThat(PathScanner.scanSegment("a ").errorOffset()).isEqualTo(1),
                () -> assertThat(PathScanner.scanSegment("").errorReason()).isEqualTo("empty segment"));
    }

    @Test
    @DisplayName("the segment limit is checked before another name is collected")
    void checksSegmentLimit() {
        final PathScan scan = PathScanner.scanPath("a.b.c", 2);

        assertAll(
                () -> assertThat(scan.ok()).isFalse(),
                () -> assertThat(scan.names()).isEqualTo(List.of()),
                () -> assertThat(scan.errorOffset()).isEqualTo(4),
                () -> assertThat(scan.errorReason()).isEqualTo("path has more than 2 segments"),
                () -> assertThatThrownBy(() -> PathScanner.scanPath("a", -1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxSegments must not be negative, got -1"));
    }

    /**
     * Asserts one failed scan with literal expected details.
     *
     * @param text malformed source
     * @param offset expected UTF-16 offset
     * @param reason expected reason
     */
    private static void assertFailure(@NotNull final String text, final int offset,
                                      @NotNull final String reason) {
        assertFailedScan(PathScanner.scanPath(text, 1_024), text, offset, reason);
    }

    /**
     * Asserts one failed exact-segment scan with literal expected details.
     *
     * @param text malformed source
     * @param offset expected UTF-16 offset
     * @param reason expected reason
     */
    private static void assertSegmentFailure(@NotNull final String text, final int offset,
                                             @NotNull final String reason) {
        assertFailedScan(PathScanner.scanSegment(text), text, offset, reason);
    }

    /**
     * Asserts the failed scanner result shared by path and segment forms.
     *
     * @param scan the completed scan
     * @param text malformed source
     * @param offset expected UTF-16 offset
     * @param reason expected reason
     */
    private static void assertFailedScan(@NotNull final PathScan scan, @NotNull final String text, final int offset,
                                         @NotNull final String reason) {
        assertAll(
                () -> assertThat(scan.ok()).as(text).isFalse(),
                () -> assertThat(scan.errorOffset()).as(text).isEqualTo(offset),
                () -> assertThat(scan.errorReason()).as(text).isEqualTo(reason));
    }
}
