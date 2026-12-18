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

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies symmetric homogeneous element typing and exact numeric adaptation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ElementTypingTest {

    @Test
    @DisplayName("adaptable integer siblings select the smallest common family")
    void joinsIntegers() {
        final ElementTyping.Shape ints = ElementTyping.join(shape("1"), shape("2147483647"));
        final ElementTyping.Shape longs = ElementTyping.join(shape("1"), shape("2147483648"));
        final ElementTyping.Shape unsigned = ElementTyping.join(shape("9223372036854775808"), shape("1"));

        assertAll(
                () -> assertThat(ints).isNotNull().extracting(ElementTyping.Shape::type)
                        .isEqualTo(XiniType.INT),
                () -> assertThat(longs).isNotNull().extracting(ElementTyping.Shape::type)
                        .isEqualTo(XiniType.LONG),
                () -> assertThat(unsigned).isNotNull().extracting(ElementTyping.Shape::type)
                        .isEqualTo(XiniType.sized(64, false)));
    }

    @Test
    @DisplayName("disjoint integer bounds have no common inferred type")
    void rejectsDisjointIntegerFamilies() {
        assertAll(
                () -> assertThat(ElementTyping.join(shape("-1"), shape("9223372036854775808"))).isNull(),
                () -> assertThat(ElementTyping.join(shape("9223372036854775808"), shape("-1"))).isNull(),
                () -> assertThat(ElementTyping.join(shape("-1"), shape("18446744073709551615"))).isNull());
    }

    @Test
    @DisplayName("numeric joins are symmetric and preserve exactness")
    void joinsNumericsSymmetrically() {
        final ElementTyping.Shape integer = shape("16");
        final ElementTyping.Shape real = shape("1.5");

        assertAll(
                () -> assertThat(ElementTyping.join(integer, real))
                        .isEqualTo(ElementTyping.join(real, integer)),
                () -> assertThat(ElementTyping.join(integer, real)).isNotNull()
                        .extracting(ElementTyping.Shape::type).isEqualTo(XiniType.DOUBLE),
                () -> assertThat(ElementTyping.join(shape("9007199254740993"), real)).isNull());
    }

    @Test
    @DisplayName("fixed numeric siblings accept only the documented exact adaptations")
    void joinsFixedNumerics() {
        assertAll(
                () -> assertThat(ElementTyping.join(shape("1"), shape("1L"))).isNotNull()
                        .extracting(ElementTyping.Shape::type).isEqualTo(XiniType.LONG),
                () -> assertThat(ElementTyping.join(shape("1"), shape("1F"))).isNotNull()
                        .extracting(ElementTyping.Shape::type).isEqualTo(XiniType.FLOAT),
                () -> assertThat(ElementTyping.join(shape("1"), shape("1D"))).isNotNull()
                        .extracting(ElementTyping.Shape::type).isEqualTo(XiniType.DOUBLE),
                () -> assertThat(ElementTyping.join(shape("0.1"), shape("1F"))).isNotNull()
                        .extracting(ElementTyping.Shape::type).isEqualTo(XiniType.FLOAT),
                () -> assertThat(ElementTyping.join(shape("1e40"), shape("1F"))).isNull(),
                () -> assertThat(ElementTyping.join(shape("1e-50"), shape("1F"))).isNull(),
                () -> assertThat(ElementTyping.join(shape("16777217"), shape("1F"))).isNull());
    }

    @Test
    @DisplayName("empty composites adopt sibling shapes and default to string")
    void joinsEmptyComposites() {
        final ElementTyping.Shape list = ElementTyping.Shape.list(shape("1"));
        final ElementTyping.Shape map = ElementTyping.Shape.map(shape("true"));

        assertAll(
                () -> assertThat(ElementTyping.join(ElementTyping.Shape.emptyList(), list)).isEqualTo(list),
                () -> assertThat(ElementTyping.join(ElementTyping.Shape.emptyMap(), map)).isEqualTo(map),
                () -> assertThat(ElementTyping.Shape.emptyList().type())
                        .isEqualTo(XiniType.listOf(XiniType.STRING)),
                () -> assertThat(ElementTyping.Shape.emptyMap().type())
                        .isEqualTo(XiniType.mapOf(XiniType.STRING)),
                () -> assertThat(ElementTyping.join(ElementTyping.Shape.emptyList(),
                        ElementTyping.Shape.emptyMap())).isNull());
    }

    @Test
    @DisplayName("adaptation rewrites exact numeric carriers to the selected type")
    void adaptsNumericCarriers() {
        final XiniValue integer = classified("42");
        final XiniValue real = classified("1.5");

        assertAll(
                () -> assertThat(ElementTyping.adapt(integer, XiniType.LONG).type()).isEqualTo(XiniType.LONG),
                () -> assertThat(ElementTyping.adapt(integer, XiniType.DOUBLE).toJava()).isEqualTo(42.0D),
                () -> assertThat(ElementTyping.adapt(real, XiniType.FLOAT).type()).isEqualTo(XiniType.FLOAT));
    }

    @NotNull
    private static ElementTyping.Shape shape(@NotNull final String text) {
        return ElementTyping.shapeOf(classified(text));
    }

    @NotNull
    private static XiniValue classified(@NotNull final String text) {
        final XiniValue value = LiteralClassifier.classify(text).value();
        if (value == null) {
            throw new AssertionError("test literal was not classified: " + text);
        }
        return value;
    }
}
