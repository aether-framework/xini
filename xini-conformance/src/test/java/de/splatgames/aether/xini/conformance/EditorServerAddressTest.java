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

package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how the answers of the server are named relative to the workspace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("addresses in the answers of the server")
final class EditorServerAddressTest {

    @Test
    @DisplayName("the case of a drive letter does not matter")
    void driveLetter() {
        assertThat(EditorServer.relative("file:///C:/w/", "file:///c:/w/a.xini")).isEqualTo("a.xini");
        assertThat(EditorServer.relative("file:///c:/w/", "in `file:///C:/w/sub/a.xini`")).isEqualTo("in `sub/a.xini`");
        assertThat(EditorServer.relative("file:///w/", "file:///w/a.xini")).isEqualTo("a.xini");
    }
}
