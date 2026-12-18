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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the registered host functions a policy hands to a run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostBindingsTest {

    /**
     * A host function that answers with a fixed value.
     */
    private static final HostFunction ANSWER = call -> HostResult.of(XiniValue.of(42));

    @Test
    @DisplayName("the empty bindings register nothing")
    void emptyRegistersNothing() {
        assertAll(
                () -> assertThat(HostBindings.EMPTY.signatures()).isSameAs(HostSignatures.EMPTY),
                () -> assertThat(HostBindings.EMPTY.find("anything")).isNull(),
                () -> assertThat(HostBindings.EMPTY.toString()).isEqualTo("HostBindings[0 functions]"));
    }

    @Test
    @DisplayName("a registered function is found by its declared name with its signature")
    void findsRegistration() {
        final HostSignature answer = HostSignature.of("answer", FunctionResultType.of(XiniType.INT));
        final HostSignature twice = HostSignature.of("twice", FunctionResultType.of(XiniType.LONG), XiniType.LONG);
        final HostFunction doubled = call -> HostResult.of(XiniValue.of(call.getLong(0) * 2L));
        final HostBindings bindings = ScriptPolicy.allow().function(answer, ANSWER).function(twice, doubled)
                .build().functions();

        final HostBindings.Registration found = bindings.find("twice");

        assertAll(
                () -> assertThat(found).isNotNull(),
                () -> assertThat(found.signature()).isSameAs(twice),
                () -> assertThat(found.function()).isSameAs(doubled),
                () -> assertThat(bindings.find("answer").function()).isSameAs(ANSWER),
                () -> assertThat(bindings.find("missing")).isNull(),
                () -> assertThat(bindings.signatures()).isEqualTo(HostSignatures.of(List.of(answer, twice))));
    }

    @Test
    @DisplayName("toString names the count only")
    void toStringNamesCount() {
        final HostSignature secretName = HostSignature.of("markerName", FunctionResultType.unit(), XiniType.STRING);
        final HostBindings bindings = ScriptPolicy.allow().function(secretName, call -> HostResult.none())
                .build().functions();

        assertThat(bindings.toString()).isEqualTo("HostBindings[1 functions]");
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        final HostSignature answer = HostSignature.of("answer", FunctionResultType.of(XiniType.INT));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> HostBindings.EMPTY.find(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new HostBindings.Registration(null, ANSWER)).withMessage("signature"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new HostBindings.Registration(answer, null)).withMessage("function"));
    }
}
