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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies integer arithmetic-domain resolution, identity and range behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerTypeTest {

    @Test
    @DisplayName("sized integer domains are shared and retain kind names")
    void sharesSizedDomains() {
        for (final IntegerKind kind : IntegerKind.values()) {
            final IntegerType first = IntegerType.of(kind);
            assertAll(
                    () -> assertThat(IntegerType.of(kind)).isSameAs(first),
                    () -> assertThat(IntegerType.of(kind.type())).isSameAs(first),
                    () -> assertThat(first.name()).isEqualTo(kind.type().name()),
                    () -> assertThat(first.kind()).isSameAs(kind),
                    () -> assertThat(first).hasToString("IntegerType[" + kind.type().name() + ']'));
        }
    }

    @Test
    @DisplayName("duration size and nominal quantities expose their intended ranges")
    void resolvesSpecialDomains() {
        final XiniType quantity = XiniType.quantity("Packets", XiniType.sized(16, false),
                List.of(XiniUnit.of("packet", 1L), XiniUnit.of("bundle", 10L)));
        final IntegerType packets = IntegerType.of(quantity);

        assertAll(
                () -> assertThat(IntegerType.of(XiniType.DURATION)).isSameAs(IntegerType.DURATION),
                () -> assertThat(IntegerType.of(XiniType.SIZE)).isSameAs(IntegerType.SIZE),
                () -> assertThat(packets.kind()).isSameAs(IntegerKind.U16),
                () -> assertThat(packets.name()).isEqualTo("Packets"),
                () -> assertThat(packets.minCarrier()).isZero(),
                () -> assertThat(packets.maxCarrier()).isEqualTo(65_535L),
                () -> assertThat(packets.isSigned()).isFalse(),
                () -> assertThat(packets.allowsWrapping()).isTrue(),
                () -> assertThat(IntegerType.SIZE.allowsWrapping()).isFalse(),
                () -> assertThat(IntegerType.SIZE.isSigned()).isFalse(),
                () -> assertThat(IntegerType.DURATION.isSigned()).isTrue());
    }

    @Test
    @DisplayName("contains uses canonical signed and unsigned range comparisons")
    void checksRanges() {
        assertAll(
                () -> assertThat(IntegerType.of(IntegerKind.I8).contains(-128L)).isTrue(),
                () -> assertThat(IntegerType.of(IntegerKind.I8).contains(128L)).isFalse(),
                () -> assertThat(IntegerType.of(IntegerKind.U8).contains(255L)).isTrue(),
                () -> assertThat(IntegerType.of(IntegerKind.U8).contains(-1L)).isFalse(),
                () -> assertThat(IntegerType.of(IntegerKind.U64).contains(-1L)).isTrue(),
                () -> assertThat(IntegerType.SIZE.contains(-1L)).isFalse());
    }

    @Test
    @DisplayName("nominal names participate in equality and hash identity")
    void distinguishesNominalDomains() {
        final XiniType applesType = quantity("Apples");
        final XiniType pearsType = quantity("Pears");
        final IntegerType apples = IntegerType.of(applesType);
        final IntegerType equalApples = IntegerType.of(applesType);
        final IntegerType pears = IntegerType.of(pearsType);

        assertAll(
                () -> assertThat(apples).isEqualTo(equalApples).hasSameHashCodeAs(equalApples),
                () -> assertThat(apples).isNotEqualTo(pears),
                () -> assertThat(apples.hashCode()).isNotEqualTo(pears.hashCode()),
                () -> assertThat(apples).hasToString("IntegerType[Apples]"));
    }

    @Test
    @DisplayName("types without sized integer arithmetic are rejected")
    void rejectsOtherTypes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IntegerType.of(XiniType.BIGINT)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IntegerType.of(XiniType.DOUBLE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IntegerType.of(XiniType.INT.optional())));
    }

    /**
     * Creates a small nominal quantity type.
     *
     * @param name nominal type name
     * @return quantity over signed 32-bit integers
     */
    @NotNull
    private static XiniType quantity(@NotNull final String name) {
        return XiniType.quantity(name, XiniType.INT, List.of(XiniUnit.of("item", 1L)));
    }
}
