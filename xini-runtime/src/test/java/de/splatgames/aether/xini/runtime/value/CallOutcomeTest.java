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

import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed internal function-outcome set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallOutcomeTest {

    @Test
    @DisplayName("factory methods create the three permitted forms")
    void createsThreeForms() {
        final XiniValue value = XiniValue.of(7);
        final XiniValue error = XiniValue.of("offline");

        assertAll(
                () -> assertThat(CallOutcome.value(value))
                        .isEqualTo(new CallOutcome.Value(value)),
                () -> assertThat(CallOutcome.error(error))
                        .isEqualTo(new CallOutcome.ErrorValue(error)),
                () -> assertThat(CallOutcome.nothing())
                        .isInstanceOf(CallOutcome.Nothing.class),
                () -> assertThat(CallOutcome.nothing()).isSameAs(CallOutcome.nothing()));
    }

    @Test
    @DisplayName("secret and unevaluated script carriers cannot cross the call boundary")
    void rejectsWrappedValues() {
        final XiniValue value = XiniValue.of("payload");
        final XiniValue secret = XiniValue.secret(value);
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 + 1 ", "app.xini", 1, 3));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CallOutcome.value(secret))
                        .withMessage("value must be revealed before crossing the call boundary"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CallOutcome.error(secret))
                        .withMessage("error must be revealed before crossing the call boundary"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CallOutcome.value(script))
                        .withMessage("value must not be unevaluated script source"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CallOutcome.error(script))
                        .withMessage("error must not be unevaluated script source"),
                () -> assertThatNullPointerException().isThrownBy(() -> CallOutcome.value(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> CallOutcome.error(null))
                        .withMessage("error"));
    }

    @Test
    @DisplayName("string forms expose kinds but never value payloads")
    void hasPayloadFreeStringForms() {
        final String marker = "s3cr3t";

        assertAll(
                () -> assertThat(CallOutcome.value(XiniValue.of(marker)))
                        .hasToString("CallOutcome.Value[kind=TEXT]")
                        .asString().doesNotContain(marker),
                () -> assertThat(CallOutcome.error(XiniValue.of(marker)))
                        .hasToString("CallOutcome.ErrorValue[kind=TEXT]")
                        .asString().doesNotContain(marker),
                () -> assertThat(CallOutcome.nothing()).hasToString("CallOutcome.Nothing"));
    }

    @Test
    @DisplayName("record hashes distinguish different payloads")
    void hasUsefulRecordHashes() {
        assertAll(
                () -> assertThat(new CallOutcome.Value(XiniValue.of(1)).hashCode())
                        .isNotEqualTo(new CallOutcome.Value(XiniValue.of(2)).hashCode()),
                () -> assertThat(new CallOutcome.ErrorValue(XiniValue.of("a")).hashCode())
                        .isNotEqualTo(new CallOutcome.ErrorValue(XiniValue.of("b")).hashCode()));
    }
}
