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

import com.intellij.lang.BracePair;
import com.intellij.lang.PairedBraceMatcher;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * The brackets that belong together.
 *
 * <p>In a plain value and in an INI file a bracket is text, so nothing closes it there. No pair counts as the frame of
 * a block: for those the platform formats the whole block after the closing bracket, and formatting is up to the
 * server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniBraceMatcher implements PairedBraceMatcher {

    /**
     * The pairs, built once: the platform asks for them at every token that it matches.
     */
    private static final BracePair @NotNull [] PAIRS = XiniTypingContext.bracketPairs().entrySet().stream()
            .map((@NotNull final Map.Entry<XiniKind, XiniKind> pair) ->
                    new BracePair(type(pair.getKey()), type(pair.getValue()), false))
            .toArray(BracePair[]::new);

    /**
     * Creates the matcher; the platform calls this.
     */
    public XiniBraceMatcher() {
    }

    /**
     * Returns the pairs.
     *
     * @return one entry for each opening bracket, the same array on each call, which the platform does not change
     */
    @Override
    public @NotNull BracePair @NotNull [] getPairs() {
        return PAIRS;
    }

    /**
     * Returns the type of a bracket.
     *
     * @param kind kind of the bracket
     * @return its type in the tokens of the editor
     */
    @NotNull
    private static IElementType type(@NotNull final XiniKind kind) {
        return XiniElementTypes.of(XiniKind.KINDS.kind(kind));
    }

    /**
     * Reports whether an opening bracket is closed at once when something stands behind it.
     *
     * @param bracket type of the opening bracket
     * @param next type of the token behind it, or {@code null} at the end of the text
     * @return {@code true} before a blank, a comment, a separator and a closing bracket; never in a string, where
     *         {@link XiniBracketHandler} decides
     */
    @Override
    public boolean isPairedBracesAllowedBeforeType(@NotNull final IElementType bracket,
                                                   @Nullable final IElementType next) {
        if (XiniTypingContext.kindOf(bracket) == XiniKind.INTERPOLATION_OPEN) {
            return false;
        }
        if (next == null || XiniElementTypes.WHITE_SPACE.contains(next) || XiniElementTypes.COMMENTS.contains(next)) {
            return true;
        }
        final XiniKind kind = XiniTypingContext.kindOf(next);
        return kind == XiniKind.COMMA || kind == XiniKind.SEMI || XiniTypingContext.isCloser(kind);
    }

    /**
     * Returns where the construct of a bracket begins.
     *
     * @param file file with the bracket
     * @param bracket offset of the opening bracket
     * @return the offset of the bracket itself
     */
    @Override
    public int getCodeConstructStart(@NotNull final PsiFile file, final int bracket) {
        return bracket;
    }
}
