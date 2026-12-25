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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the order and the elements of a rendered documentation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("A rendered documentation")
class XiniPageHtmlTest {

    /**
     * Place that several parts lead to.
     */
    private static final XiniPage.Target TARGET = new XiniPage.Target("file:///p/shop.xini", 7, 3);

    /**
     * Marks in place of the services of the IDE.
     */
    private static final XiniPageHtml.Style MARKS = new XiniPageHtml.Style() {

        @Override
        @NotNull
        public String prose(@NotNull final String markdown) {
            return "<p>(" + markdown + ")</p>";
        }

        @Override
        @NotNull
        public String word(@NotNull final String word, @NotNull final TextAttributesKey color) {
            return "<em " + color.getExternalName() + ">" + word + "</em>";
        }

        @Override
        @NotNull
        public String fileIcon() {
            return XiniPageHtml.fileIcon(false);
        }
    };

    @Test
    @DisplayName("has the place, the declaration, the text, the facts and the file in this order")
    void order() {
        final String html = render(new XiniPage("function", new XiniPage.Place("[prices]", TARGET),
                "fn a() -> int", List.of(), null, "Adds.", List.of(new XiniPage.Row("Returns",
                        List.of(new XiniPage.Entry("", "the sum", null, false)))),
                new XiniPage.Place("shop.xini, line 8", TARGET), null));

        int before = -1;
        for (final String part : List.of("AllIcons.Nodes.Function", "[prices]", "fn a() -&gt; int",
                "(Adds.)", "Returns:", "(the sum)", "src=\"data:image/svg+xml;base64,PHN2ZyB4", "shop.xini, line 8")) {
            assertTrue(html.indexOf(part) > before, part + " in " + html);
            before = html.indexOf(part);
        }
        assertTrue(html.contains("href=\"psi_element://file:///p/shop.xini#7:3\""), html);
    }

    @Test
    @DisplayName("a link that the server wrote shows the documentation in the page, a link to the web stays one")
    void linksInText() {
        final String html = render(new XiniPage("key", null, "a", List.of(), null,
                "[x](<file:///p/a%20b.xini#L8,4>) [y](<xini:types/list#L1,1>) [z](<https://x.org/a#L8,4>)"
                        + " [z](<HTTPS://x.org/a#L8,4>) `[c](<file:///p/c.xini#L8,4>)`"
                        + " \\`[e](<file:///p/e.xini#L8,4>)",
                List.of(new XiniPage.Row("See also", List.of(new XiniPage.Entry("",
                        "[d](<file:///p/d.xini#L2,1>)", null, false)))), null, null));

        assertTrue(html.contains("[x](<psi_element://file:///p/a%20b.xini#7:3>)"), html);
        assertTrue(html.contains("[y](<psi_element://xini:types/list#0:0>)"), html);
        assertTrue(html.contains("[z](<https://x.org/a#L8,4>)"), html);
        assertTrue(html.contains("[z](<HTTPS://x.org/a#L8,4>)"), html);
        assertTrue(html.contains("`[c](<file:///p/c.xini#L8,4>)`"), html);
        assertTrue(html.contains("\\`[e](<psi_element://file:///p/e.xini#7:3>)"), html);
        assertTrue(html.contains("[d](<psi_element://file:///p/d.xini#1:0>)"), html);
    }

    @Test
    @DisplayName("leaves out what a name does not have")
    void nothingEmpty() {
        final String html = render(page("a = 1", List.of()));

        assertFalse(html.contains("<table"), html);
        assertFalse(html.contains("()"), html);
        assertFalse(html.contains("<img"), html);
        assertTrue(html.contains("a = 1"), html);
    }

    @Test
    @DisplayName("shows marks of HTML in a declaration as they are, inside and outside coloured words")
    void escapes() {
        final XiniPage page = page("a = '<b>&' <i>", List.of(new XiniPage.Token(4, 10, "string", List.of(), null)));

        assertTrue(render(page).contains("&lt;b&gt;&amp;"), render(page));
        assertTrue(render(page).contains("&lt;i&gt;"), render(page));
        assertFalse(render(page).contains("<b>"), render(page));
        assertFalse(XiniPageHtml.hint(page, MARKS).contains("<i>"), XiniPageHtml.hint(page, MARKS));
    }

    @Test
    @DisplayName("links a type in the declaration, but not in the hint, where nothing can be clicked")
    void typesAreLinks() {
        final XiniPage page = page("x: Ticks", List.of(new XiniPage.Token(3, 8, "type", List.of(), TARGET)));

        assertTrue(render(page).contains("psi_element://file:///p/shop.xini#7:3"), render(page));
        assertFalse(XiniPageHtml.hint(page, MARKS).contains("href"), XiniPageHtml.hint(page, MARKS));
        assertTrue(XiniPageHtml.hint(page, MARKS).contains("Ticks"), XiniPageHtml.hint(page, MARKS));
    }

    @Test
    @DisplayName("gives a type the same colour in the page and in the hint, whether it is a link or not")
    void sameColour() {
        final XiniPage page = page("x: int", List.of(new XiniPage.Token(3, 6, "type", List.of("defaultLibrary"),
                TARGET)));

        assertTrue(render(page).contains("<em XINI_BUILTIN_TYPE>int</em></a>"), render(page));
        assertTrue(XiniPageHtml.hint(page, MARKS).contains("x: <em XINI_BUILTIN_TYPE>int</em>"),
                XiniPageHtml.hint(page, MARKS));
    }

    @Test
    @DisplayName("writes the version in a paragraph like each other fact, so that it stands beside its label")
    void version() {
        final String html = render(new XiniPage("type", null, "pub type int;", List.of(), null, "", List.of(), null,
                "1.0"));

        assertTrue(html.contains("<p>Since:</p>"), html);
        assertTrue(html.contains("<p>1.0</p>"), html);
    }

    @Test
    @DisplayName("shows a parameter as code with its text behind a dash, and a minor fact in grey")
    void facts() {
        final String html = render(new XiniPage("function", null, "fn a(b: int)", List.of(), "Use c.", "", List.of(
                new XiniPage.Row("Params", List.of(new XiniPage.Entry("b", "the sum", null, false))),
                new XiniPage.Row("Value", List.of(new XiniPage.Entry("", "computed", null, true)))), null, null));

        assertTrue(html.contains("<code><em XINI_PARAMETER>b</em></code> &ndash; (the sum)"), html);
        assertTrue(html.contains("<span class=\"grayed\">(computed)</span>"), html);
        assertTrue(html.indexOf("Deprecated:") < html.indexOf("Params:"), html);
        assertTrue(html.contains("(Use c.)"), html);
    }

    /**
     * Returns a documentation that has only a declaration.
     *
     * @param signature the declaration
     * @param tokens its coloured words
     * @return the documentation
     */
    @NotNull
    private static XiniPage page(@NotNull final String signature, @NotNull final List<XiniPage.Token> tokens) {
        return new XiniPage("key", null, signature, tokens, null, "", List.of(), null, null);
    }

    /**
     * Renders a documentation with marks in place of the services of the IDE.
     *
     * @param page the documentation
     * @return the page, with prose in round and code in square brackets
     */
    @NotNull
    private static String render(@NotNull final XiniPage page) {
        return XiniPageHtml.html(page, MARKS);
    }
}
