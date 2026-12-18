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
 * Verifies file query keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileKeyTest {
    @Test
    @DisplayName("file keys identify the root structurally")
    void identifiesRoot() {
        final LoadKey load = LoadKey.of(ResourceId.parse("mem:/app.ini"));
        final FileKey key = new FileKey(load, ResourceId.parse("mem:/app.ini"));
        assertThat(key.isRoot()).isTrue();
        assertThat(key).hasToString("FileKey[mem:/app.ini]");
        assertThatThrownBy(() -> new FileKey(null, key.resource())).isInstanceOf(NullPointerException.class);
    }
}
