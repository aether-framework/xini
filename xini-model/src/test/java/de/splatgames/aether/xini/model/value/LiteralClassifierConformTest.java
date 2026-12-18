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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies declared-type conformance independently of the query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralClassifierConformTest {

    /**
     * Adaptable numbers conform while fixed numbers remain declaration-strict.
     */
    @Test
    void conformsAdaptableNumbersAndRejectsWrongFixedNumbers() {
        final XiniValue decimal = ValueInference.inferBare("19.90", 0).value();
        final XiniValue fixed = ValueInference.inferBare("5L", 0).value();
        final Conformance success = LiteralClassifier.conform(decimal, XiniType.DECIMAL);
        assertThat(success.conforms()).isTrue();
        assertThat(success.value()).isEqualTo(new XiniValue.Decimal(new BigDecimal("19.90"), "19.90"));
        assertThat(LiteralClassifier.conform(fixed, XiniType.INT).outcome())
                .isEqualTo(Conformance.Outcome.MISMATCH);
    }

    /**
     * Huge integer text supports exact declared types beyond context-free inference.
     */
    @Test
    void conformsHugeBareIntegerByDeclaredType() {
        final String text = "123456789012345678901234567890";
        final XiniValue value = ValueInference.inferBare(text, 0).value();
        assertThat(LiteralClassifier.conform(value, XiniType.BIGINT).conforms()).isTrue();
        assertThat(LiteralClassifier.conform(value, XiniType.LONG).outcome())
                .isEqualTo(Conformance.Outcome.OUT_OF_RANGE);
        assertThat(LiteralClassifier.conform(ValueInference.inferBare("9007199254740993", 0).value(),
                XiniType.DOUBLE).outcome()).isEqualTo(Conformance.Outcome.NOT_EXACT);
    }

    /**
     * Real-shaped bare text reports a range error for either declared real type.
     */
    @Test
    void reportsOutOfRangeForUnsuffixedRealTextUnderFloat() {
        final XiniValue value = ValueInference.inferBare("1e999", 0).value();

        assertThat(LiteralClassifier.conform(value, XiniType.FLOAT).outcome())
                .isEqualTo(Conformance.Outcome.OUT_OF_RANGE);
    }

    /**
     * Composite failures retain the first source-order element path.
     */
    @Test
    void reportsNestedElementPath() {
        final XiniValue.ListValue list = new XiniValue.ListValue(List.of(
                new XiniValue.Real(1.0, XiniType.DOUBLE, true, "1"),
                new XiniValue.Real(2.5, XiniType.DOUBLE, true, "2.5")),
                XiniType.listOf(XiniType.DOUBLE), null);
        final Conformance result = LiteralClassifier.conform(list, XiniType.listOf(XiniType.INT));
        assertThat(result.outcome()).isEqualTo(Conformance.Outcome.MISMATCH);
        assertThat(result.at()).isEqualTo("[1]");
    }

    /**
     * Text-oriented declared types validate their distinct empty, length and platform-independent text rules.
     */
    @Test
    void validatesCharPathUriAndEmptyText() {
        final XiniValue empty = new XiniValue.Text("", XiniType.STRING, "");
        final XiniValue emoji = new XiniValue.Text("😀", XiniType.STRING, "😀");
        final XiniValue nulPath = new XiniValue.Text("a\0b", XiniType.STRING, "\"a\\0b\"");
        final XiniValue invalidUri = new XiniValue.Text("http://[::1", XiniType.STRING, "http://[::1");

        assertThat(LiteralClassifier.conform(empty, XiniType.INT).outcome()).isEqualTo(Conformance.Outcome.EMPTY);
        assertThat(LiteralClassifier.conform(emoji, XiniType.CHAR).conforms()).isTrue();
        assertThat(LiteralClassifier.conform(nulPath, XiniType.PATH).outcome())
                .isEqualTo(Conformance.Outcome.INVALID_TEXT);
        assertThat(LiteralClassifier.conform(invalidUri, XiniType.URI).outcome())
                .isEqualTo(Conformance.Outcome.INVALID_TEXT);
    }

    /**
     * Text conformance does not substitute an unrelated retained source spelling.
     */
    @Test
    void usesTheIntegerValueWhenItsSourceTextIsNotItsLiteral() {
        final XiniValue.Int value = new XiniValue.Int(BigInteger.valueOf(5), XiniType.INT, true, "7");

        final Conformance conformance = LiteralClassifier.conform(value, XiniType.STRING);

        assertThat(conformance.value()).isEqualTo(new XiniValue.Text("5", XiniType.STRING, "7"));
    }

    /**
     * Declared arbitrary-precision integer text has an explicit digit boundary.
     */
    @Test
    void boundsBigintTextAtTheMaximumDigitCount() {
        assertThat(LiteralClassifier.conform(new XiniValue.Text("9".repeat(4_096), XiniType.STRING,
                "9".repeat(4_096)), XiniType.BIGINT).conforms()).isTrue();
        assertThat(LiteralClassifier.conform(new XiniValue.Text("9".repeat(4_097), XiniType.STRING,
                "9".repeat(4_097)), XiniType.BIGINT).outcome()).isEqualTo(Conformance.Outcome.OUT_OF_RANGE);
    }

    /**
     * Access-time classification distinguishes bare and quoted INI text.
     */
    @Test
    void classifiesOnlyBareIniText() {
        final XiniValue bare = new XiniValue.Text("8080", XiniType.STRING, "8080");
        final XiniValue quoted = new XiniValue.Text("8080", XiniType.STRING, "\"8080\"");
        assertThat(LiteralClassifier.accessValue(bare).type()).isEqualTo(XiniType.INT);
        assertThat(LiteralClassifier.accessValue(quoted)).isSameAs(quoted);
        final XiniValue sourceFree = XiniValue.of("8080");
        assertThat(LiteralClassifier.accessValue(sourceFree)).isSameAs(sourceFree);
    }
}
