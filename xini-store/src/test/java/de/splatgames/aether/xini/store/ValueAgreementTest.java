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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies semantic agreement across INI text, declared conversion and secret wrappers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueAgreementTest {

    @Test
    @DisplayName("INI numeric values agree with their text representation")
    void comparesIniText() {
        assertThat(ValueAgreement.same(XiniValue.of(5), XiniValue.of("5"), null, XiniLevel.INI)).isTrue();
    }

    @Test
    @DisplayName("declared conversion joins integer widths but untyped comparison does not")
    void appliesDeclaredConversion() {
        final XiniValue integer = XiniValue.of(5);
        final XiniValue longInteger = XiniValue.of(5L);

        assertAll(
                () -> assertThat(ValueAgreement.same(integer, longInteger, XiniType.LONG, XiniLevel.XINI)).isTrue(),
                () -> assertThat(ValueAgreement.same(integer, longInteger, null, XiniLevel.XINI)).isFalse());
    }

    @Test
    @DisplayName("values that do not conform to the type are compared without it")
    void comparesNonconformingValues() {
        final XiniValue text = XiniValue.of("no number");
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 ", "app.xini", 3, 5));

        assertAll(
                () -> assertThat(ValueAgreement.same(script, new XiniValue.Script(
                        ScriptText.of(" 1 ", "app.xini", 2, 5)), XiniType.INT, XiniLevel.XINI)).isTrue(),
                () -> assertThat(ValueAgreement.same(script, new XiniValue.Script(
                        ScriptText.of(" 2 ", "app.xini", 3, 5)), XiniType.INT, XiniLevel.XINI)).isFalse(),
                () -> assertThat(ValueAgreement.same(text, XiniValue.of("no number"), XiniType.INT,
                        XiniLevel.XINI)).isTrue(),
                () -> assertThat(ValueAgreement.same(text, XiniValue.of("other"), XiniType.INT,
                        XiniLevel.XINI)).isFalse(),
                () -> assertThat(ValueAgreement.same(text, XiniValue.of(5), XiniType.INT, XiniLevel.XINI)).isFalse(),
                () -> assertThat(ValueAgreement.same(XiniValue.of(5), text, XiniType.INT, XiniLevel.XINI)).isFalse());
    }

    @Test
    @DisplayName("secret wrappers are revealed only for comparison")
    void comparesSecretPayloads() {
        final XiniValue plain = XiniValue.of("value");

        assertAll(
                () -> assertThat(ValueAgreement.same(XiniValue.secret(plain), plain, XiniType.STRING,
                        XiniLevel.XINI)).isTrue(),
                () -> assertThat(ValueAgreement.same(XiniValue.secret(plain), XiniValue.of("other"),
                        XiniType.STRING, XiniLevel.XINI)).isFalse());
    }
}
