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

import com.intellij.markdown.utils.doc.impl.DocFlavourDescriptor;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.Project;
import org.intellij.markdown.IElementType;
import org.intellij.markdown.MarkdownElementTypes;
import org.intellij.markdown.ast.ASTNode;
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor;
import org.intellij.markdown.html.GeneratingProvider;
import org.intellij.markdown.html.HtmlGenerator;
import org.intellij.markdown.parser.LinkMap;
import org.intellij.markdown.parser.MarkdownParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies that the links the server writes keep their addresses through the converter of the IDE.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniPageLinksTest {

    /**
     * Marks in place of the services of the IDE, with the converter of the IDE for the texts.
     *
     * <p>The whole conversion needs a running IDE, so its parser and its treatment of links are used directly.
     */
    @NotNull
    private static final XiniPageHtml.Style PLATFORM = new XiniPageHtml.Style() {

        @Override
        @NotNull
        public String prose(@NotNull final String markdown) {
            final Project project = (Project) Proxy.newProxyInstance(Project.class.getClassLoader(),
                    new Class<?>[]{Project.class}, (proxy, method, arguments) -> null);
            final DocFlavourDescriptor documentation = new DocFlavourDescriptor(project, null);
            final GFMFlavourDescriptor flavour = new GFMFlavourDescriptor() {
                @Override
                @NotNull
                public Map<IElementType, GeneratingProvider> createHtmlGeneratingProviders(
                        @NotNull final LinkMap links, @Nullable final URI base) {
                    final Map<IElementType, GeneratingProvider> own =
                            documentation.createHtmlGeneratingProviders(links, base);
                    final Map<IElementType, GeneratingProvider> providers =
                            new HashMap<>(super.createHtmlGeneratingProviders(links, base));
                    // the map of the IDE can only be asked, and its colouring of code needs a running IDE
                    providers.replaceAll((type, usual) -> type == MarkdownElementTypes.CODE_SPAN
                            || own.get(type) == null ? usual : own.get(type));
                    return providers;
                }
            };
            final ASTNode tree = new MarkdownParser(documentation).buildMarkdownTreeFromString(markdown);
            return new HtmlGenerator(markdown, tree, flavour, false).generateHtml(
                    new HtmlGenerator.DefaultTagRenderer((node, name, attributes) -> attributes, false));
        }

        @Override
        @NotNull
        public String word(@NotNull final String word, @NotNull final TextAttributesKey color) {
            return word;
        }

        @Override
        @NotNull
        public String fileIcon() {
            return XiniPageHtml.fileIcon(false);
        }
    };

    @Test
    @DisplayName("gives every name of a comment the address of its declaration")
    void mentionsKeepTheirAddresses() {
        final String text = "It comes from [`withDelivery`](<file:///p/shop.xini#L3,4>) and is below"
                + " [`prices.limit`](<file:///p/shop.xini#L8,1>). The type [`int`](<file:///l/integer.xini#L129,14>)"
                + " and [`List::push`](<xini:prelude/list#L2,5>).";
        final String html = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> XiniPageHtml.html(
                new XiniPage("key", null, "sum", List.of(), null, text, List.of(new XiniPage.Row("See also",
                        List.of(new XiniPage.Entry("", "[`port`](<file:///p/shop.xini#L1,1>)", null, false)))),
                        null, null), PLATFORM));

        assertEquals(List.of("psi_element://file:///p/shop.xini#2:3", "psi_element://file:///p/shop.xini#7:0",
                        "psi_element://file:///l/integer.xini#128:13", "psi_element://xini:prelude/list#1:4",
                        "psi_element://file:///p/shop.xini#0:0"),
                Pattern.compile("href=\"([^\"]*)\"").matcher(html).results().map(link -> link.group(1)).toList(),
                html);
    }
}
