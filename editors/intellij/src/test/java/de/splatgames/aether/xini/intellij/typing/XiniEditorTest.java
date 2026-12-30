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

package de.splatgames.aether.xini.intellij.typing;

import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Tests that a XINI file opens in an editor and takes keys.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("A XINI file in an editor")
class XiniEditorTest extends EditorTest {

    @Test
    @DisplayName("takes a key, and undo takes the key back")
    void takesKeys() {
        this.open("a.xini", "port = 8|\n");
        assertInstanceOf(XiniPsiFile.class, this.ide().getFile());

        this.press("0");
        assertEquals("port = 80|\n", this.shown());

        this.undo();
        assertEquals("port = 8|\n", this.shown());
    }
}
