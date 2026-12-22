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

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.InlineDocumentation;
import com.intellij.platform.backend.documentation.InlineDocumentationProvider;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Offers the documentation comments of XINI files to the rendered view of the IDE.
 *
 * <p>The IDE adds the icon beside each comment, the action <i>Toggle Rendered View</i> and the setting that renders all
 * comments. The comments are found in the text of the editor and not asked from the language server, so they are there
 * as soon as a file opens. Plain INI files have none.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniDocComments
 * @see XiniDocHtml
 */
public final class XiniInlineDocumentation implements InlineDocumentationProvider {

    /**
     * Name of the file that marks the root of the sources of the XINI library.
     */
    @NotNull
    private static final String MARKER = ".xini-library";

    /**
     * Directory of the module whose files all share the version in its {@code module.xini}.
     */
    @NotNull
    private static final String PRELUDE = "prelude";

    /**
     * Greatest number of directories above a file that are searched for the mark.
     */
    private static final int MAX_PARENTS = 64;

    /**
     * Creates the extension-point implementation.
     */
    public XiniInlineDocumentation() {
    }

    /**
     * Returns the documentation comments of a file.
     *
     * @param file file of the editor, of any kind
     * @return the comments in the order of the text, empty for a file that is no XINI file
     */
    @Override
    @NotNull
    public @Unmodifiable Collection<InlineDocumentation> inlineDocumentationItems(@Nullable final PsiFile file) {
        return file == null ? List.of() : List.copyOf(items(file));
    }

    /**
     * Returns the documentation comment at an exact place.
     *
     * @param file file of the editor, of any kind
     * @param textRange range of the comment
     * @return the comment, or {@code null} when none has this range
     */
    @Override
    @Nullable
    public InlineDocumentation findInlineDocumentation(@NotNull final PsiFile file,
                                                       @NotNull final TextRange textRange) {
        for (final Item item : items(file)) {
            if (item.getDocumentationRange().equals(textRange)) {
                return item;
            }
        }
        return null;
    }

    /**
     * Returns the comments of a file, read once for each state of its text.
     *
     * @param file file of the editor
     * @return the comments
     */
    @NotNull
    private static @Unmodifiable List<Item> items(@NotNull final PsiFile file) {
        final VirtualFile opened = file.getOriginalFile().getVirtualFile();
        if (opened == null || XiniLibrary.address(opened) == null && !XiniClientDescriptor.supports(opened)) {
            return List.of();
        }
        return CachedValuesManager.getCachedValue(file, () -> read(file, opened));
    }

    /**
     * Reads the comments of a XINI file.
     *
     * @param file file of the editor
     * @param opened the same file in the file system of the project
     * @return the comments with everything they depend on
     */
    @NotNull
    private static CachedValueProvider.Result<List<Item>> read(@NotNull final PsiFile file,
                                                               @NotNull final VirtualFile opened) {
        final CharSequence text = file.getViewProvider().getContents();
        if (!XiniDocComments.isXini(text, opened.getExtension())) {
            return CachedValueProvider.Result.create(List.of(), file);
        }
        final String address = XiniLibrary.address(opened);
        final VirtualFile root = address == null ? sourceRoot(opened) : null;
        final List<Object> dependencies = new ArrayList<>();
        dependencies.add(file);
        dependencies.add(VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS);
        String inherited = null;
        if (address != null && address.startsWith("xini:" + PRELUDE + "/")) {
            final String module = XiniLibrary.text("xini:" + PRELUDE + "/module");
            inherited = module == null ? null : XiniDocComments.version(module);
        } else if (root != null) {
            final VirtualFile prelude = root.findChild(PRELUDE);
            final VirtualFile module = prelude == null || !isBelow(opened, prelude) ? null
                    : prelude.findChild("module.xini");
            final PsiFile source = module == null ? null : PsiManager.getInstance(file.getProject()).findFile(module);
            if (source != null) {
                inherited = XiniDocComments.version(source.getViewProvider().getContents());
                dependencies.add(source);
            }
        }
        final String snapshot = text.toString();
        final List<Item> items = new ArrayList<>();
        for (final XiniDocComments.Comment comment : XiniDocComments.scan(snapshot, address != null || root != null,
                inherited, ProgressManager::checkCanceled)) {
            // A comment without text is no item, so that its source stays visible.
            if (!XiniDocHtml.render(snapshot, comment, (start, end) -> null, ProgressManager::checkCanceled)
                    .isEmpty()) {
                items.add(new Item(file, snapshot, comment));
            }
        }
        return CachedValueProvider.Result.create(List.copyOf(items), dependencies);
    }

    /**
     * Returns the root of the library sources a file belongs to.
     *
     * @param file file of the project
     * @return the directory with the mark, or {@code null} when the file is no source of the library
     */
    @Nullable
    private static VirtualFile sourceRoot(@NotNull final VirtualFile file) {
        VirtualFile directory = file.getParent();
        for (int step = 0; step < MAX_PARENTS && directory != null && directory.isValid(); step++) {
            if (directory.findChild(MARKER) != null) {
                return directory;
            }
            directory = directory.getParent();
        }
        return null;
    }

    /**
     * Tests whether a file lies below a directory.
     *
     * @param file file to test
     * @param directory directory
     * @return whether one of the nearest parents of the file is the directory
     */
    private static boolean isBelow(@NotNull final VirtualFile file, @NotNull final VirtualFile directory) {
        VirtualFile parent = file.getParent();
        for (int step = 0; step < MAX_PARENTS && parent != null; step++) {
            if (parent.equals(directory)) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * One documentation comment of a file.
     *
     * @param file file of the editor
     * @param text text in which the comment was found
     * @param comment place of the comment
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Item(@NotNull PsiFile file, @NotNull String text, @NotNull XiniDocComments.Comment comment)
            implements InlineDocumentation {

        /**
         * Returns the range of the comment.
         *
         * @return the range from the first mark to the end of the last line
         */
        @Override
        @NotNull
        public TextRange getDocumentationRange() {
            return new TextRange(this.comment.start(), this.comment.end());
        }

        /**
         * Returns the range of the declaration the comment belongs to.
         *
         * @return the range, or {@code null} when the comment belongs to no declaration
         */
        @Override
        @Nullable
        public TextRange getDocumentationOwnerRange() {
            return this.comment.ownerStart() < 0 ? null
                    : new TextRange(this.comment.ownerStart(), this.comment.ownerEnd());
        }

        /**
         * Writes the comment as HTML.
         *
         * @return the HTML, or {@code null} for a comment without text, which stays as it is
         */
        @Override
        @Nullable
        public String renderText() {
            final XiniLibraryIndex index = XiniLibraryIndex.of(this.file);
            final String html = XiniDocHtml.render(this.text, this.comment, (final int start, final int end) ->
                    index == null ? null : XiniDocLinks.address(index, start, end));
            return html.isEmpty() ? null : html;
        }

        /**
         * Returns the documentation whose links {@link XiniDocLinks} follows.
         *
         * @return a target for a library text, {@code null} for every other file, whose names lead nowhere
         */
        @Override
        @Nullable
        public DocumentationTarget getOwnerTarget() {
            final VirtualFile opened = this.file.getOriginalFile().getVirtualFile();
            final String address = opened == null ? null : XiniLibrary.address(opened);
            return address == null ? null
                    : new XiniLibraryDocumentation.Target(this.file.getProject(), address, "", null);
        }
    }
}
