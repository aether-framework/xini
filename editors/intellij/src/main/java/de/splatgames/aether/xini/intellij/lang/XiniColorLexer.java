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
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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
 *   <li>A value of XINI in the form of an amount of a unit, as {@code 20t}, may be an amount or a plain text, which
 *       only its type decides. It stays plain unless the line names a built-in type that holds no amount. INI has no
 *       amounts.
 *   <li>The name of a built-in type behind a colon or an arrow is that type. A word that a variable may have too, as
 *       {@code path}, is one behind a colon only when a value or a question mark follows.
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
     * Type annotation that ends in front of a value and names a built-in type other than {@code duration} and
     * {@code size}. No file can give such a name a type of its own, so its value is never an amount.
     */
    @NotNull
    private static final Pattern WITHOUT_AMOUNTS = Pattern.compile(":[ \\t]*(string|char|bool|boolean|i8|i16|i32|int"
            + "|i64|long|u8|u16|u32|u64|f32|float|f64|double|bigint|decimal|period|date|time|datetime|offsetdatetime"
            + "|path|uri)[ \\t]*\\??[ \\t]*=[ \\t]*$");

    /**
     * Names of built-in types that nobody gives to a variable.
     */
    @NotNull
    private static final Set<String> TYPES = Set.of("string", "bool", "boolean", "i8", "i16", "i32", "int", "i64",
            "long", "u8", "u16", "u32", "u64", "f32", "float", "f64", "double", "bigint", "decimal", "datetime",
            "offsetdatetime");

    /**
     * Names of built-in types that may be a variable as well.
     */
    @NotNull
    private static final Set<String> TYPES_OR_VARIABLES =
            Set.of("char", "path", "date", "time", "uri", "period", "size", "duration");

    /**
     * Beginning of an integer in another base, which has the form of an amount and is none.
     */
    @NotNull
    private static final Pattern RADIX = Pattern.compile("[+-]?0[xob]");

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
            // A sign in front of the word, as in "@deprecated", makes the parser read a key.
            if (this.getTokenStart() > 0 && this.characterAt(this.getTokenStart() - 1) == '@') {
                return type;
            }
            if ("mut".equals(word) && StringUtil.startsWith(this.getBufferSequence(), next, "fn")
                    && (this.characterAt(next + 2) == ' ' || this.characterAt(next + 2) == '\t')) {
                return XiniElementTypes.of(XiniKind.KW_MUT.kind());
            }
            final IElementType modifier = MODIFIERS.get(word);
            return modifier != null && startsWord(this.characterAt(next)) ? modifier : type;
        }
        if (type == XiniElementTypes.of(XiniKind.BARE_VALUE.kind())
                && (this.characterAt(this.next()) == '=' || this.mayBeAmount())) {
            return XiniElementTypes.of(XiniKind.IDENT.kind());
        }
        return type == XiniElementTypes.of(XiniKind.IDENT.kind()) && this.isBuiltInType()
                ? XiniElementTypes.BUILTIN_TYPE : type;
    }

    /**
     * Tells whether the current name is a built-in type.
     *
     * @return whether the text is XINI and the name is one of a built-in type at a place for a type
     */
    private boolean isBuiltInType() {
        final String name = this.getTokenText();
        final boolean variable = TYPES_OR_VARIABLES.contains(name);
        if (!variable && !TYPES.contains(name) || !this.lexer.readsXini()) {
            return false;
        }
        int before = this.getTokenStart() - 1;
        while (before > 0 && (this.characterAt(before) == ' ' || this.characterAt(before) == '\t')) {
            before--;
        }
        if (before < 1) {
            return false;
        }
        if (this.characterAt(before) == '>') {
            return this.characterAt(before - 1) == '-';
        }
        final char next = this.characterAt(this.next());
        return this.characterAt(before) == ':' && this.characterAt(before - 1) != ':'
                && (!variable || next == '=' || next == '?');
    }

    /**
     * Tells whether only the type of the current value can tell whether it is an amount.
     *
     * @return whether the text is XINI, the value has the form of an amount and its line names no type without amounts
     */
    private boolean mayBeAmount() {
        final CharSequence value = this.getTokenSequence();
        if (!this.lexer.readsXini() || UnitLiteralShape.split(value) == null || RADIX.matcher(value).lookingAt()) {
            return false;
        }
        int line = this.getTokenStart();
        while (line > 0 && this.characterAt(line - 1) != '\n' && this.characterAt(line - 1) != '\r') {
            line--;
        }
        return !WITHOUT_AMOUNTS.matcher(this.getBufferSequence().subSequence(line, this.getTokenStart())).find();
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
        return Character.isLetterOrDigit(character) || "_\"'([".indexOf(character) >= 0;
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
