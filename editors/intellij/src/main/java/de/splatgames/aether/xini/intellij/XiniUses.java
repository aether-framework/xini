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

import com.intellij.model.Pointer;
import com.intellij.model.Symbol;
import com.intellij.model.psi.ImplicitReferenceProvider;
import com.intellij.model.psi.PsiSymbolReference;
import com.intellij.navigation.NavigatableSymbol;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationSymbol;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.navigation.NavigationRequest;
import com.intellij.platform.backend.navigation.NavigationTarget;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Leads from the use of a name to its declaration while the key for <i>Go to Declaration</i> is held.
 *
 * <p>The platform asks a language server only when an action such as <i>Go to Declaration</i> runs. The mouse over a
 * name is no action, so without this class the name is not underlined and has no hint.
 *
 * <p>The platform asks for each element from the smallest to the file and takes the first answer. Its own provider for
 * language servers answers for the file, so this class does the same and comes last: whenever the platform asks the
 * server itself, that answer counts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniDocumentation
 */
public final class XiniUses implements ImplicitReferenceProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniUses() {
    }

    /**
     * Returns the use of a name.
     *
     * @param element element of any file
     * @param offset offset in the element
     * @return the use, or {@code null} for the declaration of a name and for everything without one
     */
    @Override
    @Nullable
    public PsiSymbolReference getImplicitReference(@NotNull final PsiElement element, final int offset) {
        return element instanceof final XiniPsiFile file ? use(file, offset) : null;
    }

    /**
     * Returns whether the platform finds the use of a name at an offset, whose documentation it then shows by itself.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @return whether the name leads to a declaration elsewhere
     */
    static boolean isUse(@NotNull final PsiFile file, final int offset) {
        return file instanceof final XiniPsiFile own && use(own, offset) != null;
    }

    /**
     * Finds the use of a name.
     *
     * @param file the file
     * @param offset offset in the file
     * @return the use, or {@code null} for the declaration of a name and for everything without one
     */
    @Nullable
    private static Use use(@NotNull final XiniPsiFile file, final int offset) {
        final PsiElement word = file.findElementAt(offset);
        final VirtualFile shown = file.getOriginalFile().getVirtualFile();
        if (shown == null || word == null || !isWord(word.getText())) {
            return null;
        }
        final TextRange range = word.getTextRange();
        final XiniDocTarget target = XiniDocumentation.at(file.getProject(), shown, offset, false);
        if (target == null || target.page() == null) {
            return null;
        }
        XiniPage.Place place = target.page().foot();
        if (place == null || place.target() == null) {
            place = unitBehind(file, shown, offset);
        }
        if (place == null || place.target() == null) {
            return null;
        }
        final XiniPage.Target declared = place.target();
        final VirtualFile there = XiniDocLinks.file(file.getProject(), declared.uri());
        final int start = there == null ? -1
                : XiniDocumentation.offset(there, declared.line(), declared.character());
        if (start < 0 || there.equals(shown) && range.contains(start)) {
            return null;
        }
        return new Use(file, range, new Declared(file.getProject(), target.name(), target.page(), there, start));
    }

    /**
     * Returns where the unit behind the digits of a quantity such as {@code 2g} is declared.
     *
     * <p>Over the digits the server describes the key, whose page leads nowhere, while <i>Go to Declaration</i> goes
     * to the unit. The unit is asked for, so that the digits are underlined and still show the page of the key.
     *
     * @param file the file
     * @param shown the file on the disk
     * @param offset offset in the file
     * @return the place of the unit's declaration, or {@code null} when no digit of a quantity is at the offset
     */
    @Nullable
    private static XiniPage.Place unitBehind(@NotNull final XiniPsiFile file, @NotNull final VirtualFile shown,
                                             final int offset) {
        final CharSequence text = file.getViewProvider().getContents();
        int letter = offset;
        while (letter < text.length() && (Character.isDigit(text.charAt(letter)) || text.charAt(letter) == '_')) {
            letter++;
        }
        if (letter == offset || letter == text.length() || !Character.isLetter(text.charAt(letter))) {
            return null;
        }
        final XiniDocTarget unit = XiniDocumentation.at(file.getProject(), shown, letter, false);
        return unit == null || unit.page() == null ? null : unit.page().foot();
    }

    /**
     * Returns whether a text can be a name.
     *
     * <p>The server also answers right behind a name, where the next element already starts, such as the parenthesis of
     * a call.
     *
     * @param text text of an element
     * @return whether it starts like a name or a name in quotes
     */
    private static boolean isWord(@NotNull final String text) {
        return !text.isEmpty() && (Character.isLetterOrDigit(text.charAt(0)) || "_\"'`".indexOf(text.charAt(0)) >= 0);
    }

    /**
     * The use of a name.
     *
     * @param getElement file with the name
     * @param getRangeInElement range of the name, which is underlined
     * @param declared declaration of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Use(@NotNull PsiElement getElement, @NotNull TextRange getRangeInElement, @NotNull Declared declared)
            implements PsiSymbolReference {

        /**
         * Returns what the name stands for.
         *
         * @return the declaration
         */
        @Override
        @NotNull
        public Collection<? extends Symbol> resolveReference() {
            return List.of(this.declared);
        }
    }

    /**
     * The declaration of a name.
     *
     * @param project project of the use
     * @param name the name
     * @param page documentation of the name
     * @param file file of the declaration
     * @param offset offset of the declaration in its file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Declared(@NotNull Project project, @NotNull String name, @NotNull XiniPage page,
                            @NotNull VirtualFile file, int offset)
            implements NavigatableSymbol, DocumentationSymbol, NavigationTarget {

        /**
         * Returns a pointer to this declaration, which holds no element of a file and so stays valid.
         *
         * @return a pointer to the same declaration
         */
        @Override
        @NotNull
        public Pointer<Declared> createPointer() {
            return Pointer.hardPointer(this);
        }

        /**
         * Returns the places to jump to.
         *
         * @param project project of the editor
         * @return the declaration
         */
        @Override
        @NotNull
        public Collection<? extends NavigationTarget> getNavigationTargets(@NotNull final Project project) {
            return List.of(this);
        }

        /**
         * Returns the documentation, whose declaration the hint shows.
         *
         * @return the documentation
         */
        @Override
        @NotNull
        public DocumentationTarget getDocumentationTarget() {
            return new XiniDocTarget(this.project, this.name, this.page,
                    new OpenFileDescriptor(this.project, this.file, this.offset));
        }

        /**
         * Returns how the platform shows the declaration.
         *
         * @return the name with the icon of XINI files
         */
        @Override
        @NotNull
        public TargetPresentation computePresentation() {
            return TargetPresentation.builder(this.name).icon(XiniFileType.INSTANCE.getIcon()).presentation();
        }

        /**
         * Returns the jump to the declaration.
         *
         * @return the jump, or {@code null} when the file is gone
         */
        @Override
        @Nullable
        public NavigationRequest navigationRequest() {
            return NavigationRequest.sourceNavigationRequest(this.project, this.file, this.offset);
        }
    }
}
