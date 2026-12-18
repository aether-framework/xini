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
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quantity conformance for scalar, optional, secret and composite values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeConformerQuantityTest {

    @Test
    @DisplayName("bare unit text conforms to exact quantity counts and preserves source")
    void conformsValidUnitLiterals() {
        final XiniType ticks = ticks();
        assertQuantity(conform("60t", ticks), 60, "60t");
        assertQuantity(conform("1minute30sec", ticks), 1_800, "1minute30sec");
        assertQuantity(conform("-1_000t", ticks), -1_000, "-1_000t");
        assertQuantity(conform("0t", ticks.optional()), 0, "0t");
        assertQuantity(conform("0.5sec", ticks), 10, "0.5sec");
    }

    @Test
    @DisplayName("unit failures preserve their outcome part and offending source")
    void distinguishesUnitFailures() {
        assertFailure("60T", Conformance.Outcome.UNKNOWN_UNIT, 0);
        assertFailure("1h30x", Conformance.Outcome.UNKNOWN_UNIT, 0);
        assertFailure("30sec1minute", Conformance.Outcome.UNITS_NOT_DESCENDING, 1);
        assertFailure("1t1t", Conformance.Outcome.UNITS_NOT_DESCENDING, 1);
        assertFailure("1.5minute10sec", Conformance.Outcome.FRACTION_NOT_LAST, 0);
        assertFailure("0.5t", Conformance.Outcome.NOT_EXACT, -1);
        assertFailure("99999999999999999999999t", Conformance.Outcome.OUT_OF_RANGE, -1);
        assertFailure("60 t", Conformance.Outcome.MISMATCH, -1);
    }

    @Test
    @DisplayName("existing quantities conform by type identity and not by another nominal name")
    void conformsExistingQuantityOfEqualType() {
        final XiniType ticks = ticks();
        final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("minute", 1_200), XiniUnit.of("sec", 20), XiniUnit.of("t", 1)));
        final XiniType other = XiniType.quantity("Other", XiniType.LONG, ticks.units());
        final XiniValue.Quantity quantity = new XiniValue.Quantity(XiniQuantity.of(reordered, 60), "60t");

        assertThat(LiteralClassifier.conform(quantity, ticks).conforms()).isTrue();
        assertThat(LiteralClassifier.conform(quantity, other).outcome()).isEqualTo(Conformance.Outcome.MISMATCH);
    }

    @Test
    @DisplayName("secret and list wrappers preserve quantity conformance")
    void conformsWrappersElementByElement() {
        final XiniType ticks = ticks();
        final XiniValue.Secret secret = XiniValue.secret(text("60t"));
        final Conformance secretResult = LiteralClassifier.conform(secret, ticks);
        final XiniValue.ListValue source = new XiniValue.ListValue(
                List.of(text("20t"), text("2sec")), XiniType.listOf(XiniType.STRING), "[20t, 2sec]");
        final Conformance listResult = LiteralClassifier.conform(source, XiniType.listOf(ticks));

        assertThat(secretResult.conforms()).isTrue();
        assertThat(secretResult.value()).isInstanceOf(XiniValue.Secret.class);
        final XiniValue.Secret conformedSecret = (XiniValue.Secret) secretResult.value();
        assertThat(conformedSecret.reveal()).isInstanceOf(XiniValue.Quantity.class);
        assertThat(((XiniValue.Quantity) conformedSecret.reveal()).value().count()).isEqualTo(60);
        assertThat(listResult.conforms()).isTrue();
        final XiniValue.ListValue list = (XiniValue.ListValue) listResult.value();
        assertThat(list.type()).isEqualTo(XiniType.listOf(ticks));
        assertThat(list.elements()).extracting(element -> ((XiniValue.Quantity) element).value().count())
                .containsExactly(20L, 40L);
    }

    private static void assertFailure(@NotNull final String literal, @NotNull final Conformance.Outcome outcome,
                                      final int part) {
        final Conformance result = conform(literal, ticks());
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(outcome),
                () -> assertThat(result.count()).isEqualTo(part),
                () -> assertThat(result.offending()).isInstanceOf(XiniValue.Text.class),
                () -> assertThat(result.offending().sourceText()).isEqualTo(literal));
    }

    private static void assertQuantity(@NotNull final Conformance result, final long count,
                                       @NotNull final String source) {
        assertThat(result.conforms()).isTrue();
        final XiniValue.Quantity quantity = (XiniValue.Quantity) result.value();
        assertAll(
                () -> assertThat(quantity.value().count()).isEqualTo(count),
                () -> assertThat(quantity.sourceText()).isEqualTo(source),
                () -> assertThat(quantity.text()).isEqualTo(source));
    }

    @NotNull
    private static Conformance conform(@NotNull final String literal, @NotNull final XiniType type) {
        return LiteralClassifier.conform(text(literal), type);
    }

    @NotNull
    private static XiniValue.Text text(@NotNull final String literal) {
        return new XiniValue.Text(literal, XiniType.STRING, literal);
    }

    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
    }
}
