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

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the mapping of the server's semantic tokens to XINI's colour entries and the Java inheritance of those
 * entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniColorsTest {

    @ParameterizedTest(name = "{0} [{1}] -> {2}")
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            namespace |                      | XINI_SECTION
            property  |                      | XINI_KEY
            macro     |                      | XINI_DIRECTIVE
            decorator |                      | XINI_DECORATOR
            modifier  |                      | XINI_MODIFIER
            keyword   |                      | XINI_KEYWORD
            string    |                      | XINI_STRING
            number    |                      | XINI_NUMBER
            comment   |                      | XINI_COMMENT
            comment   | documentation        | XINI_DOC_COMMENT
            operator  |                      | XINI_OPERATOR
            unit      |                      | XINI_UNIT
            unit      | declaration          | XINI_UNIT
            unit      | defaultLibrary       | XINI_UNIT
            function  | declaration          | XINI_FUNCTION_DECLARATION
            function  |                      | XINI_FUNCTION_CALL
            method    |                      | XINI_METHOD_CALL
            method    | declaration          | XINI_FUNCTION_DECLARATION
            module    |                      | XINI_MODULE
            wildcard  |                      | XINI_WILDCARD
            field     |                      | XINI_FIELD
            field     | declaration          | XINI_FIELD
            variable  | declaration readonly | XINI_CONSTANT
            variable  | readonly             | XINI_CONSTANT
            variable  |                      | XINI_LOCAL_VARIABLE
            variable  | declaration          | XINI_LOCAL_VARIABLE
            parameter |                      | XINI_PARAMETER
            parameter | declaration          | XINI_PARAMETER
            type      |                      | XINI_TYPE
            type      | declaration          | XINI_TYPE
            typeParameter |                  | XINI_TYPE_PARAMETER
            typeParameter | declaration      | XINI_TYPE_PARAMETER
            type      | defaultLibrary       | XINI_BUILTIN_TYPE
            struct    | declaration          | XINI_STRUCT
            enum      |                      | XINI_ENUM
            enumMember |                     | XINI_ENUM_MEMBER
            enumMember | declaration         | XINI_ENUM_MEMBER
            regexp    |                      | -
            """)
    @DisplayName("maps each token the server sends to its XINI entry")
    void mapsTokens(@NotNull final String type, @Nullable final String modifiers, @Nullable final String expected) {
        final List<String> list = modifiers == null ? List.of() : List.of(modifiers.split(" "));
        final TextAttributesKey key = XiniColors.forToken(type, list);
        if (expected == null) {
            assertNull(key);
        } else {
            assertNotNull(key);
            assertEquals(expected, key.getExternalName());
        }
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNull() {
        assertThrows(NullPointerException.class, () -> XiniColors.forToken(null, List.of()));
        assertThrows(NullPointerException.class, () -> XiniColors.forToken("property", null));
    }

    @Test
    @DisplayName("lists every entry once, each named XINI_ and inheriting a colour")
    void listsEntries() {
        final Set<String> names = new HashSet<>();
        for (final TextAttributesKey key : XiniColors.ALL) {
            assertTrue(key.getExternalName().startsWith("XINI_"), key.getExternalName());
            assertTrue(names.add(key.getExternalName()), "duplicate " + key.getExternalName());
            assertNotNull(key.getFallbackAttributeKey(), key.getExternalName());
        }
        assertEquals(28, names.size());
    }

    @Test
    @DisplayName("colours a name in a documentation comment as Java colours the target of a link")
    void docReferenceInheritsTheTagValue() {
        final TextAttributesKey parent = XiniColors.DOC_REFERENCE.getFallbackAttributeKey();
        assertNotNull(parent);
        assertEquals("DEFAULT_DOC_COMMENT_TAG_VALUE", parent.getExternalName());
    }

    @ParameterizedTest(name = "{0} -> {1} -> {2}")
    @CsvSource(delimiter = '|', textBlock = """
            XINI_SECTION              | CLASS_NAME_ATTRIBUTES         | DEFAULT_CLASS_NAME
            XINI_KEY                  | INSTANCE_FIELD_ATTRIBUTES     | DEFAULT_INSTANCE_FIELD
            XINI_FIELD                | INSTANCE_FIELD_ATTRIBUTES     | DEFAULT_INSTANCE_FIELD
            XINI_DIRECTIVE            | ANNOTATION_NAME_ATTRIBUTES    | DEFAULT_METADATA
            XINI_DECORATOR            | ANNOTATION_NAME_ATTRIBUTES    | DEFAULT_METADATA
            XINI_MODIFIER             | JAVA_KEYWORD                  | DEFAULT_KEYWORD
            XINI_KEYWORD              | JAVA_KEYWORD                  | DEFAULT_KEYWORD
            XINI_STRING               | JAVA_STRING                   | DEFAULT_STRING
            XINI_NUMBER               | JAVA_NUMBER                   | DEFAULT_NUMBER
            XINI_UNIT                 | STATIC_FINAL_FIELD_ATTRIBUTES | STATIC_FIELD_ATTRIBUTES
            XINI_COMMENT              | JAVA_LINE_COMMENT             | DEFAULT_LINE_COMMENT
            XINI_DOC_COMMENT          | JAVA_DOC_COMMENT              | DEFAULT_DOC_COMMENT
            XINI_OPERATOR             | JAVA_OPERATION_SIGN           | DEFAULT_OPERATION_SIGN
            XINI_FUNCTION_DECLARATION | METHOD_DECLARATION_ATTRIBUTES | DEFAULT_FUNCTION_DECLARATION
            XINI_FUNCTION_CALL        | METHOD_CALL_ATTRIBUTES        | DEFAULT_FUNCTION_CALL
            XINI_METHOD_CALL          | METHOD_CALL_ATTRIBUTES        | DEFAULT_FUNCTION_CALL
            XINI_WILDCARD             | XINI_PARAMETER                | PARAMETER_ATTRIBUTES
            XINI_CONSTANT             | STATIC_FINAL_FIELD_ATTRIBUTES | STATIC_FIELD_ATTRIBUTES
            XINI_TYPE                 | CLASS_NAME_ATTRIBUTES         | DEFAULT_CLASS_NAME
            XINI_STRUCT               | RECORD_NAME_ATTRIBUTES        | CLASS_NAME_ATTRIBUTES
            XINI_ENUM                 | ENUM_NAME_ATTRIBUTES          | CLASS_NAME_ATTRIBUTES
            XINI_ENUM_MEMBER          | STATIC_FINAL_FIELD_ATTRIBUTES | STATIC_FIELD_ATTRIBUTES
            XINI_BUILTIN_TYPE         | JAVA_KEYWORD                  | DEFAULT_KEYWORD
            XINI_PARAMETER            | PARAMETER_ATTRIBUTES          | DEFAULT_PARAMETER
            XINI_TYPE_PARAMETER       | TYPE_PARAMETER_NAME_ATTRIBUTES | DEFAULT_PARAMETER
            XINI_LOCAL_VARIABLE       | LOCAL_VARIABLE_ATTRIBUTES     | DEFAULT_LOCAL_VARIABLE
            """)
    @DisplayName("inherits the colour of the Java element, which inherits the Java plugin's fallback")
    void inheritsJava(@NotNull final String xini, @NotNull final String java, @NotNull final String javaFallback) {
        final TextAttributesKey key = XiniColors.ALL.stream()
                .filter(candidate -> candidate.getExternalName().equals(xini))
                .findFirst()
                .orElseThrow();
        final TextAttributesKey parent = key.getFallbackAttributeKey();
        assertNotNull(parent);
        assertEquals(java, parent.getExternalName());
        final TextAttributesKey grandparent = parent.getFallbackAttributeKey();
        assertNotNull(grandparent);
        assertEquals(javaFallback, grandparent.getExternalName());
    }

    @Test
    @DisplayName("every Java chain ends in a language default")
    void endsInLanguageDefaults() {
        assertSame(DefaultLanguageHighlighterColors.STATIC_FIELD,
                XiniColors.CONSTANT.getFallbackAttributeKey().getFallbackAttributeKey().getFallbackAttributeKey());
        assertSame(DefaultLanguageHighlighterColors.CLASS_NAME,
                XiniColors.STRUCT.getFallbackAttributeKey().getFallbackAttributeKey().getFallbackAttributeKey());
        assertSame(DefaultLanguageHighlighterColors.INSTANCE_FIELD,
                XiniColors.KEY.getFallbackAttributeKey().getFallbackAttributeKey());
        assertSame(DefaultLanguageHighlighterColors.IDENTIFIER, XiniColors.MODULE.getFallbackAttributeKey());
    }
}
