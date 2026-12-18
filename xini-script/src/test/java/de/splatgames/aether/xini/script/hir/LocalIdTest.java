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

package de.splatgames.aether.xini.script.hir;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the identity of a local variable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocalIdTest {

    @Test
    @DisplayName("an identity keeps its index and name")
    void keepsComponents() {
        final LocalId id = new LocalId(3, "port");

        assertThat(id.index()).isEqualTo(3);
        assertThat(id.name()).isEqualTo("port");
    }

    @Test
    @DisplayName("a negative index and an empty name are rejected")
    void rejectsInvalidComponents() {
        assertThatThrownBy(() -> new LocalId(-1, "x")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
        assertThatThrownBy(() -> new LocalId(0, "")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a null name is rejected")
    void rejectsNullName() {
        assertThatThrownBy(() -> new LocalId(0, null)).isInstanceOf(NullPointerException.class)
                .hasMessage("name");
    }

    @Test
    @DisplayName("two shadowing locals of one name differ by index")
    void shadowingLocalsDiffer() {
        assertThat(new LocalId(1, "x")).isNotEqualTo(new LocalId(2, "x")).isEqualTo(new LocalId(1, "x"));
        assertThat(new LocalId(1, "x").hashCode()).isNotEqualTo(new LocalId(2, "x").hashCode());
    }
}
