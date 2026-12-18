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

package de.splatgames.aether.xini.format.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic physical line-separator selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineEndingsTest {

    @Test
    @DisplayName("preserve selects the first complete source terminator")
    void preservesFirstTerminator() {
        assertThat(LineEndings.first("a\r\nb\nc\r")).isEqualTo("\r\n");
        assertThat(LineEndings.first("a\nb\r\n")).isEqualTo("\n");
        assertThat(LineEndings.first("a\rb\n")).isEqualTo("\r");
        assertThat(LineEndings.first("none")).isEqualTo("\n");
    }

    @Test
    @DisplayName("explicit separators ignore source terminators and null preserves them")
    void honorsExplicitSeparator() {
        assertThat(LineEndings.choose("\n", "\r\n")).isEqualTo("\n");
        assertThat(LineEndings.choose("\r\n", "\n")).isEqualTo("\r\n");
        assertThat(LineEndings.choose("\r", "\n")).isEqualTo("\r");
        assertThat(LineEndings.choose(null, "a\r\nb")).isEqualTo("\r\n");
    }

    @Test
    @DisplayName("selection rejects null input and unsupported separators")
    void rejectsInvalidArguments() {
        assertThatNullPointerException().isThrownBy(() -> LineEndings.choose("\n", null));
        assertThatNullPointerException().isThrownBy(() -> LineEndings.first(null));
        assertThatIllegalArgumentException().isThrownBy(() -> LineEndings.choose("invalid", ""));
    }
}
