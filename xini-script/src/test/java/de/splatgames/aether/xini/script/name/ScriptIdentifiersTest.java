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
package de.splatgames.aether.xini.script.name;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies script identifier classification and normalization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptIdentifiersTest {

    @Test
    @DisplayName("classifies complete Unicode script identifiers")
    void classifiesIdentifiers() {
        assertThat(new boolean[]{ScriptIdentifiers.isIdentifier("_x"), ScriptIdentifiers.isIdentifier("x1"),
                ScriptIdentifiers.isIdentifier("über"), ScriptIdentifiers.isIdentifier("match"),
                ScriptIdentifiers.isIdentifier("𝓐"), ScriptIdentifiers.isIdentifier(""),
                ScriptIdentifiers.isIdentifier("_"), ScriptIdentifiers.isIdentifier("my-fn"),
                ScriptIdentifiers.isIdentifier("1st"), ScriptIdentifiers.isIdentifier("a b"),
                ScriptIdentifiers.isIdentifier("\uD800")})
                .containsExactly(true, true, true, true, true, false, false, false, false, false, false);
    }

    @Test
    @DisplayName("normalization preserves NFC identity and composes decomposed text")
    void normalizesToNfc() {
        final String normalized = "café";
        assertThat(ScriptIdentifiers.normalize(normalized)).isSameAs(normalized);
        assertThat(ScriptIdentifiers.normalize("café")).isEqualTo("café");
        assertThat(ScriptIdentifiers.isNormalized("café")).isFalse();
    }

    @Test
    @DisplayName("public operations reject null")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> ScriptIdentifiers.isIdentifier(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> ScriptIdentifiers.isNormalized(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> ScriptIdentifiers.normalize(null)).withMessage("text");
    }
}
