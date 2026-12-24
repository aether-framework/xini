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

import com.intellij.find.usages.api.PsiUsage;
import com.intellij.model.Pointer;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.usages.impl.rules.UsageType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One use of a declared name.
 *
 * @param file the file
 * @param range the place in it
 * @param inactive whether it stands in a branch of the preprocessor that is not active
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniUse(@NotNull PsiFile file, @NotNull TextRange range, boolean inactive) implements PsiUsage {

    /**
     * Group of the uses that have no effect at the moment.
     */
    @NotNull
    private static final UsageType INACTIVE = new UsageType(() -> "Use in an inactive branch");

    /**
     * Returns a pointer that follows the place through changes of the text.
     *
     * @return the pointer
     */
    @Override
    @NotNull
    public Pointer<XiniUse> createPointer() {
        // The pointer must not hold this use, because that would keep the file.
        final boolean off = this.inactive;
        return Pointer.fileRangePointer(this.file, this.range,
                (@NotNull final PsiFile moved, @NotNull final TextRange place) -> new XiniUse(moved, place, off));
    }

    /**
     * Returns the file.
     *
     * @return the file
     */
    @Override
    @NotNull
    public PsiFile getFile() {
        return this.file;
    }

    /**
     * Returns the place in the file.
     *
     * @return the range of the name
     */
    @Override
    @NotNull
    public TextRange getRange() {
        return this.range;
    }

    /**
     * Tells that this is a use.
     *
     * @return {@code false}
     */
    @Override
    public boolean getDeclaration() {
        return false;
    }

    /**
     * Returns the group in the list of uses.
     *
     * @return the group of the inactive uses, or {@code null} for the usual one
     */
    @Override
    @Nullable
    public UsageType getUsageType() {
        return this.inactive ? INACTIVE : null;
    }
}
