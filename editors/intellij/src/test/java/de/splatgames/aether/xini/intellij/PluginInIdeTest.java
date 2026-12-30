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

import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightVirtualFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.XiniParserDefinition;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the parts of the plugin fit together in the platform.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The plugin in the platform")
class PluginInIdeTest {

    @Test
    @DisplayName("names its file type as its descriptor does")
    void namesTheFileType() {
        assertEquals("XINI", XiniFileType.INSTANCE.getName());
    }

    @Test
    @DisplayName("gives its files the language, the parser and the file element of XINI")
    void connectsTheParts() {
        try (PlatformProject platform = new PlatformProject()) {
            final PsiFile file = platform.file("x.xini", "a = 1\n");
            assertInstanceOf(XiniPsiFile.class, file);
            assertSame(XiniFileType.INSTANCE, file.getFileType());
            assertSame(XiniPsiLanguage.INSTANCE, file.getLanguage());
            assertSame(XiniPsiLanguage.INSTANCE, XiniFileType.INSTANCE.getLanguage());
            assertInstanceOf(XiniParserDefinition.class,
                    LanguageParserDefinitions.INSTANCE.forLanguage(XiniPsiLanguage.INSTANCE));
            assertTrue(new XiniSemanticTokensSupport().shouldAskServerForSemanticTokens(file));
        }
    }

    @Test
    @DisplayName("splits a file of a project for the editor and colours it without the server")
    void splitsAFile() {
        final LightVirtualFile file = new LightVirtualFile("x.xini", XiniFileType.INSTANCE, "a = 1\n");
        final SyntaxHighlighter highlighter = new XiniHighlighterFactory().getSyntaxHighlighter(null, file);
        final Lexer lexer = highlighter.getHighlightingLexer();
        lexer.start("a = 1\n");
        final List<String> colours = new ArrayList<>();
        while (lexer.getTokenType() != null) {
            final TextAttributesKey[] keys = highlighter.getTokenHighlights(lexer.getTokenType());
            colours.add(lexer.getTokenText() + (keys.length == 0 ? "" : keys[0].getExternalName()));
            lexer.advance();
        }
        assertEquals(List.of("aXINI_KEY", " ", "=XINI_OPERATOR", " ", "1XINI_STRING", "\n"), colours);
    }
}
