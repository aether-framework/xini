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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles and executes every section-view documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionExamplesTest {

    @Test
    void sectionViewReadsRelativeValuesAndListsKeys() {
        assertEquals(List.of(8080, true, List.of("host", "port"),
                        List.of("host", "port", "tls.enabled", "limits.upload.max_bytes"), 2, false, 4),
                SectionExamples.facadeSections());
    }

    @Test
    void sectionMapsPreserveFlatTreeAndOpaqueIniShapes() {
        final List<Object> result = SectionExamples.facadeSectionMaps();
        assertEquals("{log=true, log.level=info}", result.get(0).toString());
        assertEquals("{log={$value=true, level=info}}", result.get(1).toString());
        assertEquals(List.of("\"server.tls\".cert"), result.get(2));
        assertEquals("a.pem", result.get(3));
    }

    @Test
    void treeWrapsAnInlineTableValueUnderMap() {
        final List<Map<String, Object>> result = SectionExamples.facadeTreeMapWrapper();
        assertEquals("{s={limits={a=1}}}", result.get(0).toString());
        assertEquals("{s={limits={$map={a=1}}}}", result.get(1).toString());
    }

    @Test
    void computedListingsOmitOrShowTheScriptWithoutRunningIt() {
        final List<Map<String, Object>> result = SectionExamples.facadeComputedListings();
        assertEquals("{base=2}", result.get(0).toString());
        assertEquals("{base=2, d=${ self.base * 2 }}", result.get(1).toString());
    }

    @Test
    void scriptTextShowsTheSourceOfAComputedKey() {
        final XiniConfig computed = Xini.loader().scripts(ScriptMode.TEXT)
                .load(XiniSource.text("app.xini", "#xini 1\n#scripts text\nlimit = ${ 2 * 8 }\n"));
        final XiniConfig plain = Xini.parse("#xini 1\nlimit = \"16\"\n");
        assertEquals("3:11  2 * 8 ", SectionExamples.facadeScriptText(computed));
        assertEquals("16", SectionExamples.facadeScriptText(plain));
    }

    @Test
    void scriptFailureNamesTheTrapAndThePath() {
        final XiniConfig good = Xini.loader().scripts(ScriptMode.ALLOW)
                .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nlimit = ${ 2 * 8 }\n"));
        final XiniConfig bad = Xini.loader().scripts(ScriptMode.ALLOW)
                .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nzero = 0\nlimit = ${ 16 / self.zero }\n"));
        assertEquals(List.of("16"), SectionExamples.facadeScriptFailed(good));
        assertEquals(List.of("XINI3002", "limit"), SectionExamples.facadeScriptFailed(bad));
    }

    @Test
    void worldViewReadsRelativeKeysAndSubSections() {
        assertEquals(List.of("Avalon", 120, -40), SectionExamples.sectionWorld());
    }

    @Test
    void childrenAreWalkedInFileOrder() {
        final Map<String, Integer> borders = SectionExamples.sectionChildren();
        assertEquals(List.of("overworld", "nether", "lobby"), List.copyOf(borders.keySet()));
        assertEquals(6000, borders.get("overworld"));
        assertEquals(750, borders.get("nether"));
        assertEquals(null, borders.get("lobby"));
    }

    @Test
    void listingShowsOwnKeysDeepKeysAndTheFlatMap() {
        final List<Object> result = SectionExamples.sectionListing();
        assertEquals(List.of("name"), result.get(0));
        assertEquals(List.of("name", "spawn.x"), result.get(1));
        assertEquals("{name=Avalon, spawn.x=120}", result.get(2).toString());
    }

    @Test
    void aMissingSectionIsAViewThatDoesNotExistAndARequiredOneFails() {
        final List<Object> result = SectionExamples.sectionMissing();
        assertEquals(false, result.get(0));
        assertEquals("XINI5000", result.get(1));
        final String message = (String) result.get(2);
        assertTrue(message.contains("key `lobby` does not exist"), message);
        assertTrue(message.contains("no header names `lobby` and no key lies below it"), message);
    }
}
