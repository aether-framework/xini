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

import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded lexical path resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexicalPathTest {

    @Test
    @DisplayName("every lexical outcome is distinguished in rule order")
    void distinguishesOutcomes() {
        assertAll(
                () -> assertThat(LexicalPath.resolve(List.of(), "").outcome()).isEqualTo(LexicalPath.Outcome.EMPTY),
                () -> assertThat(LexicalPath.resolve(List.of(), "a\0b").outcome()).isEqualTo(LexicalPath.Outcome.NUL),
                () -> assertThat(LexicalPath.resolve(List.of(), "a\\b").outcome())
                        .isEqualTo(LexicalPath.Outcome.BACKSLASH),
                () -> assertThat(LexicalPath.resolve(List.of(), "/a").outcome())
                        .isEqualTo(LexicalPath.Outcome.ABSOLUTE),
                () -> assertThat(LexicalPath.resolve(List.of(), "a//b").outcome())
                        .isEqualTo(LexicalPath.Outcome.EMPTY_SEGMENT),
                () -> assertThat(LexicalPath.resolve(List.of(), "../a").outcome())
                        .isEqualTo(LexicalPath.Outcome.ESCAPES),
                () -> assertThat(LexicalPath.resolve(List.of(), "d/..").outcome())
                        .isEqualTo(LexicalPath.Outcome.NO_NAME),
                () -> assertThat(LexicalPath.resolve(List.of("d"), "../../x").outcome())
                        .isEqualTo(LexicalPath.Outcome.ESCAPES));
    }

    @Test
    @DisplayName("dot and parent segments normalize without changing ordinary names")
    void normalizesWithinRoot() {
        assertAll(
                () -> assertThat(LexicalPath.resolve(List.of(), "a/./b").path()).isEqualTo("a/b"),
                () -> assertThat(LexicalPath.resolve(List.of(), "a/../b").path()).isEqualTo("b"),
                () -> assertThat(LexicalPath.resolve(List.of("d"), "../x").path()).isEqualTo("x"),
                () -> assertThat(LexicalPath.resolve(List.of(), "c:/x").path()).isEqualTo("c:/x"),
                () -> assertThatThrownBy(() -> LexicalPath.resolve(List.of(), "..").path())
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("one hundred thousand segments resolve iteratively")
    void resolvesDeepRequestIteratively() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final String request = "a/../".repeat(50_000) + "file.xini";
            assertThat(LexicalPath.resolve(List.of(), request).path()).isEqualTo("file.xini");
        });
    }
}
