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
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable conformance results and confidential rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConformanceTest {

    /**
     * Success exposes only the conformed value.
     */
    @Test
    void successHasTheDocumentedShape() {
        final XiniValue value = XiniValue.of(7);
        final Conformance result = Conformance.conforming(value);
        assertThat(result.outcome()).isEqualTo(Conformance.Outcome.CONFORMS);
        assertThat(result.conforms()).isTrue();
        assertThat(result.value()).isSameAs(value);
        assertThat(result.offending()).isNull();
        assertThat(result.expected()).isNull();
        assertThat(result.at()).isEmpty();
        assertThat(result.count()).isEqualTo(-1);
        assertThat(result.toString()).isEqualTo("Conformance[CONFORMS]");
    }

    /**
     * Failures expose their category and structural location without their value text.
     */
    @Test
    void failureHasTheDocumentedShapeAndSafeDisplay() {
        final String marker = "ZXQJ".repeat(1_250);
        final XiniValue offending = XiniValue.of(marker);
        final Conformance first = Conformance.failure(
                Conformance.Outcome.MISMATCH, offending, XiniType.INT, "[1]", -1);
        final Conformance same = Conformance.failure(
                Conformance.Outcome.MISMATCH, offending, XiniType.INT, "[1]", -1);
        final Conformance elsewhere = Conformance.failure(
                Conformance.Outcome.MISMATCH, offending, XiniType.INT, "[2]", -1);
        assertThat(first.conforms()).isFalse();
        assertThat(first.value()).isNull();
        assertThat(first.offending()).isSameAs(offending);
        assertThat(first.expected()).isEqualTo(XiniType.INT);
        assertThat(first.at()).isEqualTo("[1]");
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(elsewhere);
        assertThat(first.hashCode()).isNotEqualTo(elsewhere.hashCode());
        assertThat(first.toString()).isEqualTo("Conformance[MISMATCH at [1], expected int]")
                .doesNotContain(marker.substring(0, 4));
    }

    /**
     * Character and unit failures alone carry a non-negative position count.
     */
    @Test
    void validatesFailureFactories() {
        final XiniValue text = XiniValue.of("ab");
        final Conformance result = Conformance.failure(
                Conformance.Outcome.CHAR_LENGTH, text, XiniType.CHAR, "", 2);
        assertThat(result.count()).isEqualTo(2);
        for (final Conformance.Outcome outcome : new Conformance.Outcome[]{
                Conformance.Outcome.UNKNOWN_UNIT,
                Conformance.Outcome.UNITS_NOT_DESCENDING,
                Conformance.Outcome.FRACTION_NOT_LAST}) {
            assertThat(Conformance.failure(outcome, text, XiniType.INT, "", 0).count()).isZero();
            assertThatThrownBy(() -> Conformance.failure(outcome, text, XiniType.INT, "", -1))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("count is present exactly for CHAR_LENGTH and the unit outcomes");
        }
        assertThatThrownBy(() -> Conformance.failure(
                Conformance.Outcome.MISMATCH, text, XiniType.INT, "", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("count is present exactly for CHAR_LENGTH and the unit outcomes");
        assertThatThrownBy(() -> Conformance.failure(
                Conformance.Outcome.CONFORMS, text, XiniType.INT, "", -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Conformance.failure(
                Conformance.Outcome.MISMATCH, text, XiniType.INT.optional(), "", -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * A failed secret retains only the masked wrapper and no inner position.
     */
    @Test
    void secretFailureRemainsMasked() {
        final String marker = "ZXQJPRIVATEVALUEKLMN";
        final XiniValue.Secret secret = XiniValue.secret(XiniValue.of(marker));
        final Conformance result = LiteralClassifier.conform(secret, XiniType.INT);
        assertThat(result.offending()).isSameAs(secret);
        assertThat(result.at()).isEmpty();
        assertThat(result.toString()).doesNotContain(marker).doesNotContain("ZXQJ");
    }
}
