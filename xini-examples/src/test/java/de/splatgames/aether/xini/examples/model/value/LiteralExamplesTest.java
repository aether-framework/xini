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

import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the compiled literal-classification documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralExamplesTest {

    @Test
    @DisplayName("classification example returns integer type value and radix")
    void classifyLiteral() {
        assertEquals(List.of(XiniValueKind.INTEGER, "int", 65535, 16), LiteralExamples.classifyLiteral());
    }

    @Test
    @DisplayName("finding example returns the size correction")
    void classifyFindings() {
        assertEquals(List.of(true, LiteralFinding.Kind.NEAR_LITERAL, "a size", "10MB"),
                LiteralExamples.classifyFindings());
    }

    @Test
    @DisplayName("conformance example returns decimal value and mismatch")
    void conformValue() {
        assertEquals(List.of(new BigDecimal("19.90"), Conformance.Outcome.MISMATCH),
                LiteralExamples.conformValue());
    }

    @Test
    @DisplayName("INI access example classifies only bare text")
    void accessIniValue() {
        assertEquals(List.of(XiniValueKind.INTEGER, XiniValueKind.TEXT), LiteralExamples.accessIniValue());
    }

    @Test
    @DisplayName("unit example returns exact nanoseconds and canonical minutes")
    void unitLiterals() {
        assertEquals(List.of(UnitLiterals.Outcome.VALUE, new BigInteger("5400000000000"), "90min"),
                LiteralExamples.unitLiterals());
    }
}
