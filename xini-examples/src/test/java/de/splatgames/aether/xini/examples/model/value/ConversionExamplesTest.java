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

import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the compiled conversion documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConversionExamplesTest {

    @Test
    @DisplayName("strict conversion example distinguishes conversion mismatch and range")
    void convertValue() {
        assertEquals(List.of(new XiniConversion.Converted(8080L), true, true), ConversionExamples.convertValue());
    }

    @Test
    @DisplayName("outcome example handles successful mismatched and out-of-range integers")
    void convertOutcome() {
        assertEquals("value 5", ConversionExamples.convertOutcome(XiniValue.of(5L)));
        assertEquals("string is not int", ConversionExamples.convertOutcome(XiniValue.of("5")));
        assertEquals("does not fit int", ConversionExamples.convertOutcome(XiniValue.of(3_000_000_000L)));
    }

    @Test
    @DisplayName("lenient conversion example reads zero padded boolean and duration values")
    void convertLenient() {
        assertEquals(List.of(true, new XiniConversion.Converted(7), new XiniConversion.Converted(true),
                new XiniConversion.Converted(Duration.ofSeconds(30))), ConversionExamples.convertLenient());
    }
}
