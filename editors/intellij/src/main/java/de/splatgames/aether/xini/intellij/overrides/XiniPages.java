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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspServerState;
import de.splatgames.aether.xini.intellij.XiniPage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Asks the language server for the documentation of a name and adds the places that override a key.
 *
 * <p>The server finds the overridden entries in the files that the document includes, but it would have to read the
 * whole workspace for those that override the key. {@link XiniOverridesService} knows them already for the icons in the
 * gutter, so the documentation is there at once.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniPages {

    /**
     * Greatest number of overriding places that a page lists.
     */
    private static final int MAX_PLACES = 5;

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private XiniPages() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the documentation at an offset. Needs read access, and waits for the server for a short time.
     *
     * @param project project of the file
     * @param file the file
     * @param document its text
     * @param offset offset in the text
     * @return the documentation, or {@code null} when there is none and while the server does not run
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static XiniPage at(@NotNull final Project project, @NotNull final VirtualFile file,
                              @NotNull final Document document, final int offset) {
        final LspClient client = XiniOverridesService.client(Objects.requireNonNull(project, "project"));
        if (client == null || client.getState() != LspServerState.Running) {
            return null;
        }
        final int line = document.getLineNumber(offset);
        final XiniPage page = XiniPage.read(XiniOverridesServer.document(client, file, line,
                offset - document.getLineStartOffset(line)));
        final XiniPage.Target own = page == null || page.foot() == null || !"key".equals(page.kind()) ? null
                : page.foot().target();
        final XiniOverridesService service = XiniOverridesService.of(project);
        if (own == null || own.line() >= document.getLineCount() || !file.equals(service.file(own.uri()))) {
            return page;
        }
        final int name = document.getLineStartOffset(own.line()) + own.character();
        for (final XiniOverridesService.Marked mark : service.marks(file)) {
            if (mark.marker().getStartOffset() <= name && name <= mark.marker().getEndOffset()
                    && !mark.key().overriddenBy().isEmpty()) {
                return page.with(row(project, service, mark.key().overriddenBy()));
            }
        }
        return page;
    }

    /**
     * Returns the file of an address the server has sent. Needs read access.
     *
     * @param project the project
     * @param uri the address
     * @return the file, or {@code null} when it does not exist or the server does not run
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static VirtualFile file(@NotNull final Project project, @NotNull final String uri) {
        final LspClient client = XiniOverridesService.client(Objects.requireNonNull(project, "project"));
        final VirtualFile file = client == null ? null : client.getDescriptor().findFileByUri(uri);
        return file != null && file.isValid() ? file : null;
    }

    /**
     * Lists the places that override a key.
     *
     * @param project project of the files
     * @param service service that finds the files
     * @param places the places, the nearest first
     * @return the places under their label, with the number of those that are left out
     */
    @NotNull
    private static XiniPage.Row row(@NotNull final Project project, @NotNull final XiniOverridesService service,
                                    @NotNull final List<KeyOverrides.Target> places) {
        final List<XiniPage.Entry> entries = new ArrayList<>();
        for (final KeyOverrides.Target place : places.subList(0, Math.min(MAX_PLACES, places.size()))) {
            entries.add(new XiniPage.Entry("", escape(OverridePlaces.nameOf(project, place.uri(),
                    service.file(place.uri()))) + ", line " + (place.line() + 1),
                    new XiniPage.Target(place.uri(), place.line(), place.column()), false));
        }
        if (places.size() > MAX_PLACES) {
            entries.add(new XiniPage.Entry("", "and " + (places.size() - MAX_PLACES) + " more", null, true));
        }
        return new XiniPage.Row("Overridden by", entries);
    }

    /**
     * Writes a name so that Markdown shows it as it is.
     *
     * @param name name of a file
     * @return the name with a backslash before each mark
     */
    @NotNull
    private static String escape(@NotNull final String name) {
        return name.replaceAll("([\\\\`*_{}\\[\\]<>()#+!|&~-])", "\\\\$1");
    }
}
