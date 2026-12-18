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

package de.splatgames.aether.xini.model.header;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies script-mode ordering and keyword conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptModeTest {

    @Test
    @DisplayName("script modes have the strictness declaration order")
    void declarationOrderAndStricterTable() {
        assertAll(
                () -> assertThat(ScriptMode.values()).containsExactly(
                        ScriptMode.DENY, ScriptMode.TEXT, ScriptMode.ALLOW),
                () -> assertThat(ScriptMode.stricter(ScriptMode.DENY, ScriptMode.DENY))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.stricter(ScriptMode.DENY, ScriptMode.TEXT))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.stricter(ScriptMode.DENY, ScriptMode.ALLOW))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.stricter(ScriptMode.TEXT, ScriptMode.DENY))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.stricter(ScriptMode.TEXT, ScriptMode.TEXT))
                        .isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ScriptMode.stricter(ScriptMode.TEXT, ScriptMode.ALLOW))
                        .isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ScriptMode.stricter(ScriptMode.ALLOW, ScriptMode.DENY))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.stricter(ScriptMode.ALLOW, ScriptMode.TEXT))
                        .isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ScriptMode.stricter(ScriptMode.ALLOW, ScriptMode.ALLOW))
                        .isEqualTo(ScriptMode.ALLOW));
    }

    @Test
    @DisplayName("keywords match exactly without trimming or case folding")
    void keywordsMatchExactly() {
        assertAll(
                () -> assertThat(ScriptMode.DENY.keyword()).isEqualTo("deny"),
                () -> assertThat(ScriptMode.TEXT.keyword()).isEqualTo("text"),
                () -> assertThat(ScriptMode.ALLOW.keyword()).isEqualTo("allow"),
                () -> assertThat(ScriptMode.ofKeyword("deny")).isEqualTo(ScriptMode.DENY),
                () -> assertThat(ScriptMode.ofKeyword("text")).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ScriptMode.ofKeyword("allow")).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(ScriptMode.ofKeyword("ALLOW")).isNull(),
                () -> assertThat(ScriptMode.ofKeyword(" allow")).isNull(),
                () -> assertThat(ScriptMode.ofKeyword("")).isNull());
    }

    @Test
    @DisplayName("script-mode operations reject null arguments by name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptMode.stricter(null, ScriptMode.DENY)).withMessage("first"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptMode.stricter(ScriptMode.DENY, null)).withMessage("second"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptMode.ofKeyword(null)).withMessage("keyword"));
    }
}
