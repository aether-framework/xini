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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.psi.PlainTextTokenTypes;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the element types of the XINI kinds.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The element types")
class XiniElementTypesTest {

    @Test
    @DisplayName("lead from each kind to one type and back")
    void mapsBothWays() {
        final Set<IElementType> types = new HashSet<>();
        for (final XiniKind constant : XiniKind.values()) {
            final SyntaxKind kind = XiniKind.KINDS.kind(constant);
            final IElementType type = XiniElementTypes.of(kind);
            if (constant == XiniKind.WHITESPACE || constant == XiniKind.NEWLINE) {
                assertSame(TokenType.WHITE_SPACE, type);
                continue;
            }
            assertTrue(types.add(type), () -> "two kinds share " + type);
            assertSame(kind, XiniElementTypes.kindOf(type));
            assertEquals(constant.name(), type.toString());
            assertSame(XiniPsiLanguage.INSTANCE, type.getLanguage());
        }
        assertEquals(XiniKind.values().length - 2, types.size());
    }

    @Test
    @DisplayName("know no kind for a type of the platform")
    void knowsNoForeignType() {
        assertNull(XiniElementTypes.kindOf(TokenType.WHITE_SPACE));
        assertNull(XiniElementTypes.kindOf(PlainTextTokenTypes.PLAIN_TEXT));
    }

    @ParameterizedTest
    @DisplayName("count every comment as a comment")
    @EnumSource(value = XiniKind.class, names = {"HASH_COMMENT", "SEMI_COMMENT", "LINE_COMMENT", "BLOCK_COMMENT",
            "DOC_COMMENT", "DOC_LINE", "INNER_DOC_LINE"})
    void knowsComments(@NotNull final XiniKind constant) {
        assertTrue(XiniElementTypes.COMMENTS.contains(XiniElementTypes.of(XiniKind.KINDS.kind(constant))));
    }

    @Test
    @DisplayName("count seven comments, the names in two of them and three kinds of white space")
    void countsTheSets() {
        assertEquals(9, XiniElementTypes.COMMENTS.getTypes().length);
        assertTrue(XiniElementTypes.COMMENTS.contains(XiniElementTypes.DOC_LINE_NAME));
        assertTrue(XiniElementTypes.COMMENTS.contains(XiniElementTypes.INNER_DOC_LINE_NAME));
        assertEquals(Set.of(TokenType.WHITE_SPACE,
                        XiniElementTypes.of(XiniKind.KINDS.kind(XiniKind.BYTE_ORDER_MARK)),
                        XiniElementTypes.of(XiniKind.KINDS.kind(XiniKind.EOF_CHARACTER))),
                Set.of(XiniElementTypes.WHITE_SPACE.getTypes()));
    }
}
