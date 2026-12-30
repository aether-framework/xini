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

package de.splatgames.aether.xini.examples;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles and executes every quantity documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityExamplesTest {

    @Test
    void theCountIsInTheBaseUnitOfTheDeclaredType() {
        assertEquals(List.of(1_800L, "Ticks"), QuantityExamples.quantityCount());
    }

    @Test
    void theAmountFollowsTheUnitsTheFileWrites() {
        assertEquals(List.of("1.5", "minute"), QuantityExamples.quantityAmountRead());
    }

    @Test
    void triadReturnsPresentFallbackAndNullableValues() {
        assertEquals(List.of(1_800L, "Ticks", true, true), QuantityExamples.quantityTriad());
    }

    @Test
    void lenientReadParsesTextWithTheDeclaredType() {
        assertEquals(40L, QuantityExamples.quantityLenient());
    }

    @Test
    void declaredTypesAreListedInOrder() {
        assertEquals(List.of("Ticks over long", "Health over int"), QuantityExamples.quantityTypes());
    }

    @Test
    void registeredRecordReadsKeysAndListElements() {
        assertEquals(List.of(60L, 20L, 40L), QuantityExamples.quantityRegistration());
    }

    @Test
    void codecAndBindOptionsReadTheSameCount() {
        assertEquals(List.of(60L, 60L), QuantityExamples.quantityCodecs());
    }

    @Test
    void writesKeepOrPickTheirUnit() {
        assertEquals("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nrespawn: Ticks = 4sec\ndelay: Ticks = 50t\n",
                QuantityExamples.quantityWrite());
    }

    @Test
    void aQuantityKeyChecksAndSets() {
        assertEquals(List.of(100L, "5sec"), QuantityExamples.quantityKey());
    }

    @Test
    void anUndeclaredKeyShowsTheDeclarationToWrite() {
        final List<String> result = QuantityExamples.quantityUndeclared();
        assertEquals("XINI5001", result.get(0));
        assertTrue(result.get(1).contains("declare the key as `respawn: Ticks = 3sec`, or read it with "
                + "`lenient().getQuantity(path, type)`"), result.get(1));
    }
}
