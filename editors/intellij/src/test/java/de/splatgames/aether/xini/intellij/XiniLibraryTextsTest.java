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
import com.intellij.util.IncorrectOperationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the library texts packed into the plugin and the read-only files that show them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryTextsTest {

    @ParameterizedTest
    @ValueSource(strings = {"xini:clock", "xini:env", "xini:random"})
    @DisplayName("finds the text of a capability module below its module name")
    void findsCapabilityModules(final String uri) {
        final String text = XiniLibraryTexts.find(uri);

        assertNotNull(text);
        assertTrue(text.contains("\n#module xini." + uri.substring("xini:".length()) + "\n"), text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"xini:prelude/module", "xini:prelude/collections/list", "xini:prelude/core/any"})
    @DisplayName("finds the texts of the prelude by their paths")
    void findsPreludeTexts(final String uri) {
        final String text = XiniLibraryTexts.find(uri);

        assertNotNull(text);
        assertTrue(text.contains("\n#module xini.prelude\n"), text);
        assertFalse(text.contains("\r"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"xini:", "xini:nothing", "xini:prelude", "xini:prelude/", "xini:/clock", "xini:clock.xini",
            "xini:capability/clock", "xini:../META-INF/plugin", "xini:prelude/../clock", "xini:prelude//module",
            "xini:%63lock", "xini:Clock", "file:///w/clock.xini", "clock", ""})
    @DisplayName("has no text and no file for an address that names none")
    void unknownAddressesHaveNoText(final String uri) {
        assertNull(XiniLibraryTexts.find(uri));
        assertNull(XiniLibraryFile.find(uri));
    }

    @Test
    @DisplayName("tells a library address by its scheme")
    void schemeDecides() {
        assertTrue(XiniLibraryTexts.isLibrary("xini:nothing"));
        assertFalse(XiniLibraryTexts.isLibrary("file:///w/xini:clock"));
    }

    @Test
    @DisplayName("shows a text as one read-only file that the language server does not serve")
    void fileIsReadOnly() {
        final XiniLibraryFile file = XiniLibraryFile.find("xini:prelude/collections/list");

        assertNotNull(file);
        assertSame(file, XiniLibraryFile.find("xini:prelude/collections/list"));
        assertEquals("list.xini", file.getName());
        assertEquals("xini:prelude/collections/list", file.getPresentableUrl());
        assertEquals(XiniLibraryTexts.find("xini:prelude/collections/list"), file.getContent().toString());
        assertFalse(file.isWritable());
        assertThrows(IncorrectOperationException.class, () -> file.getOutputStream(this, 0, 0));
        assertFalse(XiniClientDescriptor.supports(file));
    }

    @Test
    @DisplayName("the client descriptor finds a library address itself and no other address")
    void descriptorFindsLibraryFiles() {
        final VirtualFile other = XiniLibraryFile.find("xini:env");
        final Function<String, VirtualFile> platform = (final String uri) -> other;

        assertSame(XiniLibraryFile.find("xini:clock"), XiniClientDescriptor.find("xini:clock", platform));
        assertNull(XiniClientDescriptor.find("xini:nothing", platform));
        assertSame(other, XiniClientDescriptor.find("file:///w/a.xini", platform));
    }

    @Test
    @DisplayName("names the file of a capability module after the module")
    void capabilityFileName() {
        final XiniLibraryFile file = XiniLibraryFile.find("xini:clock");

        assertNotNull(file);
        assertEquals("clock.xini", file.getName());
    }
}
