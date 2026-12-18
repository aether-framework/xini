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

package de.splatgames.aether.xini.model.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unresolved type annotation spelling and limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeRefTest {

    @Test
    @DisplayName("canonical text retains names qualification arguments and optional markers")
    void canonicalTexts() {
        assertAll(
                () -> assertThat(TypeRef.named("int")).hasToString("int"),
                () -> assertThat(TypeRef.qualified("app.base", "Ticks")).hasToString("app.base::Ticks"),
                () -> assertThat(TypeRef.listOf(TypeRef.listOf(TypeRef.named("i32"))))
                        .hasToString("List<List<i32>>"),
                () -> assertThat(TypeRef.mapOf(TypeRef.named("string"), TypeRef.named("Ticks").optional()))
                        .hasToString("Map<string, Ticks?>"),
                () -> assertThat(TypeRef.named("int").optional().optional()).hasToString("int??"));
    }

    @Test
    @DisplayName("optional markers clamp at two and spelling defines equality")
    void equalityUsesCanonicalText() {
        final TypeRef clamped = TypeRef.named("int").optional().optional().optional();
        assertAll(
                () -> assertThat(clamped.optionalMarks()).isEqualTo(2),
                () -> assertThat(clamped.optional()).isSameAs(clamped),
                () -> assertThat(TypeRef.named("i32")).isNotEqualTo(TypeRef.named("int")),
                () -> assertThat(TypeRef.named("i32").hashCode()).isNotEqualTo(TypeRef.named("int").hashCode()),
                () -> assertThat(TypeRef.qualified("app.base", "Ticks")).isNotEqualTo(TypeRef.named("Ticks")),
                () -> assertThat(TypeRef.qualified("app.base", "Ticks").hashCode())
                        .isNotEqualTo(TypeRef.named("Ticks").hashCode()),
                () -> assertThat(TypeRef.named("int").arguments()).isEmpty(),
                () -> assertThatThrownBy(() -> TypeRef.listOf(TypeRef.named("int")).arguments()
                        .add(TypeRef.named("long"))).isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("name parts reject punctuation blanks controls formats and malformed scalars")
    void rejectsExcludedCharacters() {
        assertAll(
                () -> assertThatThrownBy(() -> TypeRef.named("")).hasMessage("name is empty"),
                () -> assertThatThrownBy(() -> TypeRef.named("a<b")).hasMessageContaining("U+003C"),
                () -> assertThatThrownBy(() -> TypeRef.named("a b")).hasMessageContaining("U+0020"),
                () -> assertThatThrownBy(() -> TypeRef.named("a\tb")).hasMessageContaining("U+0009"),
                () -> assertThatThrownBy(() -> TypeRef.qualified("m", "a:b")).hasMessageContaining("U+003A"),
                () -> assertThatThrownBy(() -> TypeRef.named("a" + Character.toString(0x202E) + "b"))
                        .hasMessageContaining("U+202E"),
                () -> assertThatThrownBy(() -> TypeRef.named("\uD800")).hasMessageContaining("unpaired surrogate"),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeRef.named(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeRef.qualified(null, "T")));
    }

    @Test
    @DisplayName("type annotation nesting stops at 512")
    void depthStopsAtCeiling() {
        final TypeRef[] current = {TypeRef.named("int")};
        for (int depth = 0; depth < 512; depth++) {
            current[0] = TypeRef.listOf(current[0]);
        }
        assertAll(
                () -> assertThat(current[0].depth()).isEqualTo(512),
                () -> assertThatThrownBy(() -> TypeRef.listOf(current[0]))
                        .hasMessage("a type annotation nests at most 512 levels"),
                () -> assertThatThrownBy(() -> TypeRef.mapOf(current[0], current[0]))
                        .hasMessage("a type annotation nests at most 512 levels"));
    }

    @Test
    @DisplayName("canonical annotation text accepts a map at the exact text limit")
    void canonicalTextAcceptsMapAtLimit() {
        final TypeRef reference = TypeRef.mapOf(TypeRef.named("k"), TypeRef.named("x".repeat(999_992)));
        assertAll(
                () -> assertThat(reference.toString()).hasSize(1_000_000),
                () -> assertThatThrownBy(() -> TypeRef.mapOf(TypeRef.named("k"), TypeRef.named("x".repeat(999_993))))
                        .hasMessage("a type annotation text is at most 1000000 UTF-16 units"));
    }

    @Test
    @DisplayName("canonical annotation text stops before shared generic children expand exponentially")
    void canonicalTextIsBoundedBeforeConstruction() {
        final TypeRef[] current = {TypeRef.named("a")};
        for (int depth = 0; depth < 16; depth++) {
            current[0] = TypeRef.mapOf(current[0], current[0]);
        }
        final TypeRef largest = current[0];
        assertThatThrownBy(() -> TypeRef.mapOf(largest, largest))
                .hasMessage("a type annotation text is at most 1000000 UTF-16 units");
    }
}
