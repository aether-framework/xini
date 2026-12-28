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

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the addresses of the library texts and the list of modules.
 *
 * <p>The files behind the addresses need a running IDE; the task {@code ideCheck} looks at them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryTest {

    @ParameterizedTest
    @ValueSource(strings = {"xini:clock/module", "xini:clock/time", "xini:env/module", "xini:env/variables",
            "xini:random/module", "xini:random/numbers"})
    @DisplayName("finds the texts of the capability modules by their paths")
    void findsCapabilityModules(final String uri) {
        final String text = XiniLibrary.text(uri);

        assertNotNull(text);
        assertTrue(text.contains("\n#module xini." + uri.substring("xini:".length(), uri.indexOf('/')) + "\n"), text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"xini:units/module", "xini:units/length", "xini:checks/module", "xini:checks/rules"})
    @DisplayName("finds the texts that go to declaration opens from an include of a module and from its names")
    void findsIncludableModules(final String uri) {
        final String text = XiniLibrary.text(uri);

        assertNotNull(text);
        assertTrue(text.contains("\n#module xini." + uri.substring("xini:".length(), uri.indexOf('/')) + "\n"), text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"xini:prelude/module", "xini:prelude/collections/list", "xini:prelude/core/any"})
    @DisplayName("finds the texts of the prelude by their paths")
    void findsPreludeTexts(final String uri) {
        final String text = XiniLibrary.text(uri);

        assertNotNull(text);
        assertTrue(text.contains("\n#module xini.prelude\n"), text);
        assertFalse(text.contains("\r"));
    }

    @ParameterizedTest
    @CsvSource({"xini:clock/time, clock/time.xini", "xini:prelude/module, prelude/module.xini",
            "xini:prelude/collections/list, prelude/collections/list.xini"})
    @DisplayName("an address and the path of its text lead to each other")
    void addressAndEntryAgree(final String uri, final String entry) {
        assertEquals(entry, XiniLibrary.entry(uri));
        assertEquals(uri, XiniLibrary.addressOf(entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {"xini:", "xini:nothing", "xini:prelude", "xini:prelude/", "xini:clock",
            "xini:/clock/time", "xini:clock/time.xini", "xini:capability/clock",
            "xini:../META-INF/plugin", "xini:prelude/../clock/time", "xini:prelude//module", "xini:%63lock/time",
            "xini:prelude/%2e%2e/clock/time", "xini:Clock/time", "xini:clock/", "xini:prelude\\module",
            "xini:modules", "file:///w/clock.xini", "clock", ""})
    @DisplayName("has no text and no file for an address that names none")
    void unknownAddressesHaveNoText(final String uri) {
        assertNull(XiniLibrary.entry(uri));
        assertNull(XiniLibrary.text(uri));
        assertNull(XiniLibrary.file(uri));
        assertNull(XiniLibraryIndex.of(uri));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".xini", "clock", "clock.txt", "clock.XINI", "Clock.xini", "prelude/../clock.xini",
            "/clock.xini", "prelude//module.xini", "modules.txt", "prelude\\module.xini"})
    @DisplayName("a path of another form has no address")
    void otherPathsHaveNoAddress(final String entry) {
        assertNull(XiniLibrary.addressOf(entry));
    }

    @Test
    @DisplayName("tells a library address by its scheme")
    void schemeDecides() {
        assertTrue(XiniLibrary.isLibrary("xini:nothing"));
        assertFalse(XiniLibrary.isLibrary("file:///w/xini:clock"));
    }

    @Test
    @DisplayName("the client descriptor asks the platform only for addresses outside the library")
    void descriptorFindsOtherFiles() {
        final VirtualFile other = new LightVirtualFile("a.xini");
        final Function<String, VirtualFile> platform = (final String uri) -> other;

        assertNull(XiniClientDescriptor.find("xini:nothing", platform));
        assertSame(other, XiniClientDescriptor.find("file:///w/a.xini", platform));
    }

    @Test
    @DisplayName("a file outside a jar is no library text, whatever its name")
    void otherFilesHaveNoAddress() {
        assertNull(XiniLibrary.address(new LightVirtualFile("clock.xini")));
    }

    @Test
    @DisplayName("reads the modules in the order of the list")
    void readsModules() {
        assertEquals(List.of(new XiniLibrary.Module("xini:box", "9.8.7", "box.xini"),
                        new XiniLibrary.Module("xini:lid", "9.8.7", "lid.xini")),
                XiniLibrary.parseModules(LibraryFixture.read("xini-library/modules.txt")));
        assertEquals(List.of(new XiniLibrary.Module("xini:prelude", "1", "prelude")),
                XiniLibrary.parseModules("xini:prelude\t1\tprelude"));
    }

    @Test
    @DisplayName("leaves out a module line of another form")
    void skipsDamagedModules() {
        assertEquals(List.of(), XiniLibrary.parseModules(""));
        assertEquals(List.of(new XiniLibrary.Module("c", "1", "c.xini")), XiniLibrary.parseModules(
                "a\t1\n\t1\ta.xini\nb\t1\t../b.xini\nb\t1\t\nb\t1\tb.xini\tmore\nc\t1\tc.xini\n"));
    }
}
