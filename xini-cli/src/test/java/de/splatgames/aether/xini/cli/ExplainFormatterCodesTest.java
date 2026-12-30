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
 * Verifies that {@code xini explain} has a text for the codes with which the formatter says what it kept.
 *
 * <p>These codes are information, so nothing forces an explanation for them. A user meets them in the output of
 * {@code xini format} and in an editor all the same, and asks what they mean.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExplainFormatterCodesTest {

    @Test
    @DisplayName("the formatter's information codes print their explanation and exit 0")
    void informationCodesAreExplained(@TempDir @NotNull final Path directory) {
        for (final String code : List.of("XINI7000", "XINI7006", "XINI7008")) {
            final CliRun run = CliRun.run(directory, "explain", code);
            assertAll(code,
                    () -> assertThat(run.status()).isZero(),
                    () -> assertThat(run.out()).startsWith("# " + code + "\n"),
                    () -> assertThat(run.err()).isEmpty());
        }
    }
}
