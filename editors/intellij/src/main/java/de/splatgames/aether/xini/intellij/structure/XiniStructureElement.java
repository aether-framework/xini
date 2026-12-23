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

package de.splatgames.aether.xini.intellij.structure;

import com.intellij.ide.structureView.StructureViewTreeElement;
import com.intellij.ide.util.treeView.smartTree.SortableTreeElement;
import com.intellij.ide.util.treeView.smartTree.TreeElement;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.List;

/**
 * One entry of the structure view: the file or a declaration.
 *
 * <p>The entries below it are read when the view asks for them, so a closed entry costs nothing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniStructureElement implements StructureViewTreeElement, SortableTreeElement, ItemPresentation {

    /**
     * File or declaration this entry stands for.
     */
    @NotNull
    private final PsiElement element;

    /**
     * Creates an entry.
     *
     * @param element file or declaration
     */
    XiniStructureElement(@NotNull final PsiElement element) {
        this.element = element;
    }

    /**
     * Returns what the entry stands for. The view compares it to find the entry again after an edit.
     *
     * @return the file or the declaration
     */
    @Override
    @NotNull
    public Object getValue() {
        return this.element;
    }

    /**
     * Returns the text and the icon of the entry.
     *
     * @return this entry
     */
    @Override
    @NotNull
    public ItemPresentation getPresentation() {
        return this;
    }

    /**
     * Returns the entries below this one.
     *
     * @return the entries in the order of the file
     */
    @Override
    public @NotNull TreeElement @NotNull [] getChildren() {
        if (!this.element.isValid()) {
            return EMPTY_ARRAY;
        }
        final List<PsiElement> children = XiniOutlineTree.children(this.element);
        final TreeElement[] entries = new TreeElement[children.size()];
        for (int position = 0; position < entries.length; position++) {
            entries[position] = new XiniStructureElement(children.get(position));
        }
        return entries;
    }

    /**
     * Returns the text the view sorts by when a user asks for alphabetical order.
     *
     * @return the name, empty when the element has none any more
     */
    @Override
    @NotNull
    public String getAlphaSortKey() {
        final String name = this.getPresentableText();
        return name == null ? "" : name;
    }

    /**
     * Returns the name of the entry.
     *
     * @return the name of the declaration or of the file, or {@code null} when the element is gone
     */
    @Override
    @Nullable
    public String getPresentableText() {
        if (!this.element.isValid()) {
            return null;
        }
        return this.element instanceof final PsiFile file ? file.getName() : XiniOutlineNames.of(this.element);
    }

    /**
     * Returns the grey text behind the name.
     *
     * @return the directive of the branch the declaration stands in, or {@code null} outside a branch
     */
    @Override
    @Nullable
    public String getLocationString() {
        return this.element.isValid() ? XiniOutlineNames.condition(this.element) : null;
    }

    /**
     * Returns the icon of the entry.
     *
     * @param open whether the entry is open, which changes nothing
     * @return the icon, or {@code null} when the element is gone
     */
    @Override
    @Nullable
    public Icon getIcon(final boolean open) {
        if (!this.element.isValid()) {
            return null;
        }
        return this.element instanceof final PsiFile file ? file.getIcon(0) : XiniOutlineNames.icon(this.element);
    }

    /**
     * Moves the caret to the name of the declaration.
     *
     * @param focus whether the editor gets the focus
     */
    @Override
    public void navigate(final boolean focus) {
        final VirtualFile file = this.file();
        if (file != null) {
            new OpenFileDescriptor(this.element.getProject(), file, XiniOutlineNames.offset(this.element))
                    .navigate(focus);
        }
    }

    /**
     * Reports whether the caret can move to the declaration.
     *
     * @return {@code true} while the element belongs to a file
     */
    @Override
    public boolean canNavigate() {
        return this.file() != null;
    }

    /**
     * Reports whether the declaration can be shown in an editor.
     *
     * @return the same as {@link #canNavigate()}
     */
    @Override
    public boolean canNavigateToSource() {
        return this.canNavigate();
    }

    /**
     * Returns the file of the element.
     *
     * @return the file, or {@code null} when the element is gone or its text belongs to no file
     */
    @Nullable
    private VirtualFile file() {
        return this.element.isValid() ? this.element.getContainingFile().getVirtualFile() : null;
    }
}
