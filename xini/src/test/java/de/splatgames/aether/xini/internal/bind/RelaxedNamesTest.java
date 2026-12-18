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

package de.splatgames.aether.xini.internal.bind;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins exact and relaxed record-component candidate derivation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelaxedNamesTest {

    @Test
    void derivesTheSpecifiedAcronymAwareCandidates() {
        assertAll(
                () -> assertThat(RelaxedNames.candidates("maxPlayers", true))
                        .containsExactly("maxPlayers", "max_players", "max-players"),
                () -> assertThat(RelaxedNames.candidates("max_players", true))
                        .containsExactly("max_players", "max-players"),
                () -> assertThat(RelaxedNames.candidates("port", true)).containsExactly("port"),
                () -> assertThat(RelaxedNames.candidates("baseURL", true))
                        .containsExactly("baseURL", "base_url", "base-url"),
                () -> assertThat(RelaxedNames.candidates("HTTPServer", true))
                        .containsExactly("HTTPServer", "http_server", "http-server"),
                () -> assertThat(RelaxedNames.candidates("x2Y", true))
                        .containsExactly("x2Y", "x2_y", "x2-y"),
                () -> assertThat(RelaxedNames.candidates("ÉValue", true))
                        .containsExactly("ÉValue", "Évalue"));
    }

    @Test
    void exactModeReturnsOnlyTheDeclaredName() {
        assertThat(RelaxedNames.candidates("HTTPServer", false)).containsExactly("HTTPServer");
    }

    @Test
    void rejectsMissingNames() {
        assertAll(
                () -> assertThatThrownBy(() -> RelaxedNames.candidates(null, true))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> RelaxedNames.candidates("", true))
                        .isInstanceOf(IllegalArgumentException.class));
    }
}
