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

import com.intellij.lexer.DelegateLexer;
import com.intellij.lexer.RestartableLexer;
import com.intellij.lexer.TokenIterator;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Splits the text of an editor as {@link XiniEditorLexer} does and names a few tokens as the parser would.
 *
 * <p>XINI's lexer gives a modifier the kind of a key and a name between braces the kind of a value; the parser tells
 * them apart. This lexer decides from the rest of the line:
 *
 * <ul>
 *   <li>A modifier word is a modifier when another word, a string or a bracket follows it.
 *   <li>The word {@code mut} before {@code fn} is a keyword.
 *   <li>A value before an equals sign is the name of a key or a unit.
 *   <li>A number with letters behind it may be an amount of a unit or a plain text, which only the type decides.
 * </ul>
 *
 * <p>The names and amounts get the kind of a name, {@link XiniKind#IDENT}. The lexer looks at the same line only, so
 * the platform may start at the same tokens as before.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniColorLexer extends DelegateLexer implements RestartableLexer {

    /**
     * Type of each modifier by its word.
     */
    @NotNull
    private static final Map<String, IElementType> MODIFIERS = modifiers();

    /**
     * Value that may be an amount of a unit.
     */
    @NotNull
    private static final Pattern AMOUNT = Pattern.compile("[+-]?\\d[\\d_]*(\\.\\d[\\d_]*)?\\p{L}[\\p{L}\\d_]*");

    /**
     * Lexer that splits the text.
     */
    @NotNull
    private final XiniEditorLexer lexer;

    /**
     * Creates the lexer of one file.
     *
     * @param name name of the file, whose extension counts when the text has no version marker
     * @param library whether the file belongs to the XINI library
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public XiniColorLexer(@NotNull final String name, final boolean library) {
        this(new XiniEditorLexer(name, library));
    }

    /**
     * Creates the lexer.
     *
     * @param lexer lexer that splits the text
     */
    private XiniColorLexer(@NotNull final XiniEditorLexer lexer) {
        super(lexer);
        this.lexer = lexer;
    }

    /**
     * Collects the modifiers.
     *
     * @return the type of each modifier by its word
     */
    @NotNull
    private static Map<String, IElementType> modifiers() {
        final Map<String, IElementType> modifiers = new HashMap<>();
        for (final XiniKind kind : XiniKind.values()) {
            if (XiniKindSets.MODIFIERS.contains(kind.kind())) {
                modifiers.put(kind.kind().fixedText(), XiniElementTypes.of(kind.kind()));
            }
        }
        return Map.copyOf(modifiers);
    }

    /**
     * Returns the type of the current token.
     *
     * @return the type, or {@code null} at the end
     */
    @Override
    @Nullable
    public IElementType getTokenType() {
        final IElementType type = super.getTokenType();
        if (type == XiniElementTypes.of(XiniKind.KEY_TEXT.kind())) {
            final String word = this.getTokenText();
            final int next = this.next();
            if ("mut".equals(word) && StringUtil.startsWith(this.getBufferSequence(), next, "fn ")) {
                return XiniElementTypes.of(XiniKind.KW_MUT.kind());
            }
            final IElementType modifier = MODIFIERS.get(word);
            return modifier != null && startsWord(this.characterAt(next)) ? modifier : type;
        }
        if (type == XiniElementTypes.of(XiniKind.BARE_VALUE.kind())
                && (this.characterAt(this.next()) == '=' || AMOUNT.matcher(this.getTokenSequence()).matches())) {
            return XiniElementTypes.of(XiniKind.IDENT.kind());
        }
        return type;
    }

    /**
     * Returns the place after the current token and the blanks behind it.
     *
     * @return offset of the next character on the line, of the line end or of the end of the text
     */
    private int next() {
        final CharSequence text = this.getBufferSequence();
        int offset = this.getTokenEnd();
        while (offset < this.getBufferEnd() && (text.charAt(offset) == ' ' || text.charAt(offset) == '\t')) {
            offset++;
        }
        return offset;
    }

    /**
     * Returns a character of the text.
     *
     * @param offset its place
     * @return the character, or zero at the end of the text
     */
    private char characterAt(final int offset) {
        return offset < this.getBufferEnd() ? this.getBufferSequence().charAt(offset) : 0;
    }

    /**
     * Tells whether a character can begin what a modifier stands before.
     *
     * @param character the character
     * @return whether it begins a word, a string, the arguments of the modifier or a section
     */
    private static boolean startsWord(final char character) {
        return Character.isLetterOrDigit(character) || "_-\"'([".indexOf(character) >= 0;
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
        this.lexer.start(newBuffer, startOffset, endOffset, initialState, tokens);
    }

    /**
     * Returns the state of a text that has no token yet.
     *
     * @return the state of a line below the header
     */
    @Override
    public int getStartState() {
        return this.lexer.getStartState();
    }

    /**
     * Reports whether the platform may start at a token.
     *
     * @param state state of the token
     * @return whether the token begins a line it may start at
     */
    @Override
    public boolean isRestartableState(final int state) {
        return this.lexer.isRestartableState(state);
    }
}
