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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.find.usages.api.SearchTarget;
import com.intellij.find.usages.api.UsageHandler;
import com.intellij.model.Pointer;
import com.intellij.model.Symbol;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.util.TextRange;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/**
 * A name at the place that declares it.
 *
 * @param file file with the declaration
 * @param range range of the whole name in the file
 * @param caret offset in the name that the user points at, which chooses the part of a path
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniDeclaredName(@NotNull PsiFile file, @NotNull TextRange range, int caret) implements Symbol, SearchTarget {

    /**
     * Returns a pointer that follows the name through changes of the file.
     *
     * @return the pointer
     */
    @Override
    @NotNull
    public Pointer<XiniDeclaredName> createPointer() {
        final int asked = this.caret;
        // The platform also asks for the pointer without read access, when it prepares a search.
        return ReadAction.compute(() -> Pointer.fileRangePointer(this.file, this.range,
                (@NotNull final PsiFile now, @NotNull final TextRange place) ->
                        new XiniDeclaredName(now, place, Math.min(asked, place.getLength()))));
    }

    /**
     * Returns how the platform shows the name.
     *
     * @return the name with the icon of its file
     */
    @Override
    @NotNull
    public TargetPresentation presentation() {
        return TargetPresentation.builder(this.text()).icon(this.file.getFileType().getIcon()).presentation();
    }

    /**
     * Returns what the list of uses calls the name.
     *
     * @return a handler without options
     */
    @Override
    @NotNull
    public UsageHandler getUsageHandler() {
        return UsageHandler.createEmptyUsageHandler(this.text());
    }

    /**
     * Reads the name.
     *
     * @return the text in the file, empty when the file has become shorter
     */
    @NotNull
    private String text() {
        final CharSequence text = this.file.getViewProvider().getContents();
        return this.range.getEndOffset() > text.length() ? "" : this.range.subSequence(text).toString();
    }
}
