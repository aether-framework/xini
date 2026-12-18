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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the complete script-number extent and classification table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptNumbersTest {

    @Test
    @DisplayName("classifies the script number table literally")
    void classifiesNumberTable() {
        final List<Case> cases = List.of(
                ok("0", XiniKind.INT_LITERAL), ok("42", XiniKind.INT_LITERAL),
                ok("1_000", XiniKind.INT_LITERAL), bad("1__0", XiniKind.INT_LITERAL, false),
                bad("1_", XiniKind.INT_LITERAL, false), bad("017", XiniKind.INT_LITERAL, true),
                bad("007s", XiniKind.INT_LITERAL, true), ok("0x1F", XiniKind.INT_LITERAL),
                ok("0xFFL", XiniKind.INT_LITERAL), ok("0o17", XiniKind.INT_LITERAL),
                ok("0b1010", XiniKind.INT_LITERAL), bad("0x1Fg", XiniKind.INT_LITERAL, false),
                ok("0x", XiniKind.UNIT_LITERAL), ok("0xZZ", XiniKind.UNIT_LITERAL),
                ok("0X1F", XiniKind.UNIT_LITERAL), bad("0x_1", XiniKind.INT_LITERAL, false),
                bad("0o8", XiniKind.INT_LITERAL, false), bad("0b2", XiniKind.INT_LITERAL, false),
                ok("42L", XiniKind.INT_LITERAL), ok("1.5", XiniKind.FLOAT_LITERAL),
                ok("1e3", XiniKind.FLOAT_LITERAL), ok("2.5e-3F", XiniKind.FLOAT_LITERAL),
                bad("1.5L", XiniKind.FLOAT_LITERAL, false), bad("1e3s", XiniKind.FLOAT_LITERAL, false),
                bad("2e8t", XiniKind.FLOAT_LITERAL, false), bad("1e5sec", XiniKind.FLOAT_LITERAL, false),
                ok("1e3F", XiniKind.FLOAT_LITERAL), ok("2.5E3d", XiniKind.FLOAT_LITERAL),
                ok("1e30f", XiniKind.FLOAT_LITERAL), ok("1e3F2s", XiniKind.UNIT_LITERAL),
                ok("1e2.5F", XiniKind.UNIT_LITERAL), bad("1e3FF_", XiniKind.FLOAT_LITERAL, false),
                bad("2e8e", XiniKind.FLOAT_LITERAL, false), ok("1e", XiniKind.UNIT_LITERAL),
                ok("30s", XiniKind.DURATION_LITERAL),
                ok("1h30min", XiniKind.DURATION_LITERAL), ok("512MiB", XiniKind.SIZE_LITERAL),
                ok("0B", XiniKind.SIZE_LITERAL), ok("40t", XiniKind.UNIT_LITERAL),
                ok("1minute30sec", XiniKind.UNIT_LITERAL), bad("42u8", XiniKind.INT_LITERAL, false),
                bad("40t_x", XiniKind.INT_LITERAL, false), bad("1h3", XiniKind.INT_LITERAL, false));
        for (final Case row : cases) {
            final ScriptNumbers.Scan scan = ScriptNumbers.scan(row.text(), 0, row.text().length());
            assertThat(scan.kind()).as(row.text()).isEqualTo(row.kind());
            assertThat(scan.end()).as(row.text()).isEqualTo(row.text().length());
            assertThat(scan.malformed()).as(row.text()).isEqualTo(row.malformed());
            assertThat(scan.leadingZero()).as(row.text()).isEqualTo(row.leadingZero());
        }
    }

    @Test
    @DisplayName("stops before punctuation that is not part of the number")
    void stopsBeforePunctuation() {
        final ScriptNumbers.Scan range = ScriptNumbers.scan("1..5", 0, 4);
        final ScriptNumbers.Scan member = ScriptNumbers.scan("5.max", 0, 5);
        final ScriptNumbers.Scan incomplete = ScriptNumbers.scan("1e+", 0, 3);

        assertThat(range.end()).isEqualTo(1);
        assertThat(member.end()).isEqualTo(1);
        assertThat(incomplete.end()).isEqualTo(2);
    }

    @Test
    @DisplayName("scans a number at an offset")
    void scansAtOffset() {
        final ScriptNumbers.Scan scan = ScriptNumbers.scan("xx30ms!", 2, 6);

        assertThat(scan).isEqualTo(new ScriptNumbers.Scan(XiniKind.DURATION_LITERAL, 6, false, false));
    }

    @Test
    @DisplayName("rejects an empty or non-digit start")
    void rejectsBrokenCalls() {
        assertThatThrownBy(() -> ScriptNumbers.scan("x", 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScriptNumbers.scan("", 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Timeout(60)
    @DisplayName("scans one million digits iteratively")
    void scansOneMillionDigits() {
        final String text = "1".repeat(1_000_000);

        final ScriptNumbers.Scan scan = ScriptNumbers.scan(text, 0, text.length());

        assertThat(scan.end()).isEqualTo(1_000_000);
        assertThat(scan.kind()).isEqualTo(XiniKind.INT_LITERAL);
    }

    /**
     * Creates a well-formed table row.
     *
     * @param text complete token
     * @param kind expected kind
     * @return immutable row
     */
    @NotNull
    private static Case ok(@NotNull final String text, @NotNull final XiniKind kind) {
        return new Case(text, kind, false, false);
    }

    /**
     * Creates a malformed table row.
     *
     * @param text complete token
     * @param kind expected fallback kind
     * @param leadingZero expected leading-zero fact
     * @return immutable row
     */
    @NotNull
    private static Case bad(@NotNull final String text, @NotNull final XiniKind kind, final boolean leadingZero) {
        return new Case(text, kind, true, leadingZero);
    }

    /**
     * Holds one literal test-table row.
     *
     * @param text complete candidate token
     * @param kind expected kind
     * @param malformed expected malformed state
     * @param leadingZero expected leading-zero state
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Case(@NotNull String text, @NotNull XiniKind kind, boolean malformed, boolean leadingZero) {
    }
}
