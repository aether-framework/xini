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

import com.intellij.openapi.util.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests which part of a changed text is selected as the made-up value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The made-up value of a quick fix")
class XiniValueSelectionTest {

    @Test
    @DisplayName("lies between the lead and the semicolon of its line")
    void found() {
        final String text = "fn f() -> string {\n    return \";\";\n} a = 1;\n";
        final TextRange value = XiniValueSelection.value(text, 19, text.indexOf('}'), "return ");
        assertEquals("\";\"", value == null ? null : value.substring(text));
    }

    @Test
    @DisplayName("is not taken from text outside the changed part")
    void outside() {
        final String text = "return 1;\nx\n";
        assertNull(XiniValueSelection.value(text, 10, 11, "return "));
        assertNull(XiniValueSelection.value("a", 0, 1, "return "));
    }
}
