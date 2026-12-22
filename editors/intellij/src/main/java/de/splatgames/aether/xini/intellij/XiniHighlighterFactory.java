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
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.intellij.lang.XiniEditorLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Creates the highlighters of XINI files.
 *
 * <p>A library text has its colours from its index. Every other file is split into the tokens of XINI, but gets its
 * colours from the language server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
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
                : new Plain(file == null ? NAME : file.getName(), address != null);
    }

    /**
     * Splits a text into the tokens of XINI and gives none of them a colour.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Plain extends SyntaxHighlighterBase {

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
        private Plain(@NotNull final String name, final boolean library) {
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
            return new XiniEditorLexer(this.name, this.library);
        }

        /**
         * Returns the colour of an element type.
         *
         * @param type type from the lexer
         * @return an empty array
         */
        @Override
        public @NotNull TextAttributesKey @NotNull [] getTokenHighlights(@NotNull final IElementType type) {
            return TextAttributesKey.EMPTY_ARRAY;
        }
    }
}
