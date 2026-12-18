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

package de.splatgames.aether.xini.syntax.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies complete bare-name classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NameShapeTest {

    @Test
    @DisplayName("accepts the complete bare-name production")
    void acceptsBareNames() {
        assertThat(new String[]{"my_key", "myKey", "my-key", "größe", "_tmp", "2fa", "x1", "a-", "a·b"})
                .allMatch(NameShape::isBareName);
    }

    @Test
    @DisplayName("rejects punctuation, blanks, controls and unpaired surrogates")
    void rejectsOtherShapes() {
        assertThat(new String[]{"-x", "a b", "a/b", "a:b", "*.md", "a@b", "a+b", "a.b", "",
                "\uD83D", "a" + Character.toString(0x202E) + "b", "a b"})
                .noneMatch(NameShape::isBareName);
    }

    @Test
    @DisplayName("rejects a null name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> NameShape.isBareName(null)).withMessage("text");
    }
}
