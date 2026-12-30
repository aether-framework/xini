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

package de.splatgames.aether.xini.intellij;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the text that stays visible when a part of a library text is folded.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryFoldingTest {

    @Test
    @DisplayName("keeps the first line of the declaration and skips its documentation")
    void keepsTheHead() {
        final String text = "/// Length.\n/// More.\nfn len(self) -> int;\n";

        assertEquals("fn len(self) -> int;", XiniLibraryFolding.placeholder(text, 0, text.length()));
    }

    @Test
    @DisplayName("closes a block that the first line opens")
    void closesBlock() {
        final String text = "script {\n  body\n}\n";

        assertEquals("script { ... }", XiniLibraryFolding.placeholder(text, 0, text.length()));
    }

    @Test
    @DisplayName("falls back to three dots when no line is left")
    void fallsBack() {
        final String text = "/// Only documentation.\n";

        assertEquals("...", XiniLibraryFolding.placeholder(text, 0, text.length()));
    }

    @Test
    @DisplayName("stays inside a range that is longer than the text")
    void staysInside() {
        assertEquals("type Box", XiniLibraryFolding.placeholder("type Box", 0, 100));
    }
}
