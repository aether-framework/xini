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

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quantity unit validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniUnitTest {

    @Test
    @DisplayName("primitive and arbitrary precision factories create equal units")
    void factoriesAgree() {
        final XiniUnit primitive = XiniUnit.of("sec", 20);
        final XiniUnit arbitrary = XiniUnit.of("sec", BigInteger.valueOf(20));
        assertAll(
                () -> assertThat(primitive).isEqualTo(arbitrary).hasSameHashCodeAs(arbitrary),
                () -> assertThat(primitive.name()).isEqualTo("sec"),
                () -> assertThat(primitive.factor()).isEqualTo(BigInteger.valueOf(20)),
                () -> assertThat(primitive).hasToString("sec = 20"),
                () -> assertThat(primitive.hashCode()).isEqualTo(-671102472),
                () -> assertThat(XiniUnit.of("sec", 21).hashCode()).isNotEqualTo(primitive.hashCode()),
                () -> assertThat(XiniUnit.of("min", 20).hashCode()).isNotEqualTo(primitive.hashCode()));
    }

    @Test
    @DisplayName("only factor one is a base unit")
    void identifiesBaseUnit() {
        assertAll(
                () -> assertThat(XiniUnit.of("t", 1).isBase()).isTrue(),
                () -> assertThat(XiniUnit.of("sec", 20).isBase()).isFalse(),
                () -> assertThat(XiniUnit.of("t", 1).hashCode()).isEqualTo(1447248419));
    }

    @Test
    @DisplayName("unit names contain ASCII letters only and factors are positive")
    void rejectsInvalidState() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniUnit.of("", 1)).hasMessage("unit name is empty"),
                () -> assertThatThrownBy(() -> XiniUnit.of("t2", 1)).hasMessageContaining("ASCII letters"),
                () -> assertThatThrownBy(() -> XiniUnit.of("m s", 1)).hasMessageContaining("ASCII letters"),
                () -> assertThatThrownBy(() -> XiniUnit.of("é", 1)).hasMessageContaining("ASCII letters"),
                () -> assertThatThrownBy(() -> XiniUnit.of("t", 0))
                        .hasMessage("factor of unit t must be positive, got 0"),
                () -> assertThatThrownBy(() -> XiniUnit.of("t", -1)).hasMessageContaining("must be positive"),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniUnit.of(null, 1)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniUnit.of("t", (BigInteger) null)));
    }

    @Test
    @DisplayName("a factor above signed long remains exact")
    void holdsLargeFactor() {
        final BigInteger factor = BigInteger.TWO.pow(63);
        assertThat(XiniUnit.of("big", factor).factor()).isEqualTo(factor);
    }
}
