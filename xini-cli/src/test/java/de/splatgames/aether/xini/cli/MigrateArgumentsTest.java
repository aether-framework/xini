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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how {@code xini migrate} reads its arguments: the default target, the attached option form and the
 * operand that is no file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MigrateArgumentsTest {

    @Test
    @DisplayName("the default target replaces .ini in any case: APP.INI becomes APP.xini")
    void defaultTargetIgnoresCase(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("APP.INI"), "k = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "APP.INI");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(directory.resolve("APP.xini")).exists(),
                () -> assertThat(directory.resolve("APP.INI.xini")).doesNotExist());
    }

    @Test
    @DisplayName("--profile=value and --output=value are accepted as the driver accepts them")
    void attachedValues(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.ini"), "k = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "--profile=windows", "--output=b.xini", "a.ini");
        final CliRun bad = CliRun.run(directory, "migrate", "--profile=java", "a.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(directory.resolve("b.xini")).exists(),
                () -> assertThat(bad.status()).isEqualTo(2),
                () -> assertThat(bad.err()).contains("XINI7111"));
    }

    @Test
    @DisplayName("the operand - is a usage error: standard input is not read in 0.1.0")
    void dashIsRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("-"), "k = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "-");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7107").contains("standard input"),
                () -> assertThat(directory.resolve("-.xini")).doesNotExist());
    }
}
