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

import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.ValueFinding;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the outputs promised by the composite-value documentation regions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CompositeExamplesTest {

    @Test
    @DisplayName("ordinary string example decodes its tab escape")
    void decodesString() {
        assertEquals("a\tb", CompositeExamples.decodeString());
    }

    @Test
    @DisplayName("text block example strips indentation and joins its continued line")
    void decodesTextBlock() {
        assertEquals("Welcome to\n  XINI today\n", CompositeExamples.decodeTextBlock());
    }

    @Test
    @DisplayName("list example adapts every integer to long")
    void infersList() {
        assertEquals(List.of("List<long>", List.of(80L, 443L, 8080L)), CompositeExamples.inferList());
    }

    @Test
    @DisplayName("finding example reports the unquoted element at its source range")
    void infersFindings() {
        assertEquals(List.of(InferredValue.Status.REJECTED, ValueFinding.Kind.BARE_ELEMENT, 8, 13),
                CompositeExamples.inferFindings());
    }
}
