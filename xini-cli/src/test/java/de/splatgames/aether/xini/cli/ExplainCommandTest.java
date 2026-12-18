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

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that {@code xini explain} answers XINI and framework codes through the driver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplainCommandTest {

    @Test
    @DisplayName("syntax, model, command-line and framework codes print their explanation and exit 0")
    void knownCodesAreExplained(@TempDir @NotNull final Path directory) {
        for (final String code : List.of("XINI0001", "XINI1102", "XINI7100", "AN0891")) {
            final CliRun run = CliRun.run(directory, "explain", code);
            assertAll(code,
                    () -> assertThat(run.status()).isZero(),
                    () -> assertThat(run.out()).startsWith("# " + code + "\n"),
                    () -> assertThat(run.err()).isEmpty());
        }
    }

    @Test
    @DisplayName("script and runtime codes print their explanation and exit 0")
    void scriptAndRuntimeCodesAreExplained(@TempDir @NotNull final Path directory) {
        for (final String code : List.of("XINI2201", "XINI3002", "XINI3015")) {
            final CliRun run = CliRun.run(directory, "explain", code);
            assertAll(code,
                    () -> assertThat(run.status()).isZero(),
                    () -> assertThat(run.out()).startsWith("# " + code + "\n"),
                    () -> assertThat(run.err()).isEmpty());
        }
    }

    @Test
    @DisplayName("a lower-case code is explained like its upper-case form")
    void lowerCaseCodeIsExplained(@TempDir @NotNull final Path directory) {
        final CliRun lower = CliRun.run(directory, "explain", "xini0001");
        final CliRun upper = CliRun.run(directory, "explain", "XINI0001");
        assertAll(
                () -> assertThat(lower.status()).isZero(),
                () -> assertThat(lower.out()).isEqualTo(upper.out()).startsWith("# XINI0001\n"));
    }

    @Test
    @DisplayName("an unknown code reports AN0891 and exits 2")
    void unknownCodeIsUsageError(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "explain", "XINI9999");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.out()).isEmpty(),
                () -> assertThat(run.err()).contains("AN0891").contains("XINI9999"));
    }

    @Test
    @DisplayName("check --explain takes the same path as explain")
    void checkExplainIsTheSamePath(@TempDir @NotNull final Path directory) {
        final CliRun viaCheck = CliRun.run(directory, "check", "--explain", "XINI7101");
        final CliRun viaExplain = CliRun.run(directory, "explain", "XINI7101");
        assertAll(
                () -> assertThat(viaCheck.status()).isZero(),
                () -> assertThat(viaCheck).isEqualTo(viaExplain));
    }

    @Test
    @DisplayName("the --explain hint that check prints works as a command")
    void explainOptionIsAnAliasOfExplain(@TempDir @NotNull final Path directory) {
        final CliRun viaExplain = CliRun.run(directory, "explain", "XINI1102");
        final CliRun viaOption = CliRun.run(directory, "--explain", "XINI1102");
        final CliRun viaEquals = CliRun.run(directory, "--explain=XINI1102");
        final CliRun unknown = CliRun.run(directory, "--explain", "XINI9999");
        assertAll(
                () -> assertThat(viaExplain.status()).isZero(),
                () -> assertThat(viaExplain.out()).startsWith("# XINI1102\n"),
                () -> assertThat(viaOption).isEqualTo(viaExplain),
                () -> assertThat(viaEquals).isEqualTo(viaExplain),
                () -> assertThat(unknown.status()).isEqualTo(2),
                () -> assertThat(unknown.err()).contains("AN0891"));
    }

    @Test
    @DisplayName("--explain without exactly one code reports XINI7102 and exits 2")
    void explainOptionArity(@TempDir @NotNull final Path directory) {
        final CliRun none = CliRun.run(directory, "--explain");
        final CliRun two = CliRun.run(directory, "--explain", "XINI0001", "XINI0002");
        final CliRun extra = CliRun.run(directory, "--explain=XINI0001", "XINI0002");
        assertAll(
                () -> assertThat(none.status()).isEqualTo(2),
                () -> assertThat(none.err()).contains("XINI7102").contains("found 0"),
                () -> assertThat(two.status()).isEqualTo(2),
                () -> assertThat(two.err()).contains("XINI7102").contains("found 2"),
                () -> assertThat(extra.status()).isEqualTo(2),
                () -> assertThat(extra.err()).contains("XINI7102").contains("found 2"),
                () -> assertThat(none.out() + two.out() + extra.out()).isEmpty());
    }

    @Test
    @DisplayName("an option that only starts like --explain stays an unknown command")
    void explainCacheIsNoAlias(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "--explain-cache");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7100"));
    }

    @Test
    @DisplayName("the explanation of an unknown command lists every command")
    void unknownCommandExplanationListsEveryCommand(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "explain", "XINI7100");
        for (final String command : List.of("`check`", "`format`", "`migrate`", "`export`", "`explain`", "`help`")) {
            assertThat(run.out()).as(command).contains(command);
        }
    }
}
