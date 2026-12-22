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

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationLinkHandler;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.LinkResolveResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes the names in the rendered documentation of a library text lead to their declarations.
 *
 * <p>A click shows the documentation of the declaration, and a click with the key for <i>Go to Declaration</i>
 * opens it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniInlineDocumentation
 */
public final class XiniDocLinks implements DocumentationLinkHandler {

    /**
     * Beginning of an address that the IDE resolves itself and never hands to a browser.
     */
    @NotNull
    private static final String SCHEME = "psi_element://";

    /**
     * Address of a declaration: the library text and the offset of the name in it.
     */
    @NotNull
    private static final Pattern PLACE = Pattern.compile(Pattern.quote(SCHEME) + "([a-z0-9_:/]{1,200})#([0-9]{1,9})");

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
     * Finds the declaration of an address.
     *
     * @param target documentation that holds the link
     * @param url address of the link
     * @return the declaration, or {@code null} for an address of somebody else and for one that leads nowhere
     */
    @Override
    @Nullable
    public LinkResolveResult resolveLink(@NotNull final DocumentationTarget target, @NotNull final String url) {
        final Matcher place = PLACE.matcher(url);
        if (!(target instanceof final XiniLibraryDocumentation.Target source) || !place.matches()) {
            return null;
        }
        final String address = place.group(1);
        final int offset = Integer.parseInt(place.group(2));
        final VirtualFile file = XiniLibrary.file(address);
        final String text = XiniLibrary.text(address);
        final XiniLibraryIndex index = XiniLibraryIndex.of(address);
        final XiniLibraryIndex.Hover hover = index == null ? null : index.hoverAt(offset);
        if (file == null || text == null || hover == null) {
            return null;
        }
        return LinkResolveResult.resolvedTarget(new XiniLibraryDocumentation.Target(source.project(),
                text.substring(hover.start(), hover.end()), hover.markdown(),
                new OpenFileDescriptor(source.project(), file, hover.start())));
    }
}
