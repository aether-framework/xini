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

package de.splatgames.aether.xini.examples.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled value documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueExamplesTest {

    @Test
    @DisplayName("quantity basics return the documented exact conversions")
    void quantityBasics() {
        assertEquals(List.of("90sec", 90L, "sec", 12000L), ValueExamples.quantityBasics());
    }

    @Test
    @DisplayName("quantity parsing returns the documented count and nullable failure")
    void quantityParse() {
        assertEquals(List.of(1_800L, true), ValueExamples.quantityParse());
    }

    @Test
    @DisplayName("the quantity amount is exact in the written unit")
    void quantityAmount() {
        assertEquals(List.of("1.5", "minute"), ValueExamples.quantityAmount());
    }

    @Test
    @DisplayName("value basics return kind type literal and Java list")
    void valueBasics() {
        assertEquals(List.of(XiniValueKind.INTEGER, XiniType.STRING, "[1, 2]", List.of(1, 2)),
                ValueExamples.valueBasics());
    }

    @Test
    @DisplayName("sealed switch handles scalar and composite carriers")
    void valueSwitch() {
        assertEquals("7", ValueExamples.valueSwitch(XiniValue.of(7)));
        assertEquals("[1]", ValueExamples.valueSwitch(XiniValue.of(List.of(XiniValue.of(1)))));
    }

    @Test
    @DisplayName("display example shows XINI literals, a mask and a script without its source")
    void valueDisplay() {
        assertEquals(List.of("50", "[1, 2]", "***", "${ <15 characters at app.xini:4:12> }"),
                ValueExamples.valueDisplay());
    }

    @Test
    @DisplayName("masked value example shows two masks and the payload type")
    void maskedValue() {
        assertEquals(List.of("***", "***", "string"), ValueExamples.maskedValue());
    }

    @Test
    @DisplayName("script source example keeps source out of its description")
    void scriptSource() {
        assertEquals(List.of("ScriptText[app.xini:7:16, 16 chars]", " self.cores * 2 "),
                ValueExamples.scriptSource());
    }

    @Test
    @DisplayName("value diagnostic example finds its bundled explanation")
    void explainValueCode() {
        assertTrue(ValueExamples.explainValueCode());
    }
}
