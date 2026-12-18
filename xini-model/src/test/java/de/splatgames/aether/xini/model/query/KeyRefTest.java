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
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies declaration-chain query keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyRefTest {
    @Test
    @DisplayName("key references reject root and hash shared suffixes apart")
    void validatesAndHashes() {
        final LoadKey load = LoadKey.of(ResourceId.parse("mem:/app.ini"));
        assertThatThrownBy(() -> new KeyRef(load, XiniPath.root())).isInstanceOf(IllegalArgumentException.class);
        assertThat(IntStream.range(0, 1_000)
                .map(index -> new KeyRef(load, XiniPath.of("s" + index, "port")).hashCode())
                .distinct().count()).isGreaterThanOrEqualTo(990);
    }
}
