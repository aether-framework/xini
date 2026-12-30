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

import com.intellij.openapi.editor.colors.TextAttributesKey;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the XINI colours that the plugin adds to the "GitHub Dark (Material)" scheme.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniColorSchemeTest {

    /**
     * The entries of the scheme file by name.
     */
    private static Map<String, Element> options;

    /**
     * Reads the scheme file from the test class path.
     *
     * @throws Exception if the file cannot be read
     */
    @BeforeAll
    static void parse() throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        try (InputStream input = XiniColorSchemeTest.class.getClassLoader()
                .getResourceAsStream("colorSchemes/XiniGitHubDarkMaterial.xml")) {
            assertNotNull(input, "the scheme file is not on the test class path");
            final Element list = factory.newDocumentBuilder().parse(input).getDocumentElement();
            assertEquals("list", list.getTagName());
            options = new LinkedHashMap<>();
            final NodeList children = list.getChildNodes();
            for (int index = 0; index < children.getLength(); index++) {
                if (children.item(index) instanceof final Element option) {
                    assertEquals("option", option.getTagName());
                    assertTrue(options.put(option.getAttribute("name"), option) == null,
                            "duplicate " + option.getAttribute("name"));
                }
            }
        }
    }

    /**
     * Every entry of the scheme file names a XINI entry of the plugin.
     */
    @Test
    @DisplayName("names only XINI entries")
    void namesXiniEntries() {
        final Set<String> known = XiniColors.ALL.stream().map(TextAttributesKey::getExternalName)
                .collect(Collectors.toSet());
        assertTrue(known.containsAll(options.keySet()), options.keySet().toString());
        assertEquals(Set.of("XINI_KEY", "XINI_PARAMETER", "XINI_ENUM", "XINI_FUNCTION_CALL", "XINI_METHOD_CALL",
                "XINI_MODULE", "XINI_DECORATOR", "XINI_FIELD", "XINI_TYPE_PARAMETER"), options.keySet());
    }

    /**
     * Keys and parameters are the scheme's variable orange.
     */
    @Test
    @DisplayName("keys and parameters are orange")
    void keysAndParametersAreOrange() {
        assertEquals("ffab70", foreground(options.get("XINI_KEY")));
        assertEquals("ffab70", foreground(options.get("XINI_PARAMETER")));
        assertEquals("ffab70", foreground(options.get("XINI_TYPE_PARAMETER")));
    }

    /**
     * Fields inherit the scheme's instance field, which is the plain text colour there, and so differ from keys.
     */
    @Test
    @DisplayName("fields keep the colour of Java instance fields")
    void fieldsStayPlain() {
        final Element option = options.get("XINI_FIELD");
        assertEquals("INSTANCE_FIELD_ATTRIBUTES", option.getAttribute("baseAttributes"));
        assertEquals(0, option.getChildNodes().getLength());
    }

    /**
     * Enum names inherit the scheme's constant, the light blue italic of Java enum constants.
     */
    @Test
    @DisplayName("enum names take the colour of constants")
    void enumsLookLikeConstants() {
        final Element option = options.get("XINI_ENUM");
        assertEquals("STATIC_FINAL_FIELD_ATTRIBUTES", option.getAttribute("baseAttributes"));
        assertEquals(0, option.getChildNodes().getLength());
    }

    /**
     * Reads the foreground of an entry with its own value.
     *
     * @param option the entry
     * @return the foreground colour, or the empty string without one
     */
    @Test
    @DisplayName("calls take the purple of method declarations")
    void callsArePurple() {
        for (final String name : new String[] {"XINI_FUNCTION_CALL", "XINI_METHOD_CALL"}) {
            final Element option = options.get(name);
            assertEquals("METHOD_DECLARATION_ATTRIBUTES", option.getAttribute("baseAttributes"), name);
            assertEquals(0, option.getChildNodes().getLength(), name);
        }
    }

    /**
     * Attributes take the keyword red, the colour of {@code use}.
     */
    @Test
    @DisplayName("attributes are the keyword red")
    void attributesAreKeywordRed() {
        final Element option = options.get("XINI_DECORATOR");
        assertEquals("JAVA_KEYWORD", option.getAttribute("baseAttributes"));
        assertEquals(0, option.getChildNodes().getLength());
    }

    @Test
    @DisplayName("module paths are a muted lavender")
    void modulesAreMutedLavender() {
        assertEquals("a99bc4", foreground(options.get("XINI_MODULE")));
    }

    /**
     * Returns the foreground colour an option sets.
     *
     * @param option the option element
     * @return the hexadecimal foreground, or an empty string when the option sets none
     */
    @NotNull
    private static String foreground(@NotNull final Element option) {
        final NodeList values = option.getElementsByTagName("option");
        for (int index = 0; index < values.getLength(); index++) {
            final Node value = values.item(index);
            if (value instanceof final Element entry && entry.getAttribute("name").equals("FOREGROUND")) {
                return entry.getAttribute("value");
            }
        }
        return "";
    }
}
