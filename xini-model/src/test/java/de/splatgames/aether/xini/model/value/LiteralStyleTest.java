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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies style defaults, structural identity and source-independent descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
class LiteralStyleTest {

    @Test
    @DisplayName("text style exposes every documented default")
    void textDefaults() {
        final LiteralStyle style = LiteralStyle.TEXT;

        assertAll(
                () -> assertThat(style.form()).isEqualTo(LiteralStyle.Form.TEXT),
                () -> assertThat(style.isNegative()).isFalse(),
                () -> assertThat(style.hasPlusSign()).isFalse(),
                () -> assertThat(style.radix()).isEqualTo(10),
                () -> assertThat(style.digitCount()).isZero(),
                () -> assertThat(style.digitCase()).isEqualTo(LiteralStyle.LetterCase.NONE),
                () -> assertThat(style.groupSize()).isZero(),
                () -> assertThat(style.hasSeparators()).isFalse(),
                () -> assertThat(style.suffix()).isEqualTo(LiteralStyle.NO_SUFFIX),
                () -> assertThat(style.hasFraction()).isFalse(),
                () -> assertThat(style.fractionDigits()).isZero(),
                () -> assertThat(style.hasExponent()).isFalse(),
                () -> assertThat(style.partCount()).isZero(),
                () -> assertThat(style.unit()).isNull(),
                () -> assertThat(style.hasSeconds()).isFalse(),
                () -> assertThat(style.hasZuluOffset()).isFalse());
    }

    @Test
    @DisplayName("all style properties participate in equality and hashing")
    void equalityAndHashing() {
        final LiteralStyle grouped = LiteralClassifier.classify("0xFF_FF").style();
        final LiteralStyle longer = LiteralClassifier.classify("0xFF_FF_FF").style();
        final LiteralStyle upper = LiteralClassifier.classify("1.5F").style();
        final LiteralStyle lower = LiteralClassifier.classify("1.5f").style();

        assertAll(
                () -> assertThat(grouped).isEqualTo(LiteralClassifier.classify("0xFF_FF").style()),
                () -> assertThat(grouped).isNotEqualTo(longer),
                () -> assertThat(grouped.hashCode()).isNotEqualTo(longer.hashCode()),
                () -> assertThat(upper).isNotEqualTo(lower),
                () -> assertThat(upper.hashCode()).isNotEqualTo(lower.hashCode()));
    }

    @Test
    @DisplayName("style descriptions reveal only the matched grammar form")
    void description() {
        final LiteralStyle style = LiteralClassifier.classify("0xFF_FF").style();

        assertThat(style.toString()).isEqualTo("LiteralStyle[form=INTEGER]");
    }

    @Test
    @DisplayName("builder defaults match text defaults apart from form")
    void builderDefaults() {
        final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.BOOLEAN).build();

        assertThat(style.form()).isEqualTo(LiteralStyle.Form.BOOLEAN);
        assertThat(style.radix()).isEqualTo(10);
        assertThat(style.digitCase()).isEqualTo(LiteralStyle.LetterCase.NONE);
    }
}
