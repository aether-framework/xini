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

import com.intellij.lang.documentation.DocumentationMarkup;
import com.intellij.lang.documentation.QuickDocHighlightingHelper;
import com.intellij.markdown.utils.doc.DocMarkdownToHtmlConverter;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.HtmlBuilder;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.JBColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/**
 * Lays the parts of a documentation out like the IDE does for Java.
 *
 * <p>The place stands above the declaration, the comment below it, then the facts in a column of grey labels, and the
 * file at the foot. Elements, fonts and colours are those of the platform, so the page follows the theme; the words of
 * the declaration have the colours of the XINI entries.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniPage
 */
final class XiniPageHtml {

    /**
     * Label of the parameters, as the server writes it.
     */
    private static final String PARAMETERS = "Params";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private XiniPageHtml() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a documentation as HTML.
     *
     * @param project project of the editor, whose settings colour the code
     * @param page the documentation
     * @return the page
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String html(@NotNull final Project project, @NotNull final XiniPage page) {
        return html(Objects.requireNonNull(page, "page"),
                new PlatformStyle(Objects.requireNonNull(project, "project")));
    }

    /**
     * Writes a documentation as HTML.
     *
     * @param page the documentation
     * @param style writes the texts and the words
     * @return the page
     */
    @NotNull
    static String html(@NotNull final XiniPage page, @NotNull final Style style) {
        final HtmlBuilder html = new HtmlBuilder();
        if (page.place() != null) {
            html.append(DocumentationMarkup.TOP_ELEMENT.child(icon(page.kind())).child(HtmlChunk.nbsp())
                    .child(link(page.place().target(), HtmlChunk.text(page.place().text()))));
        }
        final HtmlChunk signature = DocumentationMarkup.PRE_ELEMENT.addRaw(signature(page, style, true));
        html.append(DocumentationMarkup.DEFINITION_ELEMENT.child(signature));
        if (!page.text().isEmpty()) {
            html.append(DocumentationMarkup.CONTENT_ELEMENT.addRaw(XiniDocLinks.inText(style.prose(page.text()))));
        }
        final List<HtmlChunk> rows = new ArrayList<>();
        if (page.deprecated() != null) {
            final String reason = XiniDocLinks.inText(style.prose(page.deprecated()));
            rows.add(row("Deprecated", HtmlChunk.p().addRaw(inline(reason))));
        }
        for (final XiniPage.Row row : page.rows()) {
            final HtmlBuilder entries = new HtmlBuilder();
            for (final XiniPage.Entry entry : row.entries()) {
                entries.append(HtmlChunk.p().child(entry(entry, PARAMETERS.equals(row.label()), style)));
            }
            rows.add(row(row.label(), entries.toFragment()));
        }
        if (page.since() != null) {
            rows.add(row("Since", HtmlChunk.p().addText(page.since())));
        }
        if (!rows.isEmpty()) {
            html.append(DocumentationMarkup.SECTIONS_TABLE.children(rows));
        }
        if (page.foot() != null) {
            html.append(DocumentationMarkup.BOTTOM_ELEMENT.child(HtmlChunk.tag("img").attr("src", style.fileIcon()))
                    .child(HtmlChunk.nbsp())
                    .child(link(page.foot().target(), HtmlChunk.text(page.foot().text()))));
        }
        return html.toString();
    }

    /**
     * Writes the declaration alone, for the small hint while the key for <i>Go to Declaration</i> is held.
     *
     * @param project project of the editor, whose settings colour the code
     * @param page the documentation
     * @return the declaration as HTML
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String hint(@NotNull final Project project, @NotNull final XiniPage page) {
        return hint(Objects.requireNonNull(page, "page"),
                new PlatformStyle(Objects.requireNonNull(project, "project")));
    }

    /**
     * Writes the declaration alone.
     *
     * @param page the documentation
     * @param style writes the words
     * @return the declaration as HTML
     */
    @NotNull
    static String hint(@NotNull final XiniPage page, @NotNull final Style style) {
        return DocumentationMarkup.PRE_ELEMENT.addRaw(signature(page, style, false)).toString();
    }

    /**
     * Writes the declaration with its colours.
     *
     * @param page the documentation
     * @param style writes the words
     * @param linked whether the types lead to their declarations
     * @return the declaration as HTML with its line ends
     */
    @NotNull
    private static String signature(@NotNull final XiniPage page, @NotNull final Style style,
                                    final boolean linked) {
        final StringBuilder html = new StringBuilder();
        int done = 0;
        for (final XiniPage.Token token : page.tokens()) {
            html.append(StringUtil.escapeXmlEntities(page.signature().substring(done, token.start())));
            done = token.end();
            final String word = StringUtil.escapeXmlEntities(page.signature().substring(token.start(), done));
            final TextAttributesKey color = XiniColors.forToken(token.type(), token.modifiers());
            final boolean leads = linked && token.target() != null;
            final String styled = color == null ? word : style.word(word, color);
            if (leads) {
                link(token.target(), HtmlChunk.raw(styled)).appendTo(html);
            } else {
                html.append(styled);
            }
        }
        return html.append(StringUtil.escapeXmlEntities(page.signature().substring(done))).toString();
    }

    /**
     * Writes one line of the column of facts.
     *
     * @param label the label
     * @param content what stands beside it
     * @return the line
     */
    @NotNull
    private static HtmlChunk row(@NotNull final String label, @NotNull final HtmlChunk content) {
        return HtmlChunk.tag("tr").children(
                DocumentationMarkup.SECTION_HEADER_CELL.child(HtmlChunk.p().addText(label + ":")),
                DocumentationMarkup.SECTION_CONTENT_CELL.child(content));
    }

    /**
     * Writes one fact.
     *
     * @param entry the fact
     * @param parameter whether the code of the fact is the name of a parameter
     * @param style writes the texts and the words
     * @return the fact, its first part as a link when it leads somewhere
     */
    @NotNull
    private static HtmlChunk entry(@NotNull final XiniPage.Entry entry, final boolean parameter,
                                   @NotNull final Style style) {
        final HtmlBuilder html = new HtmlBuilder();
        final String text = entry.text().isEmpty() ? "" : inline(XiniDocLinks.inText(style.prose(entry.text())));
        if (entry.code().isEmpty()) {
            html.append(link(entry.target(), HtmlChunk.raw(text)));
        } else {
            final String code = StringUtil.escapeXmlEntities(entry.code());
            html.append(link(entry.target(), HtmlChunk.tag("code")
                    .addRaw(parameter ? style.word(code, XiniColors.PARAMETER) : code)));
            if (!text.isEmpty()) {
                html.appendRaw(" &ndash; ").appendRaw(text);
            }
        }
        return entry.muted() ? DocumentationMarkup.GRAYED_ELEMENT.child(html.toFragment()) : html.toFragment();
    }

    /**
     * Makes a part lead somewhere.
     *
     * @param target where it leads, or {@code null}
     * @param content the part
     * @return the link, or the part itself when it leads nowhere
     */
    @NotNull
    private static HtmlChunk link(@Nullable final XiniPage.Target target, @NotNull final HtmlChunk content) {
        return target == null ? content : HtmlChunk.link(XiniDocLinks.address(target), content);
    }

    /**
     * Takes the paragraph away that Markdown puts around a single line.
     *
     * @param html the converted text
     * @return its content, or the text itself when it is more than one paragraph
     */
    @NotNull
    private static String inline(@NotNull final String html) {
        final String trimmed = html.strip();
        final boolean single = trimmed.startsWith("<p>") && trimmed.indexOf("<p>", 1) < 0;
        return !single ? trimmed : trimmed.substring("<p>".length(),
                trimmed.endsWith("</p>") ? trimmed.length() - "</p>".length() : trimmed.length()).strip();
    }

    /**
     * Returns the icon of a kind, by the name the platform finds it with.
     *
     * @param kind what a name stands for
     * @return the icon
     */
    @NotNull
    private static HtmlChunk icon(@NotNull final String kind) {
        return HtmlChunk.tag("icon").attr("src", "AllIcons." + switch (kind) {
            case "function" -> "Nodes.Function";
            case "method" -> "Nodes.Method";
            case "constant", "variant", "unit", "symbol" -> "Nodes.Constant";
            case "struct" -> "Nodes.Record";
            case "enum", "quantity" -> "Nodes.Enum";
            case "field" -> "Nodes.Field";
            case "key" -> "Nodes.Property";
            case "section" -> "Nodes.Package";
            case "check" -> "Nodes.Test";
            case "parameter" -> "Nodes.Parameter";
            case "variable" -> "Nodes.Variable";
            case "module" -> "Nodes.Module";
            case "include" -> "FileTypes.Config";
            default -> "Nodes.Class";
        });
    }

    /**
     * Writes the icon of XINI files as an address that holds the drawing itself.
     *
     * <p>The IDE reads any other address over the network and does not ask who made the page.
     *
     * @param dark whether the page has a dark background
     * @return the address
     */
    @NotNull
    static String fileIcon(final boolean dark) {
        final String name = dark ? "/icons/xini_dark.svg" : "/icons/xini.svg";
        try (InputStream drawing = XiniPageHtml.class.getResourceAsStream(name)) {
            return "data:image/svg+xml;base64," + Base64.getEncoder()
                    .encodeToString(Objects.requireNonNull(drawing, name).readAllBytes());
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Writes texts and the words of a declaration as HTML.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    interface Style {

        /**
         * Writes a text.
         *
         * @param markdown the text as Markdown
         * @return the text as HTML
         */
        @NotNull
        String prose(@NotNull String markdown);

        /**
         * Writes a word of a declaration with its colour.
         *
         * @param word the word as HTML
         * @param color entry of the colour scheme
         * @return the word as HTML
         */
        @NotNull
        String word(@NotNull String word, @NotNull TextAttributesKey color);

        /**
         * Returns the address of the icon of XINI files.
         *
         * @return the address
         */
        @NotNull
        String fileIcon();
    }

    /**
     * Writes texts and words as the IDE does in the documentation of its own languages.
     *
     * @param project project of the editor
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record PlatformStyle(@NotNull Project project) implements Style {

        /**
         * Writes a text with the converter of the platform.
         *
         * @param markdown the text as Markdown
         * @return the text as HTML
         */
        @Override
        @NotNull
        public String prose(@NotNull final String markdown) {
            return DocMarkdownToHtmlConverter.convert(this.project, markdown);
        }

        /**
         * Colours a word as the settings for quick documentation say. A link keeps the colour of the editor.
         *
         * @param word the word as HTML
         * @param color entry of the colour scheme
         * @return the word as HTML
         */
        @Override
        @NotNull
        public String word(@NotNull final String word, @NotNull final TextAttributesKey color) {
            final StringBuilder html = new StringBuilder();
            QuickDocHighlightingHelper.appendStyledSignatureFragment(html, word, color);
            return html.toString();
        }

        /**
         * Returns the icon of XINI files for the current theme.
         *
         * @return the address
         */
        @Override
        @NotNull
        public String fileIcon() {
            return XiniPageHtml.fileIcon(!JBColor.isBright());
        }
    }
}
