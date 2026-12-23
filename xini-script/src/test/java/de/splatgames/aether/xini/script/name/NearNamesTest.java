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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies which names count as a likely spelling mistake and which do not.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class NearNamesTest {

    @ParameterizedTest
    @CsvSource({
            "cuont, count",
            "mxa, max",
            "limt, limit",
            "to_strng, to_string",
            "MXA, MAX",
            "Count, count",
            "X, x",
            "ID, id"
    })
    @DisplayName("a name that differs by a slip of the fingers is found")
    void findsSlips(@NotNull final String wrong, @NotNull final String right) {
        assertThat(NearNames.closest(wrong, List.of("elsewhere", right))).isEqualTo(right);
    }

    @ParameterizedTest
    @CsvSource({
            "a, b",
            "a, ab",
            "ab, b",
            "ab, ac",
            "abc, ab",
            "null, None",
            "banana, count",
            "count, count"
    })
    @DisplayName("a name that is short, far away or the same is not offered")
    void offersNothingElse(@NotNull final String wrong, @NotNull final String other) {
        assertThat(NearNames.closest(wrong, List.of(other))).isNull();
    }

    @Test
    @DisplayName("the closest candidate wins, and the first one among equals")
    void prefersTheClosest() {
        assertThat(NearNames.closest("counter", List.of("carnter", "countr", "countem"))).isEqualTo("countr");
        assertThat(NearNames.closest("abcd", List.of("abce", "abcf"))).isEqualTo("abce");
    }

    @Test
    @DisplayName("an empty name and an empty list have no closest name")
    void acceptsNothing() {
        assertThat(NearNames.closest("", List.of("a"))).isNull();
        assertThat(NearNames.closest("name", List.of())).isNull();
        assertThat(NearNames.help("name", List.of())).isNull();
    }

    @Test
    @DisplayName("only the first 256 candidates are compared")
    void boundsTheSearch() {
        final Stream<String> before = IntStream.range(0, 255).mapToObj(index -> "zz" + index + "zzzzzz");
        assertThat(NearNames.closest("cuont", Stream.concat(before, Stream.of("count")).toList())).isEqualTo("count");

        final Stream<String> more = IntStream.range(0, 256).mapToObj(index -> "zz" + index + "zzzzzz");
        assertThat(NearNames.closest("cuont", Stream.concat(more, Stream.of("count")).toList())).isNull();
    }

    @Test
    @DisplayName("the help is a question with the name")
    void asksAQuestion() {
        assertThat(NearNames.help("cuont", List.of("count"))).isEqualTo("did you mean `count`?");
        assertThat(NearNames.question("a.b")).isEqualTo("did you mean `a.b`?");
    }

    @Test
    @DisplayName("null is refused")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> NearNames.closest(null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> NearNames.closest("a", null));
        assertThatNullPointerException().isThrownBy(() -> NearNames.question(null));
    }
}
