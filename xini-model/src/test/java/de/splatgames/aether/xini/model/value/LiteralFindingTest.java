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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finding vocabulary, component presence and masked rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralFindingTest {

    @Test
    @DisplayName("finding names stay aligned with the eight diagnostic bindings")
    void kindNames() {
        assertThat(List.of(LiteralFinding.Kind.values()).stream().map(Enum::name))
                .containsExactly("NUMBER_OUT_OF_RANGE", "LOWERCASE_LONG_SUFFIX", "DOUBLE_SUFFIX_LOOKS_LIKE_UNIT",
                        "NEAR_LITERAL", "INVALID_DATE_TIME", "FRACTIONAL_BASE_UNIT", "COMMENT_LIKE_VALUE",
                        "DECIMAL_KILOBYTE");
    }

    @Test
    @DisplayName("a finding rejects a null kind")
    void rejectsNullKind() {
        assertThatThrownBy(() -> new LiteralFinding(null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("kind");
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("invalidComponents")
    @DisplayName("each finding validates required and forbidden components")
    void validatesPresence(@NotNull final LiteralFinding.Kind kind, @Nullable final String subject,
                           @Nullable final String detail, @NotNull final String message) {
        assertThatThrownBy(() -> new LiteralFinding(kind, subject, detail))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    @Test
    @DisplayName("record equality observes details while rendering omits them")
    void equalityAndRendering() {
        final LiteralFinding first = new LiteralFinding(LiteralFinding.Kind.NEAR_LITERAL, "a size", "10MB");
        final LiteralFinding second = new LiteralFinding(LiteralFinding.Kind.NEAR_LITERAL, "a size", "10KB");

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("LiteralFinding[kind=NEAR_LITERAL]")
                        .doesNotContain("10MB", "a size"));
    }

    /**
     * Supplies both invalid component-presence combinations for every kind.
     *
     * @return invalid constructor arguments and their messages
     */
    @NotNull
    private static Stream<Arguments> invalidComponents() {
        return Stream.of(
                Arguments.of(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, null, null,
                        "NUMBER_OUT_OF_RANGE needs a subject"),
                Arguments.of(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, "an integer", "detail",
                        "NUMBER_OUT_OF_RANGE takes no detail"),
                Arguments.of(LiteralFinding.Kind.LOWERCASE_LONG_SUFFIX, "subject", null,
                        "LOWERCASE_LONG_SUFFIX takes no subject"),
                Arguments.of(LiteralFinding.Kind.LOWERCASE_LONG_SUFFIX, null, "detail",
                        "LOWERCASE_LONG_SUFFIX takes no detail"),
                Arguments.of(LiteralFinding.Kind.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, "subject", "30.0",
                        "DOUBLE_SUFFIX_LOOKS_LIKE_UNIT takes no subject"),
                Arguments.of(LiteralFinding.Kind.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, null, null,
                        "DOUBLE_SUFFIX_LOOKS_LIKE_UNIT needs a detail"),
                Arguments.of(LiteralFinding.Kind.NEAR_LITERAL, null, "true", "NEAR_LITERAL needs a subject"),
                Arguments.of(LiteralFinding.Kind.NEAR_LITERAL, "a boolean", null, "NEAR_LITERAL needs a detail"),
                Arguments.of(LiteralFinding.Kind.INVALID_DATE_TIME, null, null,
                        "INVALID_DATE_TIME needs a subject"),
                Arguments.of(LiteralFinding.Kind.INVALID_DATE_TIME, "date", "detail",
                        "INVALID_DATE_TIME takes no detail"),
                Arguments.of(LiteralFinding.Kind.FRACTIONAL_BASE_UNIT, null, null,
                        "FRACTIONAL_BASE_UNIT needs a subject"),
                Arguments.of(LiteralFinding.Kind.FRACTIONAL_BASE_UNIT, "bytes", "detail",
                        "FRACTIONAL_BASE_UNIT takes no detail"),
                Arguments.of(LiteralFinding.Kind.COMMENT_LIKE_VALUE, "subject", ";",
                        "COMMENT_LIKE_VALUE takes no subject"),
                Arguments.of(LiteralFinding.Kind.COMMENT_LIKE_VALUE, null, null,
                        "COMMENT_LIKE_VALUE needs a detail"));
    }
}
