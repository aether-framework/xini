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

package de.splatgames.aether.xini.lsp.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how the versions of the library are read and ordered.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryVersionTest {

    @Test
    @DisplayName("every version of a later major is above all of XINI 1, and a rank is written as it was read")
    void ordersMajors() {
        assertThat(LibraryVersion.rank("1.0")).isZero();
        assertThat(LibraryVersion.rank("1.9999")).isLessThan(LibraryVersion.rank("2.0"));
        assertThat(LibraryVersion.rank("2.1")).isGreaterThan(LibraryVersion.rank("2.0"));
        for (final String version : new String[] {"1.0", "1.1", "2.0", "12.34"}) {
            assertThat(LibraryVersion.text(LibraryVersion.rank(version))).isEqualTo(version);
        }
        for (final String wrong : new String[] {null, "", "1", "0.1", "1.01", "one", "1.1.1"}) {
            assertThat(LibraryVersion.rank(wrong)).as(String.valueOf(wrong)).isEqualTo(-1);
        }
    }
}
