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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the client token-type list and the colour mapping of the custom {@code unit} token type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTokenTypesTest {

    @Test
    @DisplayName("names the custom token type unit and its enumMember fallback")
    void constants() {
        assertEquals("unit", XiniTokenTypes.UNIT);
        assertEquals("enumMember", XiniTokenTypes.UNIT_FALLBACK);
    }

    @Test
    @DisplayName("colours unit like an enum member")
    void coloursUnitAsEnumMember() {
        assertEquals("enumMember", XiniTokenTypes.colourType("unit"));
    }

    @Test
    @DisplayName("colours module like a namespace, wildcard and field like a variable")
    void coloursModuleAndWildcard() {
        assertEquals("namespace", XiniTokenTypes.colourType("module"));
        assertEquals("variable", XiniTokenTypes.colourType("wildcard"));
        assertEquals("variable", XiniTokenTypes.colourType("field"));
        assertEquals(List.of("declaration"), XiniTokenTypes.colourModifiers("module", List.of("declaration")));
    }

    @Test
    @DisplayName("keeps a standard token type unchanged")
    void keepsStandardType() {
        assertEquals("type", XiniTokenTypes.colourType("type"));
    }

    @Test
    @DisplayName("keeps enumMember unchanged")
    void keepsEnumMember() {
        assertEquals("enumMember", XiniTokenTypes.colourType("enumMember"));
    }

    @Test
    @DisplayName("matches unit case-sensitively, as token types are compared")
    void mapsOnlyExactUnit() {
        assertEquals("Unit", XiniTokenTypes.colourType("Unit"));
    }

    @Test
    @DisplayName("rejects a null token type")
    void rejectsNullColourType() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> XiniTokenTypes.colourType(null));

        assertEquals("tokenType", failure.getMessage());
    }

    @Test
    @DisplayName("appends unit, module, wildcard and field after the standard token types")
    void appendsUnit() {
        assertEquals(List.of("type", "unit", "module", "wildcard", "field"),
                XiniTokenTypes.withCustomTypes(List.of("type")));
    }

    @Test
    @DisplayName("keeps the order of the standard token types")
    void keepsOrder() {
        assertEquals(List.of("namespace", "type", "enumMember", "unit", "module", "wildcard", "field"),
                XiniTokenTypes.withCustomTypes(List.of("namespace", "type", "enumMember")));
    }

    @Test
    @DisplayName("does not add unit a second time")
    void keepsSingleUnit() {
        assertEquals(List.of("type", "unit", "keyword", "module", "wildcard", "field"),
                XiniTokenTypes.withCustomTypes(List.of("type", "unit", "keyword")));
    }

    @Test
    @DisplayName("gives only the custom types for an empty standard list")
    void unitForEmptyList() {
        assertEquals(List.of("unit", "module", "wildcard", "field"), XiniTokenTypes.withCustomTypes(List.of()));
    }

    @Test
    @DisplayName("returns an unmodifiable list")
    void returnsUnmodifiableList() {
        final List<String> types = XiniTokenTypes.withCustomTypes(List.of("type"));

        assertThrows(UnsupportedOperationException.class, () -> types.add("extra"));
    }

    @Test
    @DisplayName("returns an unmodifiable list when unit is already present")
    void returnsUnmodifiableListWithUnit() {
        final List<String> types = XiniTokenTypes.withCustomTypes(new ArrayList<>(List.of("unit")));

        assertThrows(UnsupportedOperationException.class, () -> types.add("extra"));
    }

    @Test
    @DisplayName("copies the standard list instead of viewing it")
    void copiesInput() {
        final List<String> standard = new ArrayList<>(List.of("type"));
        final List<String> types = XiniTokenTypes.withCustomTypes(standard);

        standard.add("keyword");

        assertEquals(List.of("type", "unit", "module", "wildcard", "field"), types);
    }

    @Test
    @DisplayName("rejects a null standard list")
    void rejectsNullList() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> XiniTokenTypes.withCustomTypes(null));

        assertEquals("standard", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a null element in the standard list")
    void rejectsNullElement() {
        final List<String> standard = new ArrayList<>();
        standard.add(null);

        assertThrows(NullPointerException.class, () -> XiniTokenTypes.withCustomTypes(standard));
    }

    @Test
    @DisplayName("adds the static modifier for unit only")
    void unitModifiers() {
        assertEquals(List.of("static"), XiniTokenTypes.colourModifiers("unit", List.of()));
        assertEquals(List.of("static"), XiniTokenTypes.colourModifiers("unit", List.of("static")));
        assertEquals(List.of("readonly", "static"), XiniTokenTypes.colourModifiers("unit", List.of("readonly")));
        assertEquals(List.of(), XiniTokenTypes.colourModifiers("property", List.of()));
    }

    @Test
    @DisplayName("names the language identifier xini for every supported file")
    void languageId() {
        assertEquals("xini", XiniIdentity.LANGUAGE_ID);
    }
}
