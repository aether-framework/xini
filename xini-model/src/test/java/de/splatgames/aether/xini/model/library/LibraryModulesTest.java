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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies how a module of the standard library is named, joined and checked.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryModulesTest {

    private static final String EMPTY_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final String ABC_HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    @DisplayName("a file includes units and checks; the other modules are always loaded")
    void namesTheModules() {
        assertThat(LibraryModules.includable()).containsExactly("checks", "units");
        assertThat(LibraryModules.isIncludable("units")).isTrue();
        assertThat(LibraryModules.isIncludable("prelude")).isFalse();
        assertThat(LibraryModules.isAlwaysLoaded("prelude")).isTrue();
        assertThat(LibraryModules.isAlwaysLoaded("env")).isTrue();
        assertThat(LibraryModules.isAlwaysLoaded("units")).isFalse();
    }

    @Test
    @DisplayName("a module has the identity xini:<id>, and only such an identity names a module")
    void mapsIdentities() {
        assertThat(LibraryModules.resource("units").canonical()).isEqualTo("xini:units");
        assertThat(LibraryModules.moduleOf(ResourceId.parse("xini:checks"))).isEqualTo("checks");
        assertThat(LibraryModules.moduleOf(ResourceId.parse("xini:prelude"))).isNull();
        assertThat(LibraryModules.moduleOf(ResourceId.parse("xini:units/si"))).isNull();
        assertThatThrownBy(() -> LibraryModules.resource("clock")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the hash is SHA-256 over the UTF-8 bytes in lower-case hexadecimal")
    void hashes() {
        assertThat(LibraryModules.sha256("")).isEqualTo(EMPTY_HASH);
        assertThat(LibraryModules.sha256("abc")).isEqualTo(ABC_HASH);
    }

    @Test
    @DisplayName("a part whose text differs from its recorded hash makes the module damaged")
    void detectsAlteredParts() {
        final LibraryPart first = new LibraryPart(ResourceId.parse("xini:demo"), "demo", "abc");
        final LibraryPart second = new LibraryPart(ResourceId.parse("xini:demo/more"), "demo", "");
        final Map<String, String> hashes = Map.of("xini:demo", ABC_HASH, "xini:demo/more", EMPTY_HASH);

        assertThat(LibraryModules.intact(List.of(first, second), hashes)).isTrue();
        assertThat(LibraryModules.intact(List.of(first,
                new LibraryPart(ResourceId.parse("xini:demo/more"), "demo", " ")), hashes)).isFalse();
        assertThat(LibraryModules.intact(List.of(first, second), Map.of("xini:demo", ABC_HASH))).isFalse();
        assertThat(LibraryModules.intact(List.of(), hashes)).isFalse();
    }

    @Test
    @DisplayName("the shipped modules pass their integrity check")
    void shippedModulesAreIntact() {
        assertThat(LibraryModules.isIntact("units")).isTrue();
        assertThat(LibraryModules.isIntact("checks")).isTrue();
    }

    @Test
    @DisplayName("the first part keeps its header; later parts lose header and file documentation")
    void joinsParts() {
        final LibraryPart first = new LibraryPart(ResourceId.parse("xini:demo"), "demo",
                "#![library]\n#xini 1.1\n#module xini.demo\n//! Demo.\n\na = 1\n");
        final LibraryPart second = new LibraryPart(ResourceId.parse("xini:demo/more"), "demo",
                "#![library]\n#xini 1.1\n#module xini.demo\n#scripts allow\n//! More.\nb = 2\n");

        assertThat(LibraryModules.join(List.of(first, second)).text())
                .isEqualTo("#xini 1.1\n#module xini.demo\n//! Demo.\n\na = 1\n\nb = 2\n");
    }

    @Test
    @DisplayName("an offset in the joined text maps back to its part")
    void locatesOffsets() {
        final String text = LibraryModules.text("units");
        final int offset = text.indexOf("#module");

        final LibraryModules.PartPlace place = LibraryModules.locate("units", offset);

        assertThat(place).isNotNull();
        assertThat(place.part().resource().canonical()).isEqualTo("xini:units/module");
        assertThat(place.part().text().substring(place.offset())).startsWith("#module xini.units");
        assertThat(LibraryModules.locate("units", text.length() + 1)).isNull();
    }
}
