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

package de.splatgames.aether.xini.store.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded path rendering at UTF-16 boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BoundedTest {

    @Test
    @DisplayName("long path text is bounded to one hundred UTF-16 units")
    void boundsLongPaths() {
        final String shortPath = "a.b";
        final String longPath = "x".repeat(200);

        assertAll(
                () -> assertThat(Bounded.path(shortPath)).isSameAs(shortPath),
                () -> assertThat(Bounded.path(longPath)).hasSize(100).endsWith("...")
                        .isEqualTo("x".repeat(97) + "..."));
    }

    @Test
    @DisplayName("path truncation never splits a surrogate pair")
    void keepsSurrogatePairOutsideCut() {
        final String text = "x".repeat(96) + "😀" + "y".repeat(20);
        final String bounded = Bounded.path(text);

        assertAll(
                () -> assertThat(bounded).isEqualTo("x".repeat(96) + "..."),
                () -> assertThat(bounded).hasSize(99),
                () -> assertThat(Character.isSurrogate(bounded.charAt(bounded.length() - 4))).isFalse());
    }

    @Test
    @DisplayName("null path text is rejected")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> Bounded.path(null)).withMessage("text");
    }
}
