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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the value contract of a library part.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryPartTest {

    @Test
    @DisplayName("every component is required")
    void rejectsNull() {
        final ResourceId resource = ResourceId.parse("xini:clock/time");

        assertThatThrownBy(() -> new LibraryPart(null, "clock", "")).isInstanceOf(NullPointerException.class)
                .hasMessage("resource");
        assertThatThrownBy(() -> new LibraryPart(resource, null, "")).isInstanceOf(NullPointerException.class)
                .hasMessage("module");
        assertThatThrownBy(() -> new LibraryPart(resource, "clock", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("text");
    }

    @Test
    @DisplayName("the description names the part and never shows its text")
    void describesItselfWithoutTheText() {
        assertThat(new LibraryPart(ResourceId.parse("xini:clock/time"), "clock", "#xini 1.1\n"))
                .hasToString("LibraryPart[xini:clock/time, 10 characters]");
    }

    @Test
    @DisplayName("parts that differ only in their text hash apart")
    void hashesTheText() {
        final ResourceId resource = ResourceId.parse("xini:clock/time");

        assertThat(new LibraryPart(resource, "clock", "a").hashCode())
                .isNotEqualTo(new LibraryPart(resource, "clock", "b").hashCode());
    }
}
