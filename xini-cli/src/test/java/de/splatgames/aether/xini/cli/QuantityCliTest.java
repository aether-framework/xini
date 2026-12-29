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

package de.splatgames.aether.xini.cli;

import de.splatgames.aether.xini.Xini;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quantity types and their units through every command of the command line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityCliTest {

    @Test
    @DisplayName("check reports a unit defined twice, a literal of a foreign unit and a unit literal on an untyped key")
    void checkReportsQuantityCodes(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("twice.xini"), "#xini 1\nunit Ticks: long { t = 1, t = 2 }\n");
        Files.writeString(directory.resolve("literal.xini"),
                "#xini 1\nunit Ticks: long { t = 1 }\ndelay: Ticks = 3x\n");
        Files.writeString(directory.resolve("lint.xini"), "#xini 1\nunit Ticks: long { t = 1 }\nd = 40t\n");
        final CliRun twice = CliRun.run(directory, "check", "--diagnostic-format", "json", "twice.xini");
        final CliRun literal = CliRun.run(directory, "check", "--diagnostic-format", "json", "literal.xini");
        final CliRun lint = CliRun.run(directory, "check", "--diagnostic-format", "json", "lint.xini");
        assertAll(
                () -> assertThat(twice.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(twice.err())).containsExactly("XINI1125 twice.xini 2:27"),
                () -> assertThat(literal.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(literal.err())).containsExactly("XINI1129 literal.xini 3:16"),
                () -> assertThat(lint.status()).isZero(),
                () -> assertThat(CliRun.positions(lint.err())).containsExactly("XINI1032 lint.xini 3:5"));
    }

    @Test
    @DisplayName("JSON export writes a quantity as amount and unit; flattened XINI keeps the declaration")
    void exportWritesAmountAndUnit(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("q.xini"),
                "#xini 1\nunit Ticks: long { t = 1, sec = 20t }\ndelay: Ticks = 2sec\n");
        final CliRun json = CliRun.run(directory, "export", "--format", "json", "-o", "j", "q.xini");
        final CliRun xini = CliRun.run(directory, "export", "--format", "xini", "-o", "x", "q.xini");
        final String flat = Files.readString(directory.resolve("x/q.xini"));
        assertAll(
                () -> assertThat(json.status()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("j/q.json")))
                        .isEqualTo("{\n  \"delay\": {\n    \"value\": 2,\n    \"unit\": \"sec\"\n  }\n}\n"),
                () -> assertThat(xini.status()).isZero(),
                () -> assertThat(flat).contains("unit Ticks: long { t = 1, sec = 20 }\n"),
                () -> assertThat(Xini.parse(flat).getQuantity("delay").count()).isEqualTo(40L));
    }

    @Test
    @DisplayName("explain answers a quantity code")
    void explainAnswersAQuantityCode(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "explain", "XINI1125");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.out()).startsWith("# XINI1125"));
    }

    @Test
    @DisplayName("format aligns a multi-line unit declaration")
    void formatAlignsADeclaration(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("u.xini");
        Files.writeString(file, "#xini 1\nunit Time: long {\n t=1,\n minute = 60t\n}\n");
        final CliRun run = CliRun.run(directory, "format", "u.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(Files.readString(file))
                        .isEqualTo("#xini 1\nunit Time: long {\n    t      = 1,\n    minute = 60t,\n}\n"));
    }
}
