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
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path-free I/O reason classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IoReasonsTest {

    @Test
    @DisplayName("exception types map to literal path-free reasons")
    void mapsEveryReason() {
        assertAll(
                () -> assertThat(IoReasons.of(new NoSuchFileException("/abs/a"))).isEqualTo("file not found"),
                () -> assertThat(IoReasons.of(new AccessDeniedException("/abs/a"))).isEqualTo("permission denied"),
                () -> assertThat(IoReasons.of(new FileAlreadyExistsException("/abs/a")))
                        .isEqualTo("file already exists"),
                () -> assertThat(IoReasons.of(new ClosedByInterruptException())).isEqualTo("interrupted"),
                () -> assertThat(IoReasons.of(new InterruptedIOException("/abs/a"))).isEqualTo("interrupted"),
                () -> assertThat(IoReasons.of(new FileSystemException("/abs/secret.ini", null,
                        "Device or resource busy"))).isEqualTo("Device or resource busy"),
                () -> assertThat(IoReasons.of(new FileSystemException("/abs/a")))
                        .isEqualTo("I/O error: FileSystemException"),
                () -> assertThat(IoReasons.of(new IOException("/abs/a"))).isEqualTo("I/O error: IOException"),
                () -> assertThatNullPointerException().isThrownBy(() -> IoReasons.of(null))
                        .withMessage("failure"));
    }
}
