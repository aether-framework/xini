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

import com.intellij.lang.Language;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the lexer gives every kind of token the colour that the bundled server gives it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The colours of the lexer")
class XiniLexerColorsTest {

    /**
     * Kinds that the server sends with the modifier {@code documentation}, which its table of kinds does not hold.
     */
    private static final Set<XiniKind> DOCUMENTATION =
            Set.of(XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE);

    @Test
    @DisplayName("are those of the server for every kind")
    void sameWordAsTheServer() throws IOException, ReflectiveOperationException {
        final List<String> wrong = new ArrayList<>();
        int coloured = 0;
        try (URLClassLoader server = new URLClassLoader(new URL[]{ServerProcess.jar().toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            final Object classifier = server.loadClass("de.splatgames.aether.xini.lsp.internal.XiniHighlighting")
                    .getField("CLASSIFIER").get(null);
            final Class<?> kinds = server.loadClass("de.splatgames.aether.xini.syntax.kind.XiniKind");
            // The class of the classifier is not public, so the call goes through its interface.
            final Class<?> table = server.loadClass("de.splatgames.aether.nodes.ide.highlight.TokenClassifier");
            final Class<?> syntaxKind = server.loadClass("de.splatgames.aether.nodes.kind.SyntaxKind");
            assertEquals(XiniKind.values().length, kinds.getEnumConstants().length);
            for (final Object constant : kinds.getEnumConstants()) {
                final XiniKind kind = XiniKind.valueOf(((Enum<?>) constant).name());
                final Object word = table.getMethod("classify", syntaxKind)
                        .invoke(classifier, kinds.getMethod("kind").invoke(constant));
                final TextAttributesKey expected = word == null ? null : XiniColors.forToken(
                        (String) word.getClass().getMethod("name").invoke(word),
                        DOCUMENTATION.contains(kind) ? List.of("documentation") : List.of());
                if (expected != XiniLexerColors.of(kind)) {
                    wrong.add(kind + ": " + XiniLexerColors.of(kind) + " instead of " + expected);
                }
                coloured += expected == null ? 0 : 1;
            }
        }
        assertEquals(List.of(), wrong);
        assertTrue(coloured > 100, coloured + " kinds have a colour");
    }

    @Test
    @DisplayName("tell keys, sections, values, comments and keywords apart and leave names to the server")
    void coloursOfSomeKinds() {
        assertSame(XiniColors.KEY, XiniLexerColors.of(XiniKind.KEY_TEXT));
        assertSame(XiniColors.SECTION, XiniLexerColors.of(XiniKind.SECTION_TEXT));
        assertSame(XiniColors.STRING, XiniLexerColors.of(XiniKind.BARE_VALUE));
        assertSame(XiniColors.NUMBER, XiniLexerColors.of(XiniKind.INT_LITERAL));
        assertSame(XiniColors.COMMENT, XiniLexerColors.of(XiniKind.SEMI_COMMENT));
        assertSame(XiniColors.DOC_COMMENT, XiniLexerColors.of(XiniKind.DOC_LINE));
        assertSame(XiniColors.MODIFIER, XiniLexerColors.of(XiniKind.SECRET));
        assertSame(XiniColors.KEYWORD, XiniLexerColors.of(XiniKind.LET));
        assertSame(XiniColors.DIRECTIVE, XiniLexerColors.of(XiniKind.KW_INCLUDE));
        assertNull(XiniLexerColors.of(XiniKind.IDENT));
        assertNull(XiniLexerColors.of(XiniKind.L_BRACE));
    }

    @Test
    @DisplayName("are the same array for a type on every call, and an empty one for blanks and other languages")
    void coloursOfTypes() {
        final IElementType key = XiniElementTypes.of(XiniKind.KEY_TEXT.kind());
        final TextAttributesKey[] colors = XiniLexerColors.of(key);
        assertEquals(List.of(XiniColors.KEY), List.of(colors));
        assertSame(colors, XiniLexerColors.of(key));
        assertEquals(0, XiniLexerColors.of(XiniElementTypes.of(XiniKind.IDENT.kind())).length);
        assertEquals(List.of(XiniColors.BUILTIN_TYPE), List.of(XiniLexerColors.of(XiniElementTypes.BUILTIN_TYPE)));
        assertEquals(0, XiniLexerColors.of(TokenType.WHITE_SPACE).length);
        assertEquals(0, XiniLexerColors.of(TokenType.BAD_CHARACTER).length);
        assertEquals(0, XiniLexerColors.of(new IElementType("foreign", Language.ANY)).length);
    }
}
