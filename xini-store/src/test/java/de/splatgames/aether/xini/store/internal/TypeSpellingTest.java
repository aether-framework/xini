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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how type annotations are spelled.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeSpellingTest {

    /**
     * Naming function for types without a quantity, which fails when it is called.
     */
    @NotNull
    private static final Function<XiniType, String> NO_QUANTITY = type -> {
        throw new IllegalArgumentException("no quantity type expected");
    };

    @Test
    @DisplayName("built-in types are spelled by name, optional types with a question mark")
    void builtIns() {
        assertAll(
                () -> assertThat(TypeSpelling.spell(XiniType.INT, NO_QUANTITY)).isEqualTo("int"),
                () -> assertThat(TypeSpelling.spell(XiniType.BIGINT.optional(), NO_QUANTITY)).isEqualTo("bigint?"),
                () -> assertThat(TypeSpelling.spell(XiniType.OFFSET_DATETIME, NO_QUANTITY))
                        .isEqualTo("offsetdatetime"));
    }

    @Test
    @DisplayName("lists and maps nest, each level with its own optional mark")
    void composites() {
        assertAll(
                () -> assertThat(TypeSpelling.spell(XiniType.listOf(XiniType.INT), NO_QUANTITY))
                        .isEqualTo("List<int>"),
                () -> assertThat(TypeSpelling.spell(XiniType.mapOf(XiniType.listOf(XiniType.INT).optional())
                        .optional(), NO_QUANTITY)).isEqualTo("Map<string, List<int>?>?"));
    }

    @Test
    @DisplayName("a list nested 100 deep is spelled with a loop")
    void deepNesting() {
        XiniType type = XiniType.INT;
        for (int level = 0; level < 100; level++) {
            type = XiniType.listOf(type);
        }
        assertThat(TypeSpelling.spell(type, NO_QUANTITY))
                .isEqualTo("List<".repeat(100) + "int" + ">".repeat(100));
    }

    @Test
    @DisplayName("a quantity type is spelled under the supplied name; a refusal of the naming function is passed on")
    void quantityNames() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        final Function<XiniType, String> names = type -> type.equals(ticks) ? "app.game::Ticks" : "wrong";
        assertAll(
                () -> assertThat(TypeSpelling.spell(ticks.optional(), names)).isEqualTo("app.game::Ticks?"),
                () -> assertThat(TypeSpelling.spell(XiniType.mapOf(XiniType.listOf(ticks)), names))
                        .isEqualTo("Map<string, List<app.game::Ticks>>"),
                () -> assertThatThrownBy(() -> TypeSpelling.spell(ticks, NO_QUANTITY))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("null arguments and a null name are rejected")
    void rejectsNull() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> TypeSpelling.spell(null, NO_QUANTITY))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeSpelling.spell(ticks, null))
                        .withMessage("quantityName"),
                () -> assertThatNullPointerException().isThrownBy(() -> TypeSpelling.spell(ticks, type -> null))
                        .withMessage("quantity name"));
    }
}
