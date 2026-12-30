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

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationLinkHandler;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.LinkResolveResult;
import de.splatgames.aether.xini.intellij.overrides.XiniPages;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes the names in a documentation lead to their declarations.
 *
 * <p>A click shows the documentation of the declaration, and a click with the key for <i>Go to Declaration</i>
 * opens it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniInlineDocumentation
 * @see XiniPageHtml
 */
public final class XiniDocLinks implements DocumentationLinkHandler {

    /**
     * Beginning of an address that the IDE resolves itself and never hands to a browser.
     */
    @NotNull
    private static final String SCHEME = "psi_element://";

    /**
     * Address of a declaration in a library text: the text and the offset of the name in it.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile(Pattern.quote(SCHEME) + "([a-z0-9_:/]{1,200})#([0-9]{1,9})");

    /**
     * Address of a place in any file: the address of the file, the line and the character, both counted from 0.
     */
    @NotNull
    private static final Pattern PLACE = Pattern.compile(
            Pattern.quote(SCHEME) + "([^#]{1,8192})#([0-9]{1,9}):([0-9]{1,9})");

    /**
     * What a Markdown text is read as while the addresses of its links are replaced: an escaped character or a code
     * span, both of which stay as they are, or the end of a link whose address the server wrote: the file, the line and
     * the column, both counted from 1. An address of the web is one that the text wrote itself.
     */
    @NotNull
    private static final Pattern WRITTEN = Pattern.compile("\\\\[\\s\\S]|(?<!`)(`++)(?s:.*?)(?<!`)\\1(?!`)"
            + "|\\]\\(<(?!(?i:https?|mailto):)([^<>\\s#]{1,8192})#L([1-9][0-9]{0,8}),([1-9][0-9]{0,8})>\\)");

    /**
     * Creates the extension-point implementation.
     */
    public XiniDocLinks() {
    }

    /**
     * Writes the address of the declaration a name in a library text stands for.
     *
     * <p>A name such as {@code List::push} has one link for each part; the last one is the declaration it means.
     *
     * @param index index of the text that holds the name
     * @param start offset of the name
     * @param end end of the name
     * @return the address, or {@code null} when the name leads nowhere
     * @throws NullPointerException if {@code index} is {@code null}
     */
    @Nullable
    static String address(@NotNull final XiniLibraryIndex index, final int start, final int end) {
        XiniLibraryIndex.Link last = null;
        for (final XiniLibraryIndex.Link link : Objects.requireNonNull(index, "index").links()) {
            if (link.start() >= end) {
                break;
            }
            if (link.start() >= start && link.end() <= end) {
                last = link;
            }
        }
        return last == null ? null : SCHEME + last.address() + "#" + last.targetStart();
    }

    /**
     * Writes the address of a place that a part of a documentation leads to.
     *
     * @param target the place
     * @return the address
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    static String address(@NotNull final XiniPage.Target target) {
        return SCHEME + target.uri() + "#" + target.line() + ":" + target.character();
    }

    /**
     * Lets the links of a Markdown text that lead to a place in a file open its documentation.
     *
     * <p>This has to happen before the text is converted to HTML: the converter of the IDE leaves the address of a link
     * to a file empty.
     *
     * @param markdown the text
     * @return the text, whose links to the web and whose code are unchanged
     * @throws NullPointerException if {@code markdown} is {@code null}
     */
    @NotNull
    static String inText(@NotNull final String markdown) {
        return WRITTEN.matcher(Objects.requireNonNull(markdown, "markdown")).replaceAll(link ->
                Matcher.quoteReplacement(link.group(2) == null ? link.group()
                        : "](<" + SCHEME + link.group(2) + "#" + (Integer.parseInt(link.group(3)) - 1) + ":"
                                + (Integer.parseInt(link.group(4)) - 1) + ">)"));
    }

    /**
     * Finds the declaration of an address.
     *
     * @param target documentation that holds the link
     * @param url address of the link
     * @return the declaration, or {@code null} for an address of somebody else and for one that leads nowhere
     */
    @Override
    @Nullable
    public LinkResolveResult resolveLink(@NotNull final DocumentationTarget target, @NotNull final String url) {
        if (!(target instanceof final XiniDocTarget source)) {
            return null;
        }
        final Matcher name = NAME.matcher(url);
        final Matcher place = PLACE.matcher(url);
        final XiniDocTarget found;
        if (name.matches()) {
            final VirtualFile file = XiniLibrary.file(name.group(1));
            found = file == null ? null
                    : XiniDocumentation.at(source.project(), file, Integer.parseInt(name.group(2)), true);
        } else if (place.matches()) {
            found = at(source.project(), place.group(1), Integer.parseInt(place.group(2)),
                    Integer.parseInt(place.group(3)));
        } else {
            return null;
        }
        return found == null ? null : LinkResolveResult.resolvedTarget(found);
    }

    /**
     * Finds the file that the server names.
     *
     * @param project project of the documentation
     * @param uri address of a file or of a text of the library
     * @return the file, or {@code null} when there is none
     */
    @Nullable
    static VirtualFile file(@NotNull final Project project, @NotNull final String uri) {
        return XiniLibrary.isLibrary(uri) ? XiniLibrary.file(uri) : XiniPages.file(project, uri);
    }

    /**
     * Returns the documentation of a place, or its line when nothing there is documented.
     *
     * @param project project of the documentation
     * @param uri address of the file
     * @param line zero-based line
     * @param character number of UTF-16 units before the place in its line
     * @return the documentation with the jump to the place, or {@code null} when there is no such file or line
     */
    @Nullable
    private static XiniDocTarget at(@NotNull final Project project, @NotNull final String uri, final int line,
                                    final int character) {
        final VirtualFile file = file(project, uri);
        final int offset = file == null ? -1 : XiniDocumentation.offset(file, line, character);
        if (offset < 0) {
            return null;
        }
        final XiniDocTarget documented = XiniDocumentation.at(project, file, offset, true);
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        if (documented != null || document == null) {
            return documented;
        }
        final String source = document.getText(new TextRange(document.getLineStartOffset(line),
                document.getLineEndOffset(line))).strip();
        final String foot = file.getName() + ", line " + (line + 1);
        return new XiniDocTarget(project, file.getName(), new XiniPage("include", null,
                source.isEmpty() ? file.getName() : source, List.of(), null, "", List.of(),
                new XiniPage.Place(foot, null), null), new OpenFileDescriptor(project, file, offset));
    }
}
