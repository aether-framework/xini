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

package de.splatgames.aether.xini.benchmarks.facade;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the deterministic fixtures and the limits of the measured loader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class BenchmarkInputsTest {

    @Test
    @DisplayName("builds three keys in one section")
    void iniTextOfThreeKeys() {
        assertThat(BenchmarkInputs.iniText(3))
                .isEqualTo("[section_0000]\nkey_000000 = value_0\nkey_000001 = value_1\nkey_000002 = value_2\n");
    }

    @Test
    @DisplayName("starts a new section after one hundred keys")
    void sectionBreakEveryHundredKeys() {
        assertThat(BenchmarkInputs.iniText(101)).endsWith("[section_0001]\nkey_000100 = value_100\n");
    }

    @Test
    @DisplayName("produces the documented fixture sizes")
    void fixtureSizes() {
        assertAll(
                () -> assertThat(BenchmarkInputs.iniBytes(1_000)).hasSize(23_040),
                () -> assertThat(BenchmarkInputs.iniBytes(100_000)).hasSize(2_503_890),
                () -> assertThat(BenchmarkInputs.iniText(0)).isEmpty());
    }

    @Test
    @DisplayName("rejects key counts outside the six-digit range")
    void rejectsOutOfRangeKeyCounts() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkInputs.iniText(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkInputs.iniText(1_000_000)));
    }

    @Test
    @DisplayName("writes ASCII with line feeds only")
    void fixturesAreAsciiWithLineFeeds() {
        final byte[] ini = BenchmarkInputs.iniBytes(1_000);
        final byte[] typed = BenchmarkInputs.typedText().getBytes(StandardCharsets.UTF_8);
        assertAll(
                () -> assertThat(allAscii(ini)).isTrue(),
                () -> assertThat(allAscii(typed)).isTrue(),
                () -> assertThat(new String(ini, StandardCharsets.UTF_8)).doesNotContain("\r"),
                () -> assertThat(new String(typed, StandardCharsets.UTF_8)).doesNotContain("\r"));
    }

    @Test
    @DisplayName("builds the typed fixture with the marker and 250 sections")
    void typedTextShape() {
        final String typed = BenchmarkInputs.typedText();
        assertAll(
                () -> assertThat(typed).startsWith("#xini 1\n[service_0]\nport = 8000\nname = \"service-0\"\n"
                        + "enabled = true\ntimeout = 1s\n"),
                () -> assertThat(typed.getBytes(StandardCharsets.UTF_8)).hasSize(19_055));
    }

    @Test
    @DisplayName("raises the byte and key limits and keeps the syntax limits")
    void loadLimitsRaiseBytesAndKeys() {
        final XiniLimits limits = BenchmarkInputs.loadLimits();
        assertAll(
                () -> assertThat(limits.maxFileBytes()).isEqualTo(4_194_304),
                () -> assertThat(limits.maxTotalBytes()).isEqualTo(4_194_304L),
                () -> assertThat(limits.maxKeys()).isEqualTo(200_000),
                () -> assertThat(limits.syntax()).isEqualTo(XiniLimits.defaults().syntax()));
    }

    @Test
    @DisplayName("the default limits reject the file of 100,000 keys")
    void defaultLimitsRejectTheLargeFixture() {
        assertThat(Xini.tryLoad(XiniSource.bytes("bench.ini", BenchmarkInputs.iniBytes(100_000))).codes())
                .isEqualTo(List.of("XINI1409"));
    }

    private static boolean allAscii(@NotNull final byte[] bytes) {
        for (final byte value : bytes) {
            if (value < 0) {
                return false;
            }
        }
        return true;
    }
}
