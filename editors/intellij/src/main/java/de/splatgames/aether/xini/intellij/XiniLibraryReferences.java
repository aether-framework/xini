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

import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.impl.FakePsiElement;
import com.intellij.util.ProcessingContext;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.List;
import java.util.Objects;

/**
 * Makes the names in a library text lead to their declarations, with the links of its index.
 *
 * <p>The references belong to the file, and each one covers the range of its name within the whole text. A file that is
 * no library text gets no reference here: the language server resolves its names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryIndex
 */
public final class XiniLibraryReferences extends PsiReferenceContributor {

    /**
     * Creates the extension-point implementation.
     */
    public XiniLibraryReferences() {
    }

    /**
     * Registers the references of library texts.
     *
     * @param registrar registry of the XINI language
     */
    @Override
    public void registerReferenceProviders(@NotNull final PsiReferenceRegistrar registrar) {
        registrar.registerReferenceProvider(PlatformPatterns.psiFile(XiniPsiFile.class), new Provider());
    }

    /**
     * Creates one reference for each link of a library text.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Provider extends PsiReferenceProvider {

        /**
         * Returns the references of a XINI file.
         *
         * @param element file the platform asks about
         * @param context context of the match, not used
         * @return the references in the order of the text, empty for a file that is no library text
         */
        @Override
        public @NotNull PsiReference @NotNull [] getReferencesByElement(@NotNull final PsiElement element,
                                                                       @NotNull final ProcessingContext context) {
            final XiniLibraryIndex index = element instanceof final PsiFile file ? XiniLibraryIndex.of(file) : null;
            if (index == null) {
                return PsiReference.EMPTY_ARRAY;
            }
            final List<XiniLibraryIndex.Link> links = index.links();
            final PsiReference[] references = new PsiReference[links.size()];
            for (int position = 0; position < references.length; position++) {
                references[position] = new Reference(element, links.get(position));
            }
            return references;
        }
    }

    /**
     * A name in a library text that leads to its declaration.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reference extends PsiReferenceBase<PsiElement> {

        /**
         * Link of the index.
         */
        @NotNull
        private final XiniLibraryIndex.Link link;

        /**
         * Creates the reference of one link.
         *
         * @param file library text that holds the name
         * @param link link of the index
         */
        private Reference(@NotNull final PsiElement file, @NotNull final XiniLibraryIndex.Link link) {
            super(file, new TextRange(link.start(), link.end()), false);
            this.link = link;
        }

        /**
         * Finds the declaration.
         *
         * @return the declared name, or {@code null} when its text cannot be found
         */
        @Override
        @Nullable
        public PsiElement resolve() {
            final VirtualFile opened = XiniLibrary.file(this.link.address());
            final PsiFile file = opened == null ? null
                    : PsiManager.getInstance(this.getElement().getProject()).findFile(opened);
            final TextRange range = new TextRange(this.link.targetStart(), this.link.targetEnd());
            return file == null || range.getEndOffset() > file.getTextLength() ? null : new Declaration(file, range);
        }
    }

    /**
     * The name of a declaration in a library text, the place the editor goes to.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Declaration extends FakePsiElement {

        /**
         * Library text that holds the declaration.
         */
        @NotNull
        private final PsiFile file;

        /**
         * Range of the declared name.
         */
        @NotNull
        private final TextRange range;

        /**
         * Creates the target of a reference.
         *
         * @param file library text that holds the declaration
         * @param range range of the declared name
         */
        private Declaration(@NotNull final PsiFile file, @NotNull final TextRange range) {
            this.file = file;
            this.range = range;
        }

        /**
         * Returns the library text.
         *
         * @return the file
         */
        @Override
        @NotNull
        public PsiElement getParent() {
            return this.file;
        }

        /**
         * Returns the declared name.
         *
         * @return the text of the range
         */
        @Override
        @NotNull
        public String getName() {
            return this.range.substring(this.file.getText());
        }

        /**
         * Returns the declared name as the text of the element.
         *
         * @return the text of the range
         */
        @Override
        @NotNull
        public String getText() {
            return this.getName();
        }

        /**
         * Returns the file name, shown beside the name in a list of targets.
         *
         * @return the name of the library text
         */
        @Override
        @NotNull
        public String getLocationString() {
            return this.file.getName();
        }

        /**
         * Returns the icon of XINI files.
         *
         * @param open platform flag without a meaning here
         * @return the icon
         */
        @Override
        @NotNull
        public Icon getIcon(final boolean open) {
            return XiniFileType.INSTANCE.getIcon();
        }

        /**
         * Returns the offset the editor goes to.
         *
         * @return the start of the declared name
         */
        @Override
        public int getTextOffset() {
            return this.range.getStartOffset();
        }

        /**
         * Returns the length of the declared name.
         *
         * @return the length in UTF-16 units
         */
        @Override
        public int getTextLength() {
            return this.range.getLength();
        }

        /**
         * Returns the range of the declared name.
         *
         * @return the range in the library text
         */
        @Override
        @NotNull
        public TextRange getTextRange() {
            return this.range;
        }

        /**
         * Tests whether another element is the same declaration.
         *
         * @param other object to compare, or {@code null}
         * @return {@code true} when file and range are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Declaration declaration && declaration.file.equals(this.file)
                    && declaration.range.equals(this.range);
        }

        /**
         * Returns a hash of the file and the range.
         *
         * @return the hash
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.file, this.range);
        }
    }
}
