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
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.overrides.XiniPages;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Shows the documentation of the names in the XINI files of a project, with the parts the language server sends.
 *
 * <p>The page replaces the platform's own view of a hover, which only knows one text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryDocumentation
 * @see XiniUses
 */
public final class XiniDocumentation implements DocumentationTargetProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniDocumentation() {
    }

    /**
     * Returns the documentation at an offset of a file.
     *
     * @param file file of the editor
     * @param offset offset of the caret or the mouse
     * @return one target for a name the server knows, otherwise an empty list
     */
    @Override
    @NotNull
    public @Unmodifiable List<? extends DocumentationTarget> documentationTargets(@NotNull final PsiFile file,
                                                                                 final int offset) {
        final VirtualFile opened = file.getOriginalFile().getVirtualFile();
        if (opened == null || !XiniClientDescriptor.supports(opened)) {
            return List.of();
        }
        return only(file, opened, offset);
    }

    /**
     * Returns the documentation at an offset unless another provider has it already.
     *
     * <p>The platform shows the pages of all providers behind each other, with arrows between them. Its own provider
     * asks the symbol that {@link XiniUses} finds, whose page is the same and leads to the declaration as well.
     *
     * @param file file of the editor
     * @param opened the file on the disk or in the library
     * @param offset offset of the caret or the mouse
     * @return one target for a known name without a page, otherwise an empty list
     */
    @NotNull
    static @Unmodifiable List<XiniDocTarget> only(@NotNull final PsiFile file, @NotNull final VirtualFile opened,
                                                  final int offset) {
        final XiniDocTarget target = at(file.getProject(), opened, offset, false);
        if (target == null) {
            return List.of();
        }
        for (final DocumentationTargetProvider other : EP_NAME.getExtensionList()) {
            // The two providers of the plugin serve different files and must not ask each other.
            if (!(other instanceof XiniDocumentation) && !(other instanceof XiniLibraryDocumentation)
                    && other.documentationTargets(file, offset).stream().anyMatch(XiniDocTarget.class::isInstance)) {
                return List.of();
            }
        }
        return List.of(target);
    }

    /**
     * Returns the documentation at a place, from the index for a text of the library and else from the server.
     *
     * @param project project of the editor
     * @param file the file
     * @param offset offset in the file
     * @param jumping whether the target offers the jump to the place
     * @return the documentation, or {@code null} when there is none
     */
    @Nullable
    static XiniDocTarget at(@NotNull final Project project, @NotNull final VirtualFile file, final int offset,
                            final boolean jumping) {
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        if (document == null || offset < 0 || offset > document.getTextLength()) {
            return null;
        }
        final OpenFileDescriptor jump = jumping ? new OpenFileDescriptor(project, file, offset) : null;
        final String address = XiniLibrary.address(file);
        if (address != null) {
            final XiniLibraryIndex index = XiniLibraryIndex.of(address);
            final XiniLibraryIndex.Hover hover = index == null ? null : index.hoverAt(offset);
            return hover == null || hover.end() > document.getTextLength() ? null
                    : new XiniDocTarget(project, document.getCharsSequence().subSequence(hover.start(), hover.end())
                            .toString(), hover.page(), jump);
        }
        final XiniPage page = XiniPages.at(project, file, document, offset);
        return page == null ? null
                : new XiniDocTarget(project, wordAt(document.getCharsSequence(), offset), page, jump);
    }

    /**
     * Returns the offset of a place.
     *
     * @param file the file
     * @param line zero-based line
     * @param character number of UTF-16 units before the place in its line
     * @return the offset, at most the end of the line, or {@code -1} when the file has no such line
     */
    static int offset(@NotNull final VirtualFile file, final int line, final int character) {
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        return document == null || line < 0 || character < 0 || line >= document.getLineCount() ? -1
                : Math.min(document.getLineStartOffset(line) + character, document.getLineEndOffset(line));
    }

    /**
     * Returns the name around an offset, for the title of the documentation.
     *
     * @param text text of the file
     * @param offset offset inside or directly behind the name
     * @return the name, or an empty text beside a mark
     */
    @NotNull
    private static String wordAt(@NotNull final CharSequence text, final int offset) {
        int start = offset;
        int end = offset;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
            end++;
        }
        return text.subSequence(start, end).toString();
    }
}
