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

package de.splatgames.aether.xini.model.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies resolver-origin classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OriginKindTest {

    @Test
    @DisplayName("origin kinds have their frozen order")
    void declaresFiveKindsInOrder() {
        assertThat(OriginKind.values()).containsExactly(
                OriginKind.FILE, OriginKind.CLASSPATH, OriginKind.MEMORY, OriginKind.HOST,
                OriginKind.LIBRARY);
    }

    @Test
    @DisplayName("only host origins lack observed raw bytes")
    void onlyHostHasNoRawBytes() {
        assertThat(OriginKind.FILE.hasRawBytes()).isTrue();
        assertThat(OriginKind.CLASSPATH.hasRawBytes()).isTrue();
        assertThat(OriginKind.MEMORY.hasRawBytes()).isTrue();
        assertThat(OriginKind.LIBRARY.hasRawBytes()).isTrue();
        assertThat(OriginKind.HOST.hasRawBytes()).isFalse();
    }
}
