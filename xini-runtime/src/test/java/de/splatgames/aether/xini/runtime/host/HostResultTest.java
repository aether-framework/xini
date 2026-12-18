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

import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the three outcomes of a host function and what they refuse to carry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostResultTest {

    @Test
    @DisplayName("each factory yields its kind and only its payload")
    void factoriesYieldTheirKind() {
        final HostResult value = HostResult.of(XiniValue.of(5));
        final HostResult none = HostResult.none();
        final HostResult error = HostResult.error(XiniValue.of("bad"));

        assertAll(
                () -> assertThat(value.kind()).isEqualTo(HostResult.Kind.VALUE),
                () -> assertThat(value.valueOrNull()).isEqualTo(XiniValue.of(5)),
                () -> assertThat(value.errorOrNull()).isNull(),
                () -> assertThat(none.kind()).isEqualTo(HostResult.Kind.NONE),
                () -> assertThat(none.valueOrNull()).isNull(),
                () -> assertThat(none.errorOrNull()).isNull(),
                () -> assertThat(error.kind()).isEqualTo(HostResult.Kind.ERROR),
                () -> assertThat(error.valueOrNull()).isNull(),
                () -> assertThat(error.errorOrNull()).isEqualTo(XiniValue.of("bad")));
    }

    @Test
    @DisplayName("none is one shared instance")
    void noneIsShared() {
        assertThat(HostResult.none()).isSameAs(HostResult.none());
    }

    @Test
    @DisplayName("null payloads are rejected")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> HostResult.of(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> HostResult.error(null))
                        .withMessage("error"));
    }

    @Test
    @DisplayName("a secret or an unevaluated script cannot leave a host function")
    void rejectsSecretAndScript() {
        final XiniValue secret = XiniValue.secret(XiniValue.of("marker-secret"));
        final XiniValue script = new XiniValue.Script(ScriptText.of("marker-script", "test.xini", 1, 1));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HostResult.of(secret))
                        .withMessageNotContaining("marker"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HostResult.of(script))
                        .withMessageNotContaining("marker"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HostResult.error(secret))
                        .withMessageNotContaining("marker"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HostResult.error(script))
                        .withMessageNotContaining("marker"));
    }

    @Test
    @DisplayName("equality covers kind and payload")
    void equalityCoversKindAndPayload() {
        assertAll(
                () -> assertThat(HostResult.of(XiniValue.of(5))).isEqualTo(HostResult.of(XiniValue.of(5)))
                        .hasSameHashCodeAs(HostResult.of(XiniValue.of(5))),
                () -> assertThat(HostResult.of(XiniValue.of(5))).isNotEqualTo(HostResult.error(XiniValue.of(5))),
                () -> assertThat(HostResult.of(XiniValue.of(5))).isNotEqualTo(HostResult.of(XiniValue.of(6))),
                () -> assertThat(HostResult.none()).isNotEqualTo(HostResult.of(XiniValue.of(5))));
    }

    @Test
    @DisplayName("results of the same kind with different values hash apart")
    void hashesSpread() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 100; index++) {
            hashes.add(HostResult.of(XiniValue.of(index)).hashCode());
            hashes.add(HostResult.error(XiniValue.of(index)).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThan(190);
    }

    @Test
    @DisplayName("toString names the kind and never the payload")
    void toStringHidesPayload() {
        assertAll(
                () -> assertThat(HostResult.of(XiniValue.of("marker-value")).toString())
                        .isEqualTo("HostResult[VALUE]"),
                () -> assertThat(HostResult.error(XiniValue.of("marker-error")).toString())
                        .isEqualTo("HostResult[ERROR]"),
                () -> assertThat(HostResult.none().toString()).isEqualTo("HostResult[NONE]"));
    }
}
