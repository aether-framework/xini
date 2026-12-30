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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.formatting.Alignment;
import com.intellij.formatting.Block;
import com.intellij.formatting.ChildAttributes;
import com.intellij.formatting.Indent;
import com.intellij.formatting.Spacing;
import com.intellij.formatting.Wrap;
import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A piece of a file that begins with a line whose indentation is known.
 *
 * @param range place in the text
 * @param column column at which the piece begins
 * @param lines the pieces it consists of, empty for one that stays as it is
 * @param inserted column of a line that begins between two of its pieces
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniLineBlock(@NotNull TextRange range, int column, @NotNull List<Block> lines, int inserted)
        implements Block {

    /**
     * Returns the place in the text.
     *
     * @return the place
     */
    @Override
    @NotNull
    public TextRange getTextRange() {
        return this.range;
    }

    /**
     * Returns the pieces.
     *
     * @return the pieces, empty when there are none
     */
    @Override
    @NotNull
    public List<Block> getSubBlocks() {
        return this.lines;
    }

    /**
     * Returns how a long line breaks.
     *
     * @return always {@code null}, because no line breaks here
     */
    @Override
    @Nullable
    public Wrap getWrap() {
        return null;
    }

    /**
     * Returns the indentation.
     *
     * @return the column as blanks
     */
    @Override
    @NotNull
    public Indent getIndent() {
        return Indent.getSpaceIndent(this.column);
    }

    /**
     * Returns what the piece is aligned with.
     *
     * @return always {@code null}
     */
    @Override
    @Nullable
    public Alignment getAlignment() {
        return null;
    }

    /**
     * Returns the blanks between two pieces.
     *
     * @param before the first one, or {@code null}
     * @param behind the second one
     * @return always {@code null}, which keeps what is there
     */
    @Override
    @Nullable
    public Spacing getSpacing(@Nullable final Block before, @NotNull final Block behind) {
        return null;
    }

    /**
     * Returns the indentation of a line that begins between two pieces.
     *
     * @param index number of the piece behind the line
     * @return the indentation
     */
    @Override
    @NotNull
    public ChildAttributes getChildAttributes(final int index) {
        return new ChildAttributes(Indent.getSpaceIndent(this.inserted), null);
    }

    /**
     * Reports whether the piece ends in the middle of something.
     *
     * @return always {@code false}
     */
    @Override
    public boolean isIncomplete() {
        return false;
    }

    /**
     * Reports whether the piece consists of no others.
     *
     * @return {@code true} when it stays as it is
     */
    @Override
    public boolean isLeaf() {
        return this.lines.isEmpty();
    }
}
