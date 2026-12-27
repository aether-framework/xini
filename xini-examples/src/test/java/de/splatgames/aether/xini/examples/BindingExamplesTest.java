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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every compiled binding example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindingExamplesTest {

    @Test
    void bindsThePublicRecordExample() {
        assertEquals(new BindingExamples.Server("localhost", 25565, 100,
                new BindingExamples.Tls(true, "server.pem"), Optional.empty()), BindingExamples.bindRecord());
    }

    @Test
    void mapsTheZeroReflectionExample() {
        assertEquals(new BindingExamples.Tls(true, "server.pem"), BindingExamples.bindMapper());
    }

    @Test
    void composesTheCodecExample() {
        assertEquals(new BindingExamples.PortRange(9000, 9002), BindingExamples.bindCodec());
    }

    @Test
    void returnsTheTryBindCodes() {
        assertEquals(List.of("XINI5051", "XINI5051", "XINI5051"), BindingExamples.bindTry());
    }

    @Test
    void bindsTheCallerLookupExample() {
        assertEquals(8080, BindingExamples.bindLookup());
    }

    @Test
    void aMissingSubSectionIsReportedWithTheComponentAndTheNamesLookedFor() {
        final List<Object> result = BindingExamples.bindMissingKey();
        assertEquals(List.of("XINI5051"), result.get(0));
        assertEquals("no key for component `tls` of `de.splatgames.aether.xini.examples.BindingExamples$Server`",
                result.get(1));
        final String rendered = (String) result.get(2);
        assertTrue(rendered.contains("looked for `tls` in section `server`"), rendered);
    }

    @Test
    void readsTheTypeTokenExample() {
        assertEquals(List.of(List.of(1), List.of(2, 3)), BindingExamples.readTypeToken());
    }

    @Test
    void bindsTheRelaxedEnumExample() {
        assertEquals(BindingExamples.Speed.VERY_FAST, BindingExamples.bindRelaxedEnums());
    }
}
