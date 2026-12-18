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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies ordered host signature registration and lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostSignaturesTest {

    @Test
    @DisplayName("registration order is retained and participates in equality")
    void retainsOrder() {
        final HostSignature first = HostSignature.of("a", FunctionResultType.unit());
        final HostSignature second = HostSignature.of("b", FunctionResultType.of(XiniType.INT));
        final HostSignatures ordered = HostSignatures.of(List.of(first, second));
        assertThat(ordered.all()).containsExactly(first, second).isUnmodifiable();
        assertThat(ordered).isNotEqualTo(HostSignatures.of(List.of(second, first)));
        assertThat(ordered.toString()).isEqualTo("HostSignatures[2]");
        assertThat(ordered.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("lookup normalizes its input and empty input reuses the singleton")
    void findsNormalizedNames() {
        final HostSignature signature = HostSignature.of("café", FunctionResultType.unit());
        final HostSignatures signatures = HostSignatures.of(List.of(signature));
        assertThat(signatures.find("café")).isSameAs(signature);
        assertThat(signatures.find("Café")).isNull();
        assertThat(HostSignatures.of(List.of())).isSameAs(HostSignatures.EMPTY);
        assertThat(HostSignatures.EMPTY.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("duplicate names and null elements are rejected")
    void rejectsInvalidCollections() {
        final HostSignature integer = HostSignature.of("f", FunctionResultType.unit(), XiniType.INT);
        final HostSignature string = HostSignature.of("f", FunctionResultType.unit(), XiniType.STRING);
        assertThatIllegalArgumentException().isThrownBy(() -> HostSignatures.of(List.of(integer, string)))
                .withMessage("host function f is registered twice");
        final List<HostSignature> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> HostSignatures.of(withNull))
                .withMessage("signatures[0]");
    }
}
