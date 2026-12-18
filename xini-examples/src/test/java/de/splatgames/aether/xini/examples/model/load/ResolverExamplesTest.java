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

package de.splatgames.aether.xini.examples.model.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled resolver examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResolverExamplesTest {

    @Test
    @DisplayName("content hash example round-trips")
    void contentHashRoundTrips() {
        assertTrue(ResolverExamples.contentHash());
    }

    @Test
    @DisplayName("file image example retains mark and CRLF")
    void fileImageRetainsFacts() {
        assertEquals(List.of("UTF-8", 3, "\r\n", true), ResolverExamples.fileImage());
    }

    @Test
    @DisplayName("include path example exposes normal form and portability")
    void includePathExposesNormalForm() {
        assertEquals("conf/db.xini portable=false", ResolverExamples.checkIncludePath());
    }

    @Test
    @DisplayName("include code example finds the packaged explanation")
    void includeCodeFindsExplanation() {
        assertTrue(ResolverExamples.explainIncludeCode());
    }

    @Test
    @DisplayName("resolver example reads the memory file")
    void resolverReadsMemory() {
        assertEquals("2c2853cf9f33be01e704123c5560f2965e48fc2ce8d2893813464fb8781ebee7",
                ResolverExamples.resolveAndRead());
    }
}
