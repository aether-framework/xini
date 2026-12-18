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

package de.splatgames.aether.xini.model.load.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the reasons that a failed read gives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReadReasonsTest {

    @Test
    @DisplayName("a directory gets a fixed reason and leaks neither the operating system text nor a class name")
    void directoryHasAFixedReason() {
        assertThat(ReadReasons.of("IOException: Is a directory")).isEqualTo("is a directory");
    }

    @Test
    @DisplayName("any other exception gets one fixed reason, whatever the operating system said")
    void otherFailuresHaveAFixedReason() {
        assertThat(ReadReasons.of("FileSystemException: /srv/secret/path: Input/output error"))
                .isEqualTo("I/O error");
        assertThat(ReadReasons.of("UncheckedIOException")).isEqualTo("I/O error");
    }

    @Test
    @DisplayName("a fixed phrase of the loader is kept")
    void fixedPhrasesAreKept() {
        assertThat(ReadReasons.of("no such file")).isEqualTo("no such file");
        assertThat(ReadReasons.of("access denied")).isEqualTo("access denied");
        assertThat(ReadReasons.of("resource access is not permitted")).isEqualTo("resource access is not permitted");
    }
}
