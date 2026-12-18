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
package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies host signature name and boundary contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostSignatureTest {

    @Test
    @DisplayName("names are normalized and signatures render without result unit")
    void normalizesAndRenders() {
        final HostSignature decomposed = HostSignature.of("café", FunctionResultType.unit(), XiniType.STRING);
        final HostSignature normalized = HostSignature.of("café", FunctionResultType.unit(), XiniType.STRING);
        assertThat(decomposed).isEqualTo(normalized);
        assertThat(decomposed.name()).isEqualTo("café");
        assertThat(decomposed.toString()).isEqualTo("café(string)");
        assertThat(HostSignature.of("lookup", FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING),
                XiniType.STRING, XiniType.INT.optional()).toString())
                .isEqualTo("lookup(string, int?) -> Result<long, string>");
    }

    @Test
    @DisplayName("invalid names and non-passable parameters are rejected")
    void rejectsInvalidInputs() {
        for (final String name : new String[]{"", "_", "my-fn", "1st", "a b", "\uD800"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> HostSignature.of(name,
                    FunctionResultType.unit())).withMessageContaining("function name");
        }
        assertThatIllegalArgumentException().isThrownBy(() -> HostSignature.of("f", FunctionResultType.unit(),
                XiniType.listOf(XiniType.INT.optional())))
                .withMessage("parameter 0 of type List<int?> cannot cross the host boundary: "
                        + "an optional inside a list");
        assertThatNullPointerException().isThrownBy(() -> HostSignature.of("f", FunctionResultType.unit(),
                XiniType.INT, null)).withMessage("parameters[1]");
    }

    @Test
    @DisplayName("script identifier names and opaque key types are accepted")
    void acceptsIdentifiersAndOpaqueTypes() {
        final XiniType quantity = XiniType.quantity("Ticks", XiniType.LONG,
                java.util.List.of(de.splatgames.aether.xini.model.type.XiniUnit.of("t", 1)));
        for (final String name : java.util.List.of("_x", "x1", "über", "match")) {
            assertThat(HostSignature.of(name, FunctionResultType.unit(), quantity).name()).isEqualTo(name);
        }
        assertThat(HostSignature.of("f", FunctionResultType.unit(), XiniType.named("Ticks")).parameters())
                .containsExactly(XiniType.named("Ticks"));
        assertThat(HostSignature.of("f", FunctionResultType.unit(), XiniType.named("self").optional()).parameters())
                .containsExactly(XiniType.named("self").optional());
    }

    @Test
    @DisplayName("the varargs array is defensively copied")
    void copiesParameters() {
        final XiniType[] parameters = {XiniType.LONG};
        final HostSignature signature = HostSignature.of("f", FunctionResultType.of(XiniType.LONG), parameters);
        parameters[0] = XiniType.STRING;
        assertThat(signature.parameters()).containsExactly(XiniType.LONG).isUnmodifiable();
    }
}
