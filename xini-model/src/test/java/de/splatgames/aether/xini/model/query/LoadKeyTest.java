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
package de.splatgames.aether.xini.model.query;

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies load query keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadKeyTest {
    @Test
    @DisplayName("load keys validate labels and render bounded identities")
    void validatesAndRenders() {
        final LoadKey key = LoadKey.of(ResourceId.parse("mem:/app.ini"));
        assertThat(key).hasToString("LoadKey[mem:/app.ini]");
        assertThat(new LoadKey(key.root(), "lsp")).hasToString("LoadKey[mem:/app.ini#lsp]");
        assertThatThrownBy(() -> new LoadKey(key.root(), "x".repeat(65)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LoadKey.of(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("root");
    }
}
