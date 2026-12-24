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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.lexer.LexerBase;
import com.intellij.lexer.RestartableLexer;
import com.intellij.lexer.TokenIterator;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Splits the text of an editor and can start again at the beginning of each line, also inside a script or a value of
 * several lines.
 *
 * <p>After a change the platform goes back to a token it may start at, gives the lexer the state of that token and
 * stops as soon as a token after the change has the state it had before. XINI's lexer remembers nothing but its stack
 * of modes, so a state stands for a stack and the language level. The stacks are numbered in the order they appear; a
 * number means something to the instance that gave it only.
 *
 * <p>The platform may start at the first token of a line, unless a token before it was read with the help of text
 * behind it. Whether a script or a list without its closing bracket ends, for example, depends on the lines below it,
 * up to the end of the file. A change there has to reach the line that asked, so no place between the two is one to
 * start at. The platform always goes back two tokens at least, so it starts further up when the token itself or the
 * character behind it changes; a look at those does no harm.
 *
 * <p>Documentation comments are always recognised, whatever version the text names, so changing the version leaves no
 * stale tokens below. A file without the extension {@code .xini} is XINI only as long as its first lines say so. For
 * such a file the platform starts in the first two lines at the beginning only, because a change there may turn the
 * whole text into the other language.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniTreeLexer
 */
public final class XiniEditorLexer extends LexerBase implements RestartableLexer {

    /**
     * State of a token the platform must not start at.
     */
    private static final int INSIDE = -1;

    /**
     * Number of states the platform can store beside the type of a token.
     */
    private static final int STATES = 1 << 15;

    /**
     * What the lexer remembers at the beginning of a line below the header.
     */
    @NotNull
    private static final ModeStack LINE = ModeStack.of(new XiniMode.Line(false));

    /**
     * Number of leading lines that can name the version: the first, or the second after a line that starts with
     * {@code #!}.
     */
    private static final int MARKER_LINES = 2;

    /**
     * What each state stands for. The first one is a line below the header.
     */
    @NotNull
    private final List<Point> points = new ArrayList<>();

    /**
     * State of each entry of {@link #points}.
     */
    @NotNull
    private final Map<Point, Integer> states = new HashMap<>();

    /**
     * Name of the file.
     */
    @NotNull
    private final String name;

    /**
     * Lexer that fits every text of the file, or {@code null} when the text decides.
     */
    @Nullable
    private final XiniLexer fixed;

    /**
     * Text to split.
     */
    @NotNull
    private CharSequence buffer = "";

    /**
     * End of the part to split.
     */
    private int bufferEnd;

    /**
     * Lexer of the text as it was at the last start.
     */
    @NotNull
    private XiniLexer lexer;

    /**
     * Whether {@link #lexer} is one of XINI rather than of INI.
     */
    private boolean xini;

    /**
     * First offset at which the platform may start, besides the beginning of the text.
     */
    private int firstRestart;

    /**
     * Tokens of the text, or {@code null} before the first start and after the last token.
     */
    @Nullable
    private TokenStream stream;

    /**
     * End of the text that decided about the tokens in front of the current one.
     */
    private int read;

    /**
     * End of the text that decided about the current token.
     */
    private int ahead;

    /**
     * Start of the current token.
     */
    private int start;

    /**
     * End of the current token.
     */
    private int end;

    /**
     * Type of the current token, or {@code null} at the end.
     */
    @Nullable
    private IElementType type;

    /**
     * Creates the lexer of one file.
     *
     * @param name name of the file, whose extension counts when the text has no version marker
     * @param library whether the file belongs to the XINI library
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public XiniEditorLexer(@NotNull final String name, final boolean library) {
        this.name = Objects.requireNonNull(name, "name");
        this.fixed = library ? XiniLexer.library() : level("", name) == XiniLevel.XINI ? XiniLexer.xiniDocs() : null;
        this.lexer = this.fixed != null ? this.fixed : XiniLexer.ini(XiniProfile.INI_1);
        this.xini = this.fixed != null;
        this.state(new Point(this.lexer, LINE));
    }

    /**
     * Returns the language level of a text.
     *
     * @param text complete text
     * @param name name of its file
     * @return the level that the marker in the text or else the extension of the name gives it
     */
    @NotNull
    private static XiniLevel level(@NotNull final String text, @NotNull final String name) {
        return XiniLanguage.detectLevel(SourceText.of(name, text), null, name).level();
    }

    /**
     * Starts at the beginning of a text or at a token the platform may start at.
     *
     * @param newBuffer complete text
     * @param startOffset offset of the first token
     * @param endOffset offset after the last character to split
     * @param initialState state of the first token, which is ignored at the beginning of the text
     */
    @Override
    public void start(@NotNull final CharSequence newBuffer, final int startOffset, final int endOffset,
                      final int initialState) {
        final String text = newBuffer.toString();
        if (this.fixed == null) {
            final int head = lineStart(text, MARKER_LINES);
            this.xini = level(text.substring(0, head), this.name) == XiniLevel.XINI;
            this.lexer = this.xini ? XiniLexer.xiniDocs() : XiniLexer.ini(XiniProfile.INI_1);
            this.firstRestart = head;
        }
        final ModeStack modes = startOffset == 0 ? this.lexer.initialModes()
                : this.points.get(Math.max(0, initialState)).modes();
        this.buffer = newBuffer;
        this.bufferEnd = endOffset;
        this.end = startOffset;
        this.read = startOffset;
        this.ahead = startOffset;
        this.stream = Tokenizer.stream(SourceUnit.standalone(SourceText.of(this.name, text)), XiniKind.VOCABULARY,
                this.lexer.lexer(), LexOptions.defaults()
                        .withRange(startOffset, endOffset)
                        .withInitialModes(modes)
                        .withLookahead(true));
        this.advance();
    }

    /**
     * Starts as {@link #start(CharSequence, int, int, int)} does; the tokens before the place are not needed.
     *
     * @param newBuffer complete text
     * @param startOffset offset of the first token
     * @param endOffset offset after the last character to split
     * @param initialState state of the first token
     * @param tokens the tokens the platform had before
     */
    @Override
    public void start(@NotNull final CharSequence newBuffer, final int startOffset, final int endOffset,
                      final int initialState, @NotNull final TokenIterator tokens) {
        this.start(newBuffer, startOffset, endOffset, initialState);
    }

    /**
     * Returns the state of a text that has no token yet.
     *
     * @return the state of a line below the header
     */
    @Override
    public int getStartState() {
        return 0;
    }

    /**
     * Reports whether the platform may start at a token.
     *
     * @param state state of the token
     * @return whether it may start at the token
     */
    @Override
    public boolean isRestartableState(final int state) {
        return state != INSIDE;
    }

    /**
     * Returns what the platform needs to start at the current token later.
     *
     * @return the number of the stack of modes at the token; minus one when the token does not begin a line,
     *         when text behind it decided about a token before it, or when it lies where a change may alter the
     *         language; zero when there is no token
     */
    @Override
    public int getState() {
        if (this.type == null || this.stream == null) {
            return 0;
        }
        final boolean restarts = this.start == 0 || this.start >= this.firstRestart && this.read <= this.end + 1
                && isLineEnd(this.buffer.charAt(this.start - 1));
        return restarts ? this.state(new Point(this.lexer, this.stream.modes())) : INSIDE;
    }

    /**
     * Numbers a stack of modes.
     *
     * @param point the stack and its language level
     * @return its number, or minus one when there are more stacks than the platform can tell apart
     */
    private int state(@NotNull final Point point) {
        final Integer known = this.states.get(point);
        if (known != null) {
            return known;
        }
        final int next = this.points.size();
        if (next >= STATES) {
            return INSIDE;
        }
        this.points.add(point);
        this.states.put(point, next);
        return next;
    }

    /**
     * Returns where a line begins.
     *
     * @param text complete text
     * @param line number of the line, counted from zero
     * @return offset of its first character, or the length of a text with fewer lines
     */
    private static int lineStart(@NotNull final String text, final int line) {
        int offset = 0;
        for (int before = 0; before < line; before++) {
            while (offset < text.length() && !isLineEnd(text.charAt(offset))) {
                offset++;
            }
            if (text.startsWith("\r\n", offset)) {
                offset++;
            }
            offset = Math.min(offset + 1, text.length());
        }
        return offset;
    }

    /**
     * Tells whether a character ends a line.
     *
     * @param character the character
     * @return whether it is a line feed or a carriage return
     */
    private static boolean isLineEnd(final char character) {
        return character == '\n' || character == '\r';
    }

    /**
     * Returns the type of the current token.
     *
     * @return the type, or {@code null} at the end
     */
    @Override
    @Nullable
    public IElementType getTokenType() {
        return this.type;
    }

    /**
     * Returns the start of the current token.
     *
     * @return the offset of its first character
     */
    @Override
    public int getTokenStart() {
        return this.start;
    }

    /**
     * Returns the end of the current token.
     *
     * @return the offset after its last character
     */
    @Override
    public int getTokenEnd() {
        return this.end;
    }

    /**
     * Moves to the next token that has a character.
     *
     * <p>The platform needs a token for every character. Where XINI's lexer gives up before the end, which only its
     * limit for the number of tokens can cause, the rest is one unknown token.
     */
    @Override
    public void advance() {
        this.start = this.end;
        this.read = Math.max(this.read, this.ahead);
        while (this.stream != null && this.stream.advance()) {
            this.ahead = this.stream.lookaheadEnd();
            if (this.stream.end() > this.start && !this.stream.kind().isEof()) {
                this.type = XiniElementTypes.of(this.stream.kind());
                this.end = this.stream.end();
                return;
            }
            this.read = Math.max(this.read, this.ahead);
        }
        this.stream = null;
        this.type = this.start < this.bufferEnd ? TokenType.BAD_CHARACTER : null;
        this.end = this.bufferEnd;
    }

    /**
     * Tells whether the text of the last start reads as XINI, in which a value without quotes may be typed.
     *
     * @return whether it is XINI rather than INI
     */
    boolean readsXini() {
        return this.xini;
    }

    /**
     * Returns the text to split.
     *
     * @return the complete text
     */
    @Override
    @NotNull
    public CharSequence getBufferSequence() {
        return this.buffer;
    }

    /**
     * Returns the end of the part to split.
     *
     * @return the offset after its last character
     */
    @Override
    public int getBufferEnd() {
        return this.bufferEnd;
    }

    /**
     * What a state stands for.
     *
     * @param lexer lexer of the language level
     * @param modes stack of modes at the beginning of a line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Point(@NotNull XiniLexer lexer, @NotNull ModeStack modes) {
    }
}
