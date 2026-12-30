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

import com.intellij.codeInsight.generation.CommenterDataHolder;
import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What the commenter found out about one selection before the platform changes its first line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniCommentState extends CommenterDataHolder {

    /**
     * Whether the selection stands in a script.
     */
    private final boolean script;

    /**
     * Number of the first line.
     */
    private final int firstLine;

    /**
     * Number of lines at the beginning that belong to a text block opened above them.
     */
    private final int textLines;

    /**
     * Whether each line begins with a comment.
     */
    private final boolean @NotNull [] commented;

    /**
     * The block comment around the caret or the whole selection, or {@code null}.
     */
    @Nullable
    private final TextRange blockComment;

    /**
     * Creates the state of some lines.
     *
     * @param script whether the first line that is no text stands in a script
     * @param firstLine number of the first line
     * @param textLines number of lines at the beginning that belong to a text block
     * @param commented whether each line begins with a comment
     */
    XiniCommentState(final boolean script, final int firstLine, final int textLines,
                     final boolean @NotNull [] commented) {
        this.script = script;
        this.firstLine = firstLine;
        this.textLines = textLines;
        this.commented = commented.clone();
        this.blockComment = null;
    }

    /**
     * Creates the state of a selection for a block comment.
     *
     * @param script whether the whole selection stands in one script
     * @param blockComment the block comment around the caret or the whole selection, or {@code null}
     */
    XiniCommentState(final boolean script, @Nullable final TextRange blockComment) {
        this.script = script;
        this.firstLine = 0;
        this.textLines = 0;
        this.commented = new boolean[0];
        this.blockComment = blockComment;
    }

    /**
     * Reports whether the selection stands in a script.
     *
     * @return {@code true} for a script and {@code false} for data
     */
    boolean inScript() {
        return this.script;
    }

    /**
     * Reports whether a line belongs to a text block that began above the selection.
     *
     * @param line number of a line of the selection
     * @return {@code true} when a comment there would become part of the text
     */
    boolean isText(final int line) {
        return line - this.firstLine < this.textLines;
    }

    /**
     * Reports whether a line begins with a comment.
     *
     * @param line number of a line of the selection
     * @return {@code true} when it does
     */
    boolean isCommented(final int line) {
        return this.commented[line - this.firstLine];
    }

    /**
     * Returns the block comment.
     *
     * @return the comment around the caret or the whole selection, or {@code null}
     */
    @Nullable
    TextRange blockComment() {
        return this.blockComment;
    }
}
