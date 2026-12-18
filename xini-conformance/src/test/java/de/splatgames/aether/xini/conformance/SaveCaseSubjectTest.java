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

package de.splatgames.aether.xini.conformance;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the host settings of {@link SaveCaseSubject}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SaveCaseSubjectTest {

    /**
     * Source with two keys.
     */
    private static final String TWO_KEYS = "#xini 1\na = 1\nb = 2\n";

    @Test
    @DisplayName("a save case loads under the limits of its host")
    void loadsUnderTheLimitsOfItsHost(@NotNull @TempDir final Path directory) throws IOException {
        final ConformanceCase limited = fixture(directory, ", \"host\": {\"limits\": {\"keys\": 1}}");
        assertThat(SaveCaseSubject.create().acceptsHost()).isTrue();
        assertThatThrownBy(() -> SaveCaseSubject.run(limited))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("a save case loads without an error, got [XINI0040]");
        final ConformanceCase free = fixture(directory, "");
        assertThat(SaveCaseSubject.run(free).outcome()).containsExactly("save unchanged\n");
    }

    /**
     * Writes a save case of two keys.
     *
     * @param directory case directory
     * @param host extra manifest members
     * @return the case
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static ConformanceCase fixture(@NotNull final Path directory, @NotNull final String host)
            throws IOException {
        Files.writeString(directory.resolve("input.xini"), TWO_KEYS, StandardCharsets.UTF_8);
        final String name = "save/limits";
        return new ConformanceCase(name, directory, CaseManifest.parse(
                "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"outcome\"]" + host + "}", name));
    }
}
