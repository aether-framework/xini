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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the token types and the colours of XINI's semantic-token support.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSemanticTokensSupportTest {

    /**
     * Support under test.
     */
    private final XiniSemanticTokensSupport support = new XiniSemanticTokensSupport();

    @Test
    @DisplayName("advertises unit among the token types")
    void advertisesUnit() {
        assertTrue(this.support.getTokenTypes().contains("unit"));
    }

    @Test
    @DisplayName("colours unit with the XINI unit entry, apart from keys")
    void coloursUnit() {
        final TextAttributesKey unit = this.support.getTextAttributesKey("unit", List.of());
        final TextAttributesKey property = this.support.getTextAttributesKey("property", List.of());

        assertNotNull(unit);
        assertSame(XiniColors.UNIT, unit);
        assertNotEquals(property, unit);
    }

    @Test
    @DisplayName("colours key names with the XINI key entry instead of the bare instance-field default")
    void coloursKeys() {
        assertSame(XiniColors.KEY, this.support.getTextAttributesKey("property", List.of()));
        assertSame(XiniColors.SECTION, this.support.getTextAttributesKey("namespace", List.of()));
    }

    @Test
    @DisplayName("colours parameters, locals, built-in types and enum variants with their XINI entries")
    void coloursScriptNames() {
        assertSame(XiniColors.PARAMETER, this.support.getTextAttributesKey("parameter", List.of()));
        assertSame(XiniColors.LOCAL_VARIABLE, this.support.getTextAttributesKey("variable", List.of()));
        assertSame(XiniColors.BUILTIN_TYPE, this.support.getTextAttributesKey("type", List.of("defaultLibrary")));
        assertSame(XiniColors.ENUM_MEMBER, this.support.getTextAttributesKey("enumMember", List.of()));
        assertSame(XiniColors.METHOD_CALL, this.support.getTextAttributesKey("method", List.of()));
        assertSame(XiniColors.MODULE, this.support.getTextAttributesKey("module", List.of()));
        assertSame(XiniColors.WILDCARD, this.support.getTextAttributesKey("wildcard", List.of()));
        assertSame(XiniColors.FIELD, this.support.getTextAttributesKey("field", List.of()));
        assertTrue(this.support.getTokenTypes().containsAll(List.of("module", "wildcard", "field")));
    }

    @Test
    @DisplayName("keeps the platform colour of types XINI does not map")
    void keepsOthers() {
        assertSame(DefaultLanguageHighlighterColors.CLASS_NAME,
                this.support.getTextAttributesKey("class", List.of()));
    }
}
