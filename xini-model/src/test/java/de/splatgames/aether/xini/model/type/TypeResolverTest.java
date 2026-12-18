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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the declared-type resolution seam and empty implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeResolverTest {

    @Test
    @DisplayName("the empty resolver resolves neither types nor enum variants")
    void noneResolvesNothing() {
        assertAll(
                () -> assertThat(TypeResolver.NONE.resolve("Mode")).isNull(),
                () -> assertThat(TypeResolver.NONE.enumVariants("Mode")).isNull(),
                () -> assertThat(TypeResolver.NONE).hasToString("TypeResolver.NONE"),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeResolver.NONE.resolve(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeResolver.NONE.enumVariants(null)));
    }

    @Test
    @DisplayName("an implementation of resolve inherits absent enum variants")
    void resolveOnlyInheritsEnumDefault() {
        final TypeResolver resolver = new TypeResolver() {
            /*
             * Resolves one fixture type.
             */
            @Nullable
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public XiniType resolve(@NotNull final String name) {
                return "Mode".equals(name) ? XiniType.named(name) : null;
            }
        };
        assertAll(
                () -> assertThat(resolver.resolve("Mode")).isEqualTo(XiniType.named("Mode")),
                () -> assertThat(resolver.enumVariants("Mode")).isNull());
    }
}
