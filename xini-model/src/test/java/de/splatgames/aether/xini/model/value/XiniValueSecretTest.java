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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies masking, payload-aware equality and type-only hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniValueSecretTest {

    @Test
    @DisplayName("every untyped rendering masks each four-character marker window")
    void masksEveryUntypedView() {
        final String marker = "ZXQJPRIVATEVALUEKLMN";
        final XiniValue.Secret secret = XiniValue.secret(new XiniValue.Text(marker,
                de.splatgames.aether.xini.model.type.XiniType.STRING, "\"" + marker + "\""));
        final List<String> renderings = List.of(secret.toString(), secret.text(), String.valueOf(secret), "" + secret,
                List.of(secret).toString(), Optional.of(secret).toString(), Objects.toString(secret),
                new IllegalStateException("value: " + secret).getMessage(), String.valueOf(secret.toJava()));
        for (int start = 0; start <= marker.length() - 4; start++) {
            final String window = marker.substring(start, start + 4);
            assertThat(renderings).allSatisfy(rendering -> assertThat(rendering).doesNotContain(window));
        }
        assertAll(
                () -> assertThat(secret.text()).isEqualTo(XiniValue.MASK),
                () -> assertThat(secret.sourceText()).isNull(),
                () -> assertThat(secret.toJava()).isSameAs(secret),
                () -> assertThat(secret.reveal().text()).isEqualTo(marker));
    }

    @Test
    @DisplayName("masking is idempotent and equality still observes payload changes")
    void equalityObservesPayload() {
        final XiniValue.Secret first = XiniValue.secret(XiniValue.of("a"));
        final XiniValue.Secret same = XiniValue.secret(XiniValue.of("a"));
        final XiniValue.Secret changed = XiniValue.secret(XiniValue.of("b"));
        assertAll(
                () -> assertThat(XiniValue.secret(first)).isSameAs(first),
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).isNotEqualTo(changed),
                () -> assertThat(first.hashCode()).isEqualTo(changed.hashCode()),
                () -> assertThat(XiniValue.secret(XiniValue.of(true)).hashCode())
                        .isEqualTo(XiniValue.secret(XiniValue.of(false)).hashCode()),
                () -> assertThat(first).isNotEqualTo(first.reveal()));
    }
}
