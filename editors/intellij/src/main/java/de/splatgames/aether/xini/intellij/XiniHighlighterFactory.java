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
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.AsyncFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.FileContentUtilCore;
import de.splatgames.aether.xini.intellij.lang.XiniColorLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Creates the highlighters of XINI files.
 *
 * <p>A library text has its colours from its index. Every other file has the colours that its tokens alone decide, at
 * once and without a server; the language server adds those of the names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLexerColors
 * @see XiniLibraryHighlighter
 * @see XiniSemanticTokensSupport
 */
public final class XiniHighlighterFactory extends SyntaxHighlighterFactory {

    /**
     * Name of a text without a file.
     */
    @NotNull
    private static final String NAME = "x.xini";

    /**
     * Creates the extension-point implementation.
     */
    public XiniHighlighterFactory() {
    }

    /**
     * Creates the highlighter of a file.
     *
     * @param project project of the editor, or {@code null}
     * @param file file to colour, or {@code null} when there is only a text
     * @return a new highlighter
     */
    @Override
    @NotNull
    public SyntaxHighlighter getSyntaxHighlighter(@Nullable final Project project, @Nullable final VirtualFile file) {
        final String address = file == null ? null : XiniLibrary.address(file);
        final XiniLibraryIndex index = address == null ? null : XiniLibraryIndex.of(address);
        return index != null ? new XiniLibraryHighlighter(index)
                : new Lexed(file == null ? NAME : file.getName(), address != null);
    }

    /**
     * Parses a renamed XINI file anew and gives its open editors a new highlighter.
     *
     * <p>The name of a file decides whether its text is INI or XINI. The platform replaces a highlighter when a rename
     * changes the file type, which a file mapped to XINI keeps when its name then ends in {@code .xini}.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Renames implements AsyncFileListener {

        /**
         * Creates the extension-point implementation.
         */
        public Renames() {
        }

        /**
         * Picks the renames out of changes that are about to happen.
         *
         * @param events the changes
         * @return what replaces the highlighters once the files have their new names, or {@code null} without a rename
         */
        @Override
        @Nullable
        public ChangeApplier prepareChange(@NotNull final List<? extends VFileEvent> events) {
            final List<VirtualFile> renamed = new ArrayList<>();
            for (final VFileEvent event : events) {
                if (event instanceof final VFilePropertyChangeEvent change && change.isRename()) {
                    renamed.add(change.getFile());
                }
            }
            return renamed.isEmpty() ? null : new ChangeApplier() {
                @Override
                public void afterVfsChange() {
                    // A file must not be parsed anew while the platform still handles its rename.
                    ApplicationManager.getApplication().invokeLater(() -> renamed.forEach(Renames::readAgain));
                }
            };
        }

        /**
         * Parses one file anew and replaces its highlighters, if it is a XINI file.
         *
         * @param file renamed file
         */
        private static void readAgain(@NotNull final VirtualFile file) {
            if (!file.isValid() || file.getFileType() != XiniFileType.INSTANCE) {
                return;
            }
            // The platform does not always do so itself when the file type stays the same.
            ApplicationManager.getApplication().runWriteAction(() -> FileContentUtilCore.reparseFiles(file));
            final Document document = FileDocumentManager.getInstance().getCachedDocument(file);
            if (document == null) {
                return;
            }
            for (final Editor editor : EditorFactory.getInstance().getEditors(document)) {
                if (editor instanceof final EditorEx open) {
                    open.setHighlighter(EditorHighlighterFactory.getInstance()
                            .createEditorHighlighter(editor.getProject(), file));
                }
            }
        }
    }

    /**
     * Splits a text into the tokens of XINI and gives each the colour that its kind decides.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Lexed extends SyntaxHighlighterBase {

        /**
         * Name of the file.
         */
        @NotNull
        private final String name;

        /**
         * Whether the file belongs to the XINI library.
         */
        private final boolean library;

        /**
         * Creates the highlighter of one file.
         *
         * @param name name of the file
         * @param library whether the file belongs to the XINI library
         */
        private Lexed(@NotNull final String name, final boolean library) {
            this.name = Objects.requireNonNull(name, "name");
            this.library = library;
        }

        /**
         * Creates a lexer that can start in the middle of the text.
         *
         * @return a new lexer
         */
        @Override
        @NotNull
        public Lexer getHighlightingLexer() {
            return new XiniColorLexer(this.name, this.library);
        }

        /**
         * Returns the colour of an element type.
         *
         * @param type type from the lexer
         * @return an array with the colour, empty for a type without one
         */
        @Override
        public @NotNull TextAttributesKey @NotNull [] getTokenHighlights(@NotNull final IElementType type) {
            return XiniLexerColors.of(type);
        }
    }
}
