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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Line of a typed entry with everything hidden but its head.
 *
 * <p>Known modifiers, the key, the {@code :}, one type name and the {@code =} are shown. Every other run of text is one
 * {@link #MASK}, and behind the first one every run of blanks is one space, so the line does not tell how long a hidden
 * text is. Its columns are those of the file up to the first hidden text.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param text line without its terminator
 * @param start offset of the type name in {@code text}
 * @param end offset behind the type name
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public record MaskedLine(@NotNull String text, int start, int end) {

    /**
     * Stands for hidden text of any length.
     */
    @NotNull
    private static final String MASK = "***";

    /**
     * Rejects a missing text.
     *
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MaskedLine {
        Objects.requireNonNull(text, "text");
    }

    /**
     * Masks one line.
     *
     * @param source text of the file
     * @param root tree of the file
     * @param start offset of the line
     * @param end offset behind the line, without its terminator
     * @param entry entry of the line
     * @param name span of the type name that is shown
     * @return the masked line, or {@code null} when the name is no part of the line
     */
    @Nullable
    static MaskedLine of(@NotNull final String source, @NotNull final SyntaxNode root, final int start, final int end,
                         @NotNull final SyntaxNode entry, @NotNull final Span name) {
        final Text line = new Text();
        int index = start;
        int shown = -1;
        SyntaxToken token = root.tokenAtOffset(start).preferRight();
        while (token != null && token.range().start() < end) {
            line.gap(source, index, Math.max(index, token.range().start()));
            index = Math.min(end, token.range().end());
            final boolean named = name.start() <= token.range().start() && token.range().end() <= name.end();
            final boolean open = EntryHead.isModifier(token)
                    || entry.equals(EntryHead.entry(token)) && (named || !EntryHead.isTypeName(token));
            if (open) {
                line.show(token.text());
                if (named && shown < 0) {
                    shown = line.length() - token.text().length();
                }
            } else if (index > token.range().start()) {
                line.hide();
            }
            token = token.nextToken();
        }
        line.gap(source, index, end);
        final int length = name.end() - name.start();
        return shown < 0 || !line.toString().startsWith(source.substring(name.start(), name.end()), shown) ? null
                : new MaskedLine(line.toString(), shown, shown + length);
    }

    /**
     * Collects a masked line.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Text {

        /**
         * Line so far.
         */
        @NotNull
        private final StringBuilder line = new StringBuilder();

        /**
         * Blanks in front of the next piece.
         */
        @NotNull
        private String blanks = "";

        /**
         * Whether a text is hidden so far.
         */
        private boolean masked;

        /**
         * Whether the line ends with a mask.
         */
        private boolean hidden;

        /**
         * Creates an empty line.
         */
        private Text() {
        }

        /**
         * Adds what stands between two tokens.
         *
         * @param source text of the file
         * @param start start of the gap
         * @param end end of the gap
         */
        private void gap(@NotNull final String source, final int start, final int end) {
            for (int index = start; index < end; index++) {
                if (source.charAt(index) == ' ' || source.charAt(index) == '\t') {
                    this.blanks = this.masked ? " " : this.blanks + source.charAt(index);
                } else {
                    this.hide();
                }
            }
        }

        /**
         * Adds a text as it is.
         *
         * @param text text of a token
         */
        private void show(@NotNull final String text) {
            this.separate();
            this.line.append(text);
            this.hidden = false;
        }

        /**
         * Adds a mask unless the line ends with one.
         */
        private void hide() {
            if (this.hidden) {
                this.blanks = "";
                return;
            }
            this.separate();
            this.line.append(MASK);
            this.hidden = true;
            this.masked = true;
        }

        /**
         * Adds the blanks in front of the next piece.
         */
        private void separate() {
            this.line.append(this.blanks);
            this.blanks = "";
        }

        /**
         * Returns the length so far.
         *
         * @return number of characters
         */
        private int length() {
            return this.line.length();
        }

        /**
         * Returns the line so far.
         *
         * @return the text
         */
        @NotNull
        @Override
        public String toString() {
            return this.line.toString();
        }
    }
}
