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

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.options.colors.AttributesDescriptor;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.intellij.lang.XiniColorLexer;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the colour settings page offers every XINI entry and that its preview shows each one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniColorSettingsPageTest {

    /**
     * Opening or closing tag of the preview markup.
     */
    private static final Pattern TAG = Pattern.compile("</?([A-Za-z]+)>");

    /**
     * Page under test.
     */
    private final XiniColorSettingsPage page = new XiniColorSettingsPage();

    @Test
    @DisplayName("offers every XINI entry once, in the declared order")
    void offersEveryEntry() {
        final List<TextAttributesKey> keys = new ArrayList<>();
        for (final AttributesDescriptor descriptor : this.page.getAttributeDescriptors()) {
            keys.add(descriptor.getKey());
        }
        assertEquals(XiniColors.ALL, keys);
    }

    @Test
    @DisplayName("maps one tag to every XINI entry")
    void tagsCoverEntries() {
        final Map<String, TextAttributesKey> tags = this.page.getAdditionalHighlightingTagToDescriptorMap();
        assertEquals(Set.copyOf(XiniColors.ALL), Set.copyOf(tags.values()));
        assertEquals(XiniColors.ALL.size(), tags.size());
    }

    @Test
    @DisplayName("the preview uses every tag, only known tags, and balances them")
    void previewUsesEveryTag() {
        final Map<String, TextAttributesKey> tags = this.page.getAdditionalHighlightingTagToDescriptorMap();
        final Matcher matcher = TAG.matcher(this.page.getDemoText());
        final Set<String> used = new HashSet<>();
        String open = null;
        while (matcher.find()) {
            final String name = matcher.group(1);
            assertTrue(tags.containsKey(name), "unknown tag " + name);
            if (matcher.group().startsWith("</")) {
                assertEquals(open, name, "closing tag at " + matcher.start());
                open = null;
            } else {
                assertEquals(null, open, "nested tag at " + matcher.start());
                open = name;
                used.add(name);
            }
        }
        assertEquals(null, open, "unclosed tag");
        assertEquals(tags.keySet(), used);
    }

    @Test
    @DisplayName("the preview is a XINI file with a header, sections, a secret, a unit, a function and a check")
    void previewIsRealistic() {
        final String text = TAG.matcher(this.page.getDemoText()).replaceAll("");
        assertTrue(text.startsWith("; Settings"), text);
        for (final String part : List.of("#xini 1", "#include 'base.xini'", "[server]", "[world]", "secret ",
                "5minute", "fn half(", "check ", "${ half(16) }", "port: u16 = 25565", "Mode::Survival",
                "match mode {")) {
            assertTrue(text.contains(part), part);
        }
    }

    @Test
    @DisplayName("the preview gives each part the colour that it has in an editor")
    void previewLooksLikeAnEditor() {
        final String demo = this.page.getDemoText();
        final String text = TAG.matcher(demo).replaceAll("");
        final TextAttributesKey[] tagged = new TextAttributesKey[text.length()];
        final Matcher matcher = TAG.matcher(demo);
        int offset = 0;
        int last = 0;
        TextAttributesKey key = null;
        while (matcher.find()) {
            final int length = matcher.start() - last;
            Arrays.fill(tagged, offset, offset + length, key);
            offset += length;
            last = matcher.end();
            key = matcher.group().startsWith("</") ? null
                    : this.page.getAdditionalHighlightingTagToDescriptorMap().get(matcher.group(1));
        }
        final Lexer lexer = new XiniColorLexer("demo.xini", false);
        final List<String> wrong = new ArrayList<>();
        lexer.start(text);
        for (IElementType type = lexer.getTokenType(); type != null; type = lexer.getTokenType()) {
            final TextAttributesKey[] colours = XiniLexerColors.of(type);
            final TextAttributesKey shown = tagged[lexer.getTokenStart()];
            // The lexer leaves names to the server, which the preview shows as if it had answered.
            final boolean name = type == XiniElementTypes.of(XiniKind.IDENT.kind())
                    || type == XiniElementTypes.of(XiniKind.UNDERSCORE.kind());
            if (!name && shown != (colours.length == 0 ? null : colours[0])) {
                wrong.add(type + " " + lexer.getTokenText() + " " + shown);
            }
            lexer.advance();
        }
        assertEquals(List.of(), wrong);
    }

    @Test
    @DisplayName("the page is named XINI and has no plain colour entries")
    void displayName() {
        assertEquals("XINI", this.page.getDisplayName());
        assertEquals(0, this.page.getColorDescriptors().length);
    }
}
