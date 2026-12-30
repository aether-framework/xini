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

package de.splatgames.aether.xini.intellij.moving;

import com.intellij.openapi.util.Condition;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps the platform's selection of words and whole lines out of XINI files.
 *
 * <p>The platform offers the whole lines of every element with their line break. Such a range ends behind the last
 * statement of a block or the brace of a function, so the steps of the tree that end before the line break would be
 * left out. {@link XiniSelectionHandler} offers the words instead. An instance has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniWordFilter implements Condition<PsiElement> {

    /**
     * Creates the filter, which the platform does.
     */
    public XiniWordFilter() {
    }

    /**
     * Reports whether the platform may offer words and lines for an element.
     *
     * @param element element around the caret
     * @return {@code false} for each element of a XINI file
     */
    @Override
    public boolean value(@NotNull final PsiElement element) {
        return !XiniSelectionHandler.isXini(element);
    }
}
