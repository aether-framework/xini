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

package de.splatgames.aether.xini.store.io;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies outcome accessors and bounded string forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WriteOutcomeTest {

    @Test
    @DisplayName("written outcomes expose a fingerprint without failure details")
    void writtenAccessors() {
        final FileFingerprint fingerprint = FileFingerprint.of(new byte[0]);
        final WriteOutcome outcome = WriteOutcome.written(WriteOutcome.Status.WRITTEN, Path.of("/secret/app.ini"),
                fingerprint, 1, null);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(outcome.failure()).isNull(),
                () -> assertThat(outcome.isWritten()).isTrue(),
                () -> assertThat(outcome.fingerprint()).isSameAs(fingerprint),
                () -> assertThat(outcome.attempts()).isEqualTo(1),
                () -> assertThat(outcome.targetUntouched()).isFalse(),
                () -> assertThat(outcome.leftover()).isNull(),
                () -> assertThat(outcome.reason()).isNull(),
                () -> assertThat(outcome.cause()).isNull(),
                () -> assertThat(outcome).hasToString("WriteOutcome[WRITTEN, attempts=1]"));
    }

    @Test
    @DisplayName("failed outcomes expose their category cause and path-free string")
    void failedAccessors() {
        final IOException cause = new IOException("private path");
        final Path leftover = Path.of("/secret/.xini-temp");
        final WriteOutcome outcome = WriteOutcome.failed(WriteOutcome.Failure.REPLACE_REFUSED,
                Path.of("/secret/app.ini"), 5, true, leftover, "permission denied", cause);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.FAILED),
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.REPLACE_REFUSED),
                () -> assertThat(outcome.isWritten()).isFalse(),
                () -> assertThat(outcome.fingerprint()).isNull(),
                () -> assertThat(outcome.targetUntouched()).isTrue(),
                () -> assertThat(outcome.leftover()).isSameAs(leftover),
                () -> assertThat(outcome.reason()).isEqualTo("permission denied"),
                () -> assertThat(outcome.cause()).isSameAs(cause),
                () -> assertThat(outcome).hasToString(
                        "WriteOutcome[FAILED REPLACE_REFUSED, attempts=5: permission denied]"),
                () -> assertThat(outcome.toString()).doesNotContain("/secret", "private path"));
    }
}
