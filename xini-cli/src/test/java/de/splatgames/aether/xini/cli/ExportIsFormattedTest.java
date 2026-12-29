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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that what {@code xini export --format xini} writes passes {@code xini format --check}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExportIsFormattedTest {

    @Test
    @DisplayName("the export of every modifier combination passes format --check")
    void everyModifierCombinationIsExportedFormatted(@TempDir @NotNull final Path directory) throws IOException {
        final StringBuilder source = new StringBuilder("#xini 1\n\n");
        int key = 0;
        for (final String access : List.of("", "read-only", "volatile")) {
            for (final String secret : List.of("", "secret")) {
                {
                    for (final String deprecated : List.of("", "deprecated(\"gone\")")) {
                        final List<String> words = new ArrayList<>(List.of(access, secret, deprecated));
                        words.removeIf(String::isEmpty);
                        key++;
                        source.append(String.join(" ", words)).append(words.isEmpty() ? "" : " ")
                                .append('k').append(key).append(" = \"v\"\n");
                    }
                }
            }
        }
        Files.writeString(directory.resolve("a.xini"), source.toString());
        final CliRun export = CliRun.run(directory, "export", "--format", "xini", "-o", "out", "a.xini");
        assertThat(export.status()).as(export.err()).isZero();
        assertThat(Files.readString(directory.resolve("out/a.xini")).lines().filter(line -> line.startsWith("k")
                || line.contains(" k"))).hasSize(key);
        final CliRun check = CliRun.run(directory, "format", "--check", "out/a.xini");
        assertThat(check.status()).as(check.out() + check.err()
                + Files.readString(directory.resolve("out/a.xini"))).isZero();
    }

    @Test
    @DisplayName("the export of units, sections and typed values passes format --check")
    void unitsSectionsAndTypedValuesAreExportedFormatted(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), """
                #xini 1

                unit Ticks: long { t = 1, sec = 20 }

                title = "x"
                secret read-only token: string = "t"
                text = "a \\"quoted\\" line\\n"
                big: bigint = 123456789012345678901234567890
                huge: decimal = -12.50e-999999999
                many: long = -5L
                ratio: float = 0.1F
                none: int? = 1
                day: period = P1M
                at: time = 10:15:00
                where: path = "/etc/x"
                wait: duration = 90s
                room: size = 4KiB
                empty = []
                nothing: Map<string, int> = {}
                maps: List<Map<string, List<int>>> = [{a = [1]}, {}]
                "a.b" = 1
                "$value" = 2

                [server.http]
                timeout: Ticks = 2sec
                steps: List<Ticks> = [20t, 40t]
                hosts = ["a", "b"]
                limits = {a = 1, b = 2}
                [empty]
                """);
        final CliRun export = CliRun.run(directory, "export", "--format", "xini", "-o", "out", "a.xini");
        assertThat(export.status()).as(export.err()).isZero();
        final String written = Files.readString(directory.resolve("out/a.xini"));
        final CliRun format = CliRun.run(directory, "format", "out/a.xini");
        assertThat(format.status()).as(format.out() + format.err()).isZero();
        assertThat(Files.readString(directory.resolve("out/a.xini"))).isEqualTo(written);
    }

    @Test
    @DisplayName("a fulfilled requirement of an included file is exported formatted and loads again")
    void fulfilledRequirementsAreExportedFormatted(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("base.xini"), """
                #xini 1
                required port: int
                required host: string
                """);
        Files.writeString(directory.resolve("a.xini"), """
                #xini 1
                #include "base.xini"
                override port = 80
                override host = "h"
                """);
        final CliRun export = CliRun.run(directory, "export", "--format", "xini", "-o", "out",
                "a.xini");
        assertThat(export.status()).as(export.err()).isZero();
        final String written = Files.readString(directory.resolve("out/a.xini"));
        final CliRun format = CliRun.run(directory, "format", "--check", "out/a.xini");
        final CliRun load = CliRun.run(directory, "check", "out/a.xini");
        assertThat(format.status()).as(format.out() + format.err() + written).isZero();
        assertThat(load.status()).as(load.out() + load.err() + written).isZero();
    }
}
