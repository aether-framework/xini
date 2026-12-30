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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.codeInsight.lookup.CharFilter;
import com.intellij.codeInsight.lookup.Lookup;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides which characters accept an item of an open list.
 *
 * <p>The platform accepts an item with a blank, an equals sign and some other characters once the list was called by
 * hand. In XINI a new key may begin like a known one, so {@code ho = 1} must not become {@code host = 1}. There only
 * Enter and Tab accept. In a script a dot, a bracket, a colon, a comma and a semicolon still do.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniAcceptingCharacters extends CharFilter {

    /**
     * Characters that never accept an item.
     */
    @NotNull
    private static final String NEVER = " =";

    /**
     * Characters that accept an item only in a script.
     */
    @NotNull
    private static final String IN_SCRIPTS = ".:(,;";

    /**
     * Creates the filter.
     */
    public XiniAcceptingCharacters() {
    }

    /**
     * Decides about a character that is typed while a list is open.
     *
     * @param typed the character
     * @param prefixLength length of the text that filters the list
     * @param lookup the list
     * @return the end of the list, or {@code null} where the platform decides
     */
    @Override
    @Nullable
    public Result acceptChar(final char typed, final int prefixLength, @NotNull final Lookup lookup) {
        if (!lookup.isCompletion() || lookup.getPsiFile() == null
                || lookup.getPsiFile().getLanguage() != XiniPsiLanguage.INSTANCE) {
            return null;
        }
        final boolean closes = NEVER.indexOf(typed) >= 0 || IN_SCRIPTS.indexOf(typed) >= 0
                && !XiniWordEnd.isInScript(lookup.getTopLevelEditor(), lookup.getLookupStart());
        return closes ? Result.HIDE_LOOKUP : null;
    }
}
