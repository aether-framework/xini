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

package de.splatgames.aether.xini.lsp.navigation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how messages write paths.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("paths in messages")
final class ShownPathTest {

    @Test
    @DisplayName("a drive letter is written in upper case")
    void driveLetter() {
        assertThat(UsesSearch.upperDrive("c:\\Users\\a.xini")).isEqualTo("C:\\Users\\a.xini");
        assertThat(UsesSearch.upperDrive("C:\\a.xini")).isEqualTo("C:\\a.xini");
    }

    @Test
    @DisplayName("every other path stays as it is")
    void otherPaths() {
        assertThat(UsesSearch.upperDrive("/c:/a.xini")).isEqualTo("/c:/a.xini");
        assertThat(UsesSearch.upperDrive("\\\\server\\share\\a.xini"))
                .isEqualTo("\\\\server\\share\\a.xini");
        assertThat(UsesSearch.upperDrive("c:")).isEqualTo("c:");
    }
}
