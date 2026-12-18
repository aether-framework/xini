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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies which file names start the XINI language server without loading the IntelliJ Platform.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniFilesTest {

    @Test
    @DisplayName("supports the xini extension in lower case")
    void supportsLowerCaseExtension() {
        assertTrue(XiniFiles.supports("xini", false));
    }

    @Test
    @DisplayName("supports the xini extension in upper case")
    void supportsUpperCaseExtension() {
        assertTrue(XiniFiles.supports("XINI", false));
    }

    @Test
    @DisplayName("supports the xini extension in mixed case")
    void supportsMixedCaseExtension() {
        assertTrue(XiniFiles.supports("Xini", false));
    }

    @Test
    @DisplayName("does not claim ini files that the user has not associated")
    void rejectsUnassociatedIni() {
        assertFalse(XiniFiles.supports("ini", false));
    }

    @Test
    @DisplayName("does not claim conf files")
    void rejectsConf() {
        assertFalse(XiniFiles.supports("conf", false));
    }

    @Test
    @DisplayName("does not claim a file whose extension is empty")
    void rejectsEmptyExtension() {
        assertFalse(XiniFiles.supports("", false));
    }

    @Test
    @DisplayName("does not claim a file without an extension")
    void rejectsMissingExtension() {
        assertFalse(XiniFiles.supports(null, false));
    }

    @Test
    @DisplayName("does not claim an extension that only starts with xini")
    void rejectsLongerExtension() {
        assertFalse(XiniFiles.supports("xinix", false));
    }

    @Test
    @DisplayName("claims an ini file that the user associated with the XINI file type")
    void supportsAssociatedIni() {
        assertTrue(XiniFiles.supports("ini", true));
    }

    @Test
    @DisplayName("claims an associated file without an extension")
    void supportsAssociatedFileWithoutExtension() {
        assertTrue(XiniFiles.supports(null, true));
    }

    @Test
    @DisplayName("compares the extension in ASCII only: a dotless i is not an i")
    void rejectsDotlessI() {
        assertFalse(XiniFiles.supports("x\u0131n\u0131", false));
    }

    @Test
    @DisplayName("compares the extension in ASCII only: a dotted capital I is not an i")
    void rejectsDottedCapitalI() {
        assertFalse(XiniFiles.supports("X\u0130N\u0130", false));
    }

    @Test
    @DisplayName("accepts the extension in upper case ASCII")
    void acceptsUpperAscii() {
        assertTrue(XiniFiles.supports("XINI", false));
    }
}
