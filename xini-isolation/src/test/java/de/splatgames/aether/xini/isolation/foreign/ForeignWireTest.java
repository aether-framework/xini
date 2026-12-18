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

package de.splatgames.aether.xini.isolation.foreign;

import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireValue;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Stands in for an application that holds a masked value and hands it to the isolation wire.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForeignWireTest {

    @Test
    @DisplayName("an encoded secret is masked in every view and resolves back to a masked secret")
    void wireKeepsSecretMasked() {
        final XiniValue secret = XiniValue.secret(XiniValue.of("hunter2"));

        final WireValue wire = WireValue.encode(secret, QuantityCatalog.empty());
        final XiniValue back = wire.resolve(QuantityCatalog.empty());
        assertAll(
                () -> assertThat(wire.isSecret()).isTrue(),
                () -> assertThat(wire.toString()).doesNotContain("hunter2"),
                () -> assertThat(back).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(String.valueOf(back)).doesNotContain("hunter2"),
                () -> assertThat(back).isEqualTo(secret));
    }
}
