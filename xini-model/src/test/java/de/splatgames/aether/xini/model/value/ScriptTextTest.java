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

package de.splatgames.aether.xini.model.value;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies retained script source and location masking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptTextTest {

    @Test
    @DisplayName("script text retains source and location but toString reports length only")
    void retainsSourceWithoutRenderingIt() {
        final String marker = "private-script-marker";
        final ScriptText script = ScriptText.of(marker, "app.xini", 7, 16);
        assertAll(
                () -> assertThat(script.source()).isEqualTo(marker),
                () -> assertThat(script.file()).isEqualTo("app.xini"),
                () -> assertThat(script.line()).isEqualTo(7),
                () -> assertThat(script.column()).isEqualTo(16),
                () -> assertThat(script).hasToString("ScriptText[app.xini:7:16, 21 chars]"),
                () -> assertThat(script.toString()).doesNotContain(marker));
    }

    @Test
    @DisplayName("script summary abbreviates a long file display name")
    void summaryBoundsFileName() {
        assertThat(ScriptText.of("", "x".repeat(5_000), 1, 1).toString()).hasSizeLessThan(128);
    }

    @Test
    @DisplayName("empty script source is legal")
    void acceptsEmptySource() {
        assertThat(ScriptText.of("", "app.xini", 1, 1).source()).isEmpty();
    }

    @Test
    @DisplayName("file and source are required and coordinates are one based")
    void validatesLocation() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptText.of(null, "a", 1, 1)),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptText.of("", null, 1, 1)),
                () -> assertThatThrownBy(() -> ScriptText.of("", "", 1, 1)).hasMessage("file is empty"),
                () -> assertThatThrownBy(() -> ScriptText.of("", "a", 0, 1))
                        .hasMessage("line must be at least 1, got 0"),
                () -> assertThatThrownBy(() -> ScriptText.of("", "a", 1, 0))
                        .hasMessage("column must be at least 1, got 0"));
    }

    @Test
    @DisplayName("equality and hashing include every field")
    void equalityIncludesAllFields() {
        final ScriptText first = ScriptText.of("x", "app.xini", 1, 2);
        final ScriptText same = ScriptText.of("x", "app.xini", 1, 2);
        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(first).isNotEqualTo(ScriptText.of("y", "app.xini", 1, 2)),
                () -> assertThat(first.hashCode()).isNotEqualTo(ScriptText.of("y", "app.xini", 1, 2).hashCode()),
                () -> assertThat(first).isNotEqualTo(ScriptText.of("x", "other.xini", 1, 2)),
                () -> assertThat(first.hashCode())
                        .isNotEqualTo(ScriptText.of("x", "other.xini", 1, 2).hashCode()),
                () -> assertThat(first).isNotEqualTo(ScriptText.of("x", "app.xini", 2, 2)));
    }
}
