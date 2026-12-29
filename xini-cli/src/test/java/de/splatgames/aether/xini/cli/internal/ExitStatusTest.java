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

package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.driver.ExitCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the numbers and the precedence of {@link ExitStatus}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExitStatusTest {

    @Test
    @DisplayName("the table holds exactly the documented numbers")
    void numbers() {
        assertThat(Arrays.stream(ExitStatus.values()).map(ExitStatus::code).toList())
                .containsExactly(0, 1, 2, 3, 4, 5, 130);
    }

    @Test
    @DisplayName("input errors outrank findings and yield to usage, cancellation, unreadable input and bugs")
    void precedence() {
        assertAll(
                () -> assertThat(ExitStatus.FINDINGS.worst(ExitStatus.INPUT_ERRORS))
                        .isEqualTo(ExitStatus.INPUT_ERRORS),
                () -> assertThat(ExitStatus.INPUT_ERRORS.worst(ExitStatus.SUCCESS)).isEqualTo(ExitStatus.INPUT_ERRORS),
                () -> assertThat(ExitStatus.INPUT_ERRORS.worst(ExitStatus.USAGE)).isEqualTo(ExitStatus.USAGE),
                () -> assertThat(ExitStatus.UNREADABLE.worst(ExitStatus.INPUT_ERRORS))
                        .isEqualTo(ExitStatus.UNREADABLE),
                () -> assertThat(ExitStatus.CANCELLED.worst(ExitStatus.UNREADABLE)).isEqualTo(ExitStatus.UNREADABLE),
                () -> assertThat(ExitStatus.INTERNAL_ERROR.worst(ExitStatus.UNREADABLE))
                        .isEqualTo(ExitStatus.INTERNAL_ERROR));
    }

    @Test
    @DisplayName("every driver status keeps its number")
    void driverStatuses() {
        for (final ExitCode driven : ExitCode.values()) {
            assertThat(ExitStatus.of(driven).code()).as(driven.name()).isEqualTo(driven.code());
        }
    }
}
