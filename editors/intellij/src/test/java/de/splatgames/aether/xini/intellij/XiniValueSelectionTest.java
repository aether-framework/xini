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

import java.util.List;
import java.util.regex.Pattern;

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
    @DisplayName("is the value of the added return")
    void found() {
        final String text = "fn f() -> string {\n    return \";\";\n} a = 1;\n";
        final TextRange value = XiniValueSelection.value(text, List.of(new TextRange(19, text.indexOf('}'))),
                Pattern.compile("return (.*);"));
        assertEquals("\";\"", value == null ? null : value.substring(text));
    }

    @Test
    @DisplayName("is the first one in a changed part, not one that stood there before")
    void outside() {
        final String text = "f(todo()); x(todo(), todo())";
        final Pattern written = Pattern.compile("(todo\\(\\))");
        final TextRange value = XiniValueSelection.value(text,
                List.of(new TextRange(10, 11), new TextRange(19, 27)), written);
        assertEquals(new TextRange(21, 27), value);
        assertNull(XiniValueSelection.value(text, List.of(new TextRange(10, 12)), written));
    }

    @Test
    @DisplayName("is looked for after every fix that writes todo()")
    void titles() {
        for (final String title : List.of("Create variant 'Slow' in 'M' and the missing arms",
                "Add the missing argument as `todo()`", "Change to `Zed { a: 1, b: todo() }`",
                "Surround with 'if'")) {
            final Pattern written = XiniValueSelection.written(title);
            assertEquals("(todo\\(\\))", written == null ? null : written.pattern(), title);
        }
        assertNull(XiniValueSelection.written("Remove unused 'a'"));
    }
}
