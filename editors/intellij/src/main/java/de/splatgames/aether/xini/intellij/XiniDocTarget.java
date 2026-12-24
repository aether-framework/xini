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
import com.intellij.openapi.project.Project;
import com.intellij.platform.backend.documentation.DocumentationResult;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.pom.Navigatable;
import com.intellij.ui.scale.ScaleContext;
import com.intellij.util.IconUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.awt.Image;
import java.util.Map;
import java.util.Objects;

/**
 * The documentation of one name, as the IDE shows it.
 *
 * @param project project of the editor
 * @param name documented name
 * @param page the documentation, or {@code null} for a target that only marks whose links {@link XiniDocLinks} follows
 * @param navigatable place of the declaration, or {@code null} when the target offers no jump
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniDocTarget(@NotNull Project project, @NotNull String name, @Nullable XiniPage page,
                     @Nullable Navigatable navigatable) implements DocumentationTarget {

    /**
     * Checks the project and the name.
     *
     * @param project project of the editor
     * @param name documented name
     * @param page the documentation, or {@code null}
     * @param navigatable place of the declaration, or {@code null}
     * @throws NullPointerException if {@code project} or {@code name} is {@code null}
     */
    XiniDocTarget {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Returns a pointer to this target, which holds no element of a file and so stays valid.
     *
     * @return a pointer to the same target
     */
    @Override
    @NotNull
    public Pointer<? extends DocumentationTarget> createPointer() {
        return Pointer.hardPointer(this);
    }

    /**
     * Returns the documented name as the title of the popup.
     *
     * @return the presentation
     */
    @Override
    @NotNull
    public TargetPresentation computePresentation() {
        return TargetPresentation.builder(this.name).icon(XiniFileType.INSTANCE.getIcon()).presentation();
    }

    /**
     * Returns the place to jump to.
     *
     * @return the place of the declaration, or {@code null} for none
     */
    @Override
    @Nullable
    public Navigatable getNavigatable() {
        return this.navigatable;
    }

    /**
     * Returns the declaration alone, for the small hint while the key for <i>Go to Declaration</i> is held.
     *
     * @return the declaration, or {@code null} without a documentation
     */
    @Override
    @Nullable
    public String computeDocumentationHint() {
        return this.page == null ? null : XiniPageHtml.hint(this.project, this.page);
    }

    /**
     * Lays the documentation out.
     *
     * @return the page, or {@code null} without a documentation
     */
    @Override
    @Nullable
    public DocumentationResult computeDocumentation() {
        if (this.page == null) {
            return null;
        }
        final Icon icon = XiniFileType.INSTANCE.getIcon();
        // An IDE without a window has icons without a size, which no image can have.
        final Map<String, Image> images = icon.getIconWidth() <= 0 || icon.getIconHeight() <= 0 ? Map.of()
                : Map.of(XiniPageHtml.FILE_ICON, IconUtil.toImage(icon, ScaleContext.create()));
        return DocumentationResult.documentation(XiniPageHtml.html(this.project, this.page)).images(images);
    }
}
