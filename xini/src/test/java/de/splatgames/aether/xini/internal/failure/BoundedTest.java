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

package de.splatgames.aether.xini.internal.failure;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests bounded diagnostic argument rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BoundedTest {

    @Test
    void headAndTailPreserveShortTextAndBoundLongText() {
        assertThat(Bounded.head("short")).isEqualTo("short");
        assertThat(Bounded.tail("short")).isEqualTo("short");
        final String longText = "x".repeat(300);
        assertThat(Bounded.head(longText)).hasSize(63).endsWith("...");
        assertThat(Bounded.tail(longText)).hasSize(63).startsWith("...");
    }

    @Test
    void oneLineEscapesEveryUnicodeLineTerminator() {
        assertThat(Bounded.oneLine("a\rb\nc\u0085d e f"))
                .isEqualTo("a\\rb\\nc\\u0085d\\u2028e\\u2029f");
    }
}
