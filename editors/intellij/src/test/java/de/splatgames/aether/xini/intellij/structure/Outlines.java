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

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Writes outlines and breadcrumbs as text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class Outlines {

    /**
     * Breadcrumbs of XINI.
     */
    @NotNull
    private static final XiniBreadcrumbs CRUMBS = new XiniBreadcrumbs();

    /**
     * Prevents instances of a class with static members only.
     */
    private Outlines() {
    }

    /**
     * Lists the outline of a file.
     *
     * @param element file or declaration
     * @return one line per declaration, indented by one blank per level, with the directive of a branch in parentheses
     */
    @NotNull
    static List<String> of(@NotNull final PsiElement element) {
        final List<String> lines = new ArrayList<>();
        for (final PsiElement child : XiniOutlineTree.children(element)) {
            final String condition = XiniOutlineNames.condition(child);
            lines.add(XiniOutlineNames.of(child) + (condition == null ? "" : " (" + condition + ")"));
            of(child).forEach((@NotNull final String line) -> lines.add(" " + line));
        }
        return lines;
    }

    /**
     * Lists the breadcrumbs at a mark, as the platform collects them.
     *
     * @param platform platform with the parser of XINI
     * @param marked text with one {@code |} where the caret is
     * @return the crumbs from the outermost to the innermost
     */
    @NotNull
    static List<String> crumbs(@NotNull final PlatformProject platform, @NotNull final String marked) {
        final int caret = marked.indexOf('|');
        final PsiFile file = platform.file("a.xini", marked.substring(0, caret) + marked.substring(caret + 1));
        final List<String> crumbs = new ArrayList<>();
        PsiElement at = file.findElementAt(caret);
        while (at != null) {
            if (CRUMBS.acceptElement(at)) {
                crumbs.addFirst(CRUMBS.getElementInfo(at));
            }
            at = CRUMBS.getParent(at);
        }
        return crumbs;
    }
}
