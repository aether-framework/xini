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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.lsp.internal.Indentation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Reads the line of a caret up to the caret and says what may stand there.
 *
 * <p>The tree answers what surrounds the line: a script, a comment, or a value that began on a line above. The line
 * itself is read from its text, because a line that is being typed rarely parses.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CaretScanner {

    /**
     * Steps between two polls of the cancellation.
     */
    private static final int POLL = 1_024;

    /**
     * Parts of the tree whose content is a script.
     */
    @NotNull
    private static final Set<XiniKind> SCRIPTS = EnumSet.of(XiniKind.SCRIPT_BLOCK, XiniKind.SCRIPT_BODY,
            XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.COMPUTED_VALUE);

    /**
     * Parts of a script that have a head of their own before their code.
     */
    @NotNull
    private static final Set<XiniKind> ITEMS = EnumSet.of(XiniKind.SCRIPT_BLOCK, XiniKind.FN_ITEM,
            XiniKind.CHECK_ITEM, XiniKind.COMPUTED_VALUE);

    /**
     * Lists and maps, which stay open over several lines.
     */
    @NotNull
    private static final Set<XiniKind> BRACKETED = EnumSet.of(XiniKind.LIST_VALUE, XiniKind.MAP_VALUE,
            XiniKind.UNIT_LIST);

    /**
     * Strings, which hold no code.
     */
    @NotNull
    private static final Set<XiniKind> STRINGS = EnumSet.of(XiniKind.STRING, XiniKind.TEXT_BLOCK,
            XiniKind.RAW_STRING, XiniKind.RAW_TEXT_BLOCK);

    /**
     * Parts of a string with interpolations behind which no code stands: all but the opening of an interpolation.
     */
    @NotNull
    private static final Set<XiniKind> TEMPLATE_PARTS = EnumSet.of(XiniKind.TEMPLATE_START, XiniKind.TEMPLATE_TEXT,
            XiniKind.TEMPLATE_END, XiniKind.INTERPOLATION_CLOSE);

    /**
     * Words behind which a new name is declared.
     */
    @NotNull
    private static final Set<String> DECLARING = Set.of("let", "mut", "fn", "struct", "enum", "const", "type", "for");

    /**
     * Parts of the tree that may span lines and hold no lines of their own kind.
     */
    @NotNull
    private static final Set<XiniKind> STATEMENTS = EnumSet.of(XiniKind.ENTRY, XiniKind.SECTION_HEADER,
            XiniKind.UNIT_DECLARATION);

    /**
     * Comments, as trivia and as tokens.
     */
    @NotNull
    private static final Set<XiniKind> COMMENTS = EnumSet.of(XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT,
            XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT, XiniKind.DOC_COMMENT, XiniKind.DOC_LINE,
            XiniKind.INNER_DOC_LINE);

    /**
     * Characters that end a word of a key line.
     */
    @NotNull
    private static final String KEY_ENDS = " \t=:.'\"[](){},;#";

    /**
     * Whether the document is a XINI file.
     */
    private final boolean xini;

    /**
     * Whether the document declares language version 1.1 or newer.
     */
    private final boolean versionOneOne;

    /**
     * Text of the document.
     */
    @NotNull
    private final String text;

    /**
     * Root of the document's tree.
     */
    @NotNull
    private final SyntaxNode root;

    /**
     * Cancellation of the request.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * The caret.
     */
    private final int offset;

    /**
     * Start of the caret's line, behind a byte-order mark.
     */
    private final int start;

    /**
     * End of the caret's line without its terminator.
     */
    private final int end;

    /**
     * Start of the line that stands where the version marker goes and is spelled like one, or {@code -1}.
     */
    private final int markerStart;

    /**
     * Last token that starts before the caret, or {@code null}.
     */
    @Nullable
    private final SyntaxToken left;

    /**
     * Prepares the scan of one caret.
     *
     * @param context the context of the request
     * @param offset the caret
     */
    CaretScanner(@NotNull final FeatureContext context, final int offset) {
        final SourceText source = context.text();
        final LevelDetection detection = XiniLanguage.detectLevel(source, null, source.name());
        this.xini = detection.level() == XiniLevel.XINI;
        this.markerStart = detection.markerStart();
        this.versionOneOne = this.xini && XiniParseOptions.defaults().forVersion(detection).versionMinor() >= 1;
        this.text = source.asString();
        this.root = context.syntax().tree().root();
        this.cancellation = context.cancellation();
        this.offset = offset;
        final LineMap lines = source.lines();
        final int line = lines.lineOf(offset);
        final int first = lines.lineStart(line);
        this.start = first == 0 && this.text.startsWith("\uFEFF") ? Math.min(1, offset) : first;
        this.end = lines.lineContentEnd(line);
        this.left = this.xini ? this.leftToken() : null;
    }

    /**
     * Classifies the caret.
     *
     * @return what may stand there
     */
    @NotNull
    CaretContext scan() {
        this.cancellation.checkCancelled();
        // a marker that is being typed does not select XINI level yet, and its version is what is asked for
        if (this.offset <= this.end && this.markerStart >= this.start && this.markerStart < this.offset) {
            final int nameEnd = this.directiveEnd(this.markerStart);
            final TextRange version = nameEnd < this.offset ? this.firstWord(nameEnd) : null;
            if (version != null) {
                return new CaretContext.DirectiveArgument(version, CaretContext.Argument.XINI_VERSION);
            }
        }
        if (!this.xini || this.offset > this.end) {
            return this.none();
        }
        final SyntaxNode script = this.script();
        if (script != null) {
            return this.scriptPlace(script);
        }
        final int first = this.skipBlank(this.start);
        final boolean directive = first < this.offset && this.text.charAt(first) == '#';
        if (directive) {
            final CaretContext name = this.directiveName(first);
            if (name != null) {
                return name;
            }
        }
        if (this.inStatementAbove()) {
            return this.none();
        }
        if (directive) {
            return this.argument(first);
        }
        if (this.inComment()) {
            return this.none();
        }
        final CaretContext base = this.unitBase(first);
        if (base != null) {
            return base;
        }
        if (first >= this.offset) {
            return this.keyStart(this.offset, this.offset, EnumSet.noneOf(XiniModifier.class), XiniPath.root());
        }
        return this.text.charAt(first) == '[' ? this.section(first) : this.keyLine(first);
    }

    /**
     * Finds the last token that starts before the caret.
     *
     * @return the token, or {@code null} at the start of the document
     */
    @Nullable
    private SyntaxToken leftToken() {
        final TokenAtOffset at = this.root.tokenAtOffset(this.offset);
        SyntaxToken token = at.right() == null ? at.left() : at.right();
        int steps = 0;
        while (token != null && (token.range().start() >= this.offset || XiniKind.of(token.kind()) == XiniKind.EOF)) {
            if (++steps % POLL == 0) {
                this.cancellation.checkCancelled();
            }
            token = token.previousToken();
        }
        return token;
    }

    /**
     * Finds the script around the caret.
     *
     * <p>A script without its closing brace holds the rest of its last line and, at the end of the document, what
     * follows it.
     *
     * @return the innermost part of the tree that holds a script and the caret, or {@code null}
     */
    @Nullable
    private SyntaxNode script() {
        if (this.left == null) {
            return null;
        }
        for (final SyntaxNode node : this.left.ancestors()) {
            if (!SCRIPTS.contains(XiniKind.of(node.kind()))
                    || node.range().start() >= this.offset) {
                continue;
            }
            if (this.offset < node.range().end()) {
                return node;
            }
            final SyntaxToken last = node.lastToken();
            final XiniKind closing = last == null ? null : XiniKind.of(last.kind());
            if (closing == null || closing == XiniKind.R_BRACE || closing == XiniKind.SCRIPT_CLOSE) {
                continue;
            }
            final SyntaxToken next = last.nextToken();
            if (node.range().end() >= this.start || next == null || XiniKind.of(next.kind()) == XiniKind.EOF) {
                return node;
            }
        }
        return null;
    }

    /**
     * Classifies a caret in a script.
     *
     * @param script the innermost part of the tree that holds the script and the caret
     * @return a modifier in the head of an item, a name in code, or nothing
     */
    @NotNull
    private CaretContext scriptPlace(@NotNull final SyntaxNode script) {
        for (SyntaxNode node = script; node != null; node = node.parent()) {
            if (ITEMS.contains(XiniKind.of(node.kind()))) {
                final CaretContext head = this.itemHead(node);
                if (head != null) {
                    return head;
                }
                break;
            }
        }
        return this.scriptName(script);
    }

    /**
     * Classifies a caret in the head of a script item: the modifiers, the keyword and the declared name.
     *
     * @param item a script block, a function, a check or a computed value
     * @return a modifier or nothing in the head, {@code null} in the code behind it
     */
    @Nullable
    private CaretContext itemHead(@NotNull final SyntaxNode item) {
        SyntaxNode modifiers = null;
        SyntaxToken keyword = null;
        SyntaxToken opening = null;
        SyntaxToken name = null;
        for (int index = 0; index < item.elementCount(); index++) {
            final SyntaxElement element = item.element(index);
            if (element instanceof final SyntaxNode node) {
                if (XiniKind.of(node.kind()) == XiniKind.MODIFIER_LIST) {
                    modifiers = node;
                }
            } else if (element instanceof final SyntaxToken token) {
                final XiniKind kind = XiniKind.of(token.kind());
                if (keyword == null) {
                    keyword = token;
                } else if (kind == XiniKind.IDENT && name == null) {
                    name = token;
                }
                if (kind == XiniKind.L_BRACE && opening == null) {
                    opening = token;
                }
            }
        }
        if (keyword == null) {
            return this.modifierPlace(modifiers);
        }
        final XiniKind kind = XiniKind.of(item.kind());
        final boolean head;
        if (kind == XiniKind.COMPUTED_VALUE) {
            head = this.offset < keyword.range().end();
        } else if (kind == XiniKind.SCRIPT_BLOCK) {
            head = this.offset < (opening == null ? item.range().end() + 1 : opening.range().end());
        } else {
            head = this.offset <= (name == null ? keyword : name).range().end();
        }
        if (!head) {
            return null;
        }
        return this.offset <= keyword.range().start() || modifiers != null && this.offset <= modifiers.range().end()
                ? this.modifierPlace(modifiers) : this.none();
    }

    /**
     * Creates the context of a modifier of a script item.
     *
     * @param list the modifiers of the item, or {@code null}
     * @return the context with the modifiers that are written beside the one at the caret
     */
    @NotNull
    private CaretContext modifierPlace(@Nullable final SyntaxNode list) {
        int first = this.offset;
        while (first > this.start && isModifierPart(this.text.charAt(first - 1))) {
            first--;
        }
        int last = this.offset;
        while (last < this.end && isModifierPart(this.text.charAt(last))) {
            last++;
        }
        final Set<XiniModifier> written = EnumSet.noneOf(XiniModifier.class);
        for (int index = 0; list != null && index < list.elementCount(); index++) {
            if (list.element(index) instanceof final SyntaxNode node && node.firstToken() != null) {
                final TextRange range = node.firstToken().range();
                final XiniModifier modifier = modifier(this.text.substring(range.start(), range.end()));
                if (modifier != null && (range.end() < first || range.start() > last)) {
                    written.add(modifier);
                }
            }
        }
        return new CaretContext.ItemModifier(TextRange.of(first, last), written);
    }

    /**
     * Classifies a caret in the code of a script.
     *
     * <p>No name can stand in a comment, a string outside its interpolations, a number or a conditional directive, and
     * the name that a declaration introduces is new.
     *
     * @param script the innermost part of the tree that holds the script
     * @return a name in code, or nothing
     */
    @NotNull
    private CaretContext scriptName(@NotNull final SyntaxNode script) {
        if (this.inComment()) {
            return this.none();
        }
        if (this.left != null) {
            final XiniKind kind = XiniKind.of(this.left.kind());
            final TextRange range = this.left.range();
            if ((STRINGS.contains(kind) || TEMPLATE_PARTS.contains(kind)) && this.offset <= range.end()) {
                return this.none();
            }
            if (kind == XiniKind.ERROR_TOKEN && this.offset <= range.end()
                    && this.text.charAt(range.start()) == '#') {
                return this.none();
            }
        }
        final TextRange word = this.identifier();
        if (word.start() < word.end() && isDigit(this.text.charAt(word.start()))) {
            final int unit = this.unitStart(word);
            return unit < 0 ? this.none() : new CaretContext.ScriptName(TextRange.of(unit, word.end()), script);
        }
        SyntaxToken before = this.left;
        while (before != null && before.range().end() > word.start()) {
            before = before.previousToken();
        }
        return before != null && DECLARING.contains(this.written(before)) && !this.isConditionLet(before)
                ? this.none() : new CaretContext.ScriptName(word, script);
    }

    /**
     * Returns the text of a token.
     *
     * @param token the token
     * @return the text as written
     */
    @NotNull
    private String written(@NotNull final SyntaxToken token) {
        return this.text.substring(token.range().start(), token.range().end());
    }

    /**
     * Reports whether a word opens the pattern of a condition, where a name is compared instead of declared.
     *
     * @param token the word in front of the caret
     * @return whether it is the {@code let} of an {@code if let} or a {@code while let}
     */
    private boolean isConditionLet(@NotNull final SyntaxToken token) {
        if (!this.written(token).equals("let")) {
            return false;
        }
        SyntaxToken before = token.previousToken();
        while (before != null && before.kind().isTrivia()) {
            before = before.previousToken();
        }
        return before != null && (this.written(before).equals("if") || this.written(before).equals("while"));
    }

    /**
     * Finds the unit behind the digits of a number.
     *
     * @param word a word that starts with a digit
     * @return the start of the unit, or -1 when the number is in another base or the caret stands in its digits
     */
    private int unitStart(@NotNull final TextRange word) {
        int start = word.start();
        while (start < word.end() && (isDigit(this.text.charAt(start)) || this.text.charAt(start) == '_')) {
            start++;
        }
        final boolean based = start == word.start() + 1 && this.text.charAt(word.start()) == '0'
                && start < word.end() && "xXbBoO".indexOf(this.text.charAt(start)) >= 0;
        return based || this.offset < start ? -1 : start;
    }

    /**
     * Reports whether a string has no closing quotes.
     *
     * @param token a string
     * @return whether it runs on behind its last character
     */
    private boolean isOpen(@NotNull final SyntaxToken token) {
        final TextRange range = token.range();
        final String written = this.text.substring(range.start(), range.end());
        final int quotes = written.startsWith("\"\"\"") || written.startsWith("'''") ? 3 : 1;
        return written.length() < 2 * quotes || !written.endsWith(written.substring(0, quotes));
    }

    /**
     * Reports whether the caret's line continues a statement of a line above it.
     *
     * @return whether the line starts no statement
     */
    private boolean inStatementAbove() {
        if (this.left == null) {
            return false;
        }
        final boolean onLine = this.left.range().end() > this.start;
        if (this.left.range().start() < this.start && (onLine
                || STRINGS.contains(XiniKind.of(this.left.kind())) && this.left.range().end() >= this.offset
                && this.isOpen(this.left))) {
            return true;
        }
        final SyntaxNode unclosed = this.unclosedAbove();
        if (unclosed != null) {
            return this.goesOn(unclosed);
        }
        for (final SyntaxNode node : this.left.ancestors()) {
            if (node.range().start() < this.start && STATEMENTS.contains(XiniKind.of(node.kind()))
                    && (onLine || node.range().end() > this.offset)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the outermost list or map around the text left of the caret that was opened above and never closed.
     *
     * @return the list or map, or {@code null} when there is none
     */
    @Nullable
    private SyntaxNode unclosedAbove() {
        SyntaxNode unclosed = null;
        for (final SyntaxNode node : Objects.requireNonNull(this.left, "left").ancestors()) {
            if (node.range().start() >= this.start || !BRACKETED.contains(XiniKind.of(node.kind()))) {
                continue;
            }
            final SyntaxToken last = node.lastToken();
            if (last != null && XiniKind.of(last.kind()) != XiniKind.R_BRACKET
                    && XiniKind.of(last.kind()) != XiniKind.R_BRACE) {
                unclosed = node;
            }
        }
        return unclosed;
    }

    /**
     * Reports whether the caret's line still belongs to a list or a map that was never closed. The tree gives such a
     * bracket every line below it, but somebody who writes there has mostly gone on to something else: a line belongs
     * to the bracket while it is indented further than the line that opened it, or follows a bracket or a comma without
     * an empty line between them.
     *
     * @param unclosed the list or map
     * @return whether the line continues it
     */
    private boolean goesOn(@NotNull final SyntaxNode unclosed) {
        final int opening = Indentation.lineStart(this.text, unclosed.range().start());
        if (this.skipBlank(this.start) - this.start > this.skipBlank(opening) - opening) {
            return true;
        }
        SyntaxToken token = this.left;
        while (token != null && (token.range().start() >= this.start
                || this.text.substring(token.range().start(), token.range().end()).isBlank())) {
            token = token.previousToken();
        }
        if (token == null || "[{,".indexOf(this.text.charAt(token.range().end() - 1)) < 0) {
            return false;
        }
        // the first line is the rest of the one that ends in the bracket or the comma
        return this.text.substring(token.range().end(), this.start).lines().skip(1).noneMatch(String::isBlank);
    }

    /**
     * Reports whether the caret stands in a comment.
     *
     * @return whether a comment starts before the caret and does not end before it
     */
    private boolean inComment() {
        if (this.left != null) {
            if (this.isComment(XiniKind.of(this.left.kind()), this.left.range())) {
                return true;
            }
            for (final SyntaxTrivia trivia : this.left.trailingTrivia()) {
                if (this.isComment(XiniKind.of(trivia.kind()), trivia.range())) {
                    return true;
                }
            }
        }
        final SyntaxToken next = this.left == null ? this.root.firstToken() : this.left.nextToken();
        if (next == null) {
            return false;
        }
        int steps = 0;
        for (final SyntaxTrivia trivia : next.leadingTrivia()) {
            if (++steps % POLL == 0) {
                this.cancellation.checkCancelled();
            }
            if (trivia.range().start() >= this.offset) {
                return false;
            }
            if (this.isComment(XiniKind.of(trivia.kind()), trivia.range())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether an element is a comment that holds the caret.
     *
     * @param kind the kind of the element
     * @param range the range of the element
     * @return whether the caret stands in it
     */
    private boolean isComment(@NotNull final XiniKind kind, @NotNull final TextRange range) {
        return COMMENTS.contains(kind) && range.start() < this.offset
                && (this.offset < range.end() || this.offset == range.end() && !this.text.startsWith("*/",
                        range.end() - 2));
    }

    /**
     * Reads the name of a directive when the caret stands in it.
     *
     * @param hash the offset of the {@code #} that starts the line
     * @return the context, or {@code null} when the caret stands behind the name
     */
    @Nullable
    private CaretContext directiveName(final int hash) {
        final int wordEnd = this.directiveEnd(hash);
        if (this.offset > wordEnd) {
            return null;
        }
        if (wordEnd == hash + 1 && this.skipBlank(wordEnd) < this.end || this.inStatementAbove()) {
            return this.none();
        }
        final Above above = this.above();
        return new CaretContext.DirectiveName(TextRange.of(hash, wordEnd), above.header(), this.isFirstLine(),
                above.module(), above.scripts(), this.versionOneOne);
    }

    /**
     * Reads the lines around the caret's line that tell where a directive stands.
     *
     * @return whether no line above holds anything but directives, and which directives the header has
     */
    @NotNull
    private Above above() {
        boolean header = true;
        boolean module = false;
        boolean scripts = false;
        int steps = 0;
        for (SyntaxToken token = this.root.firstToken(); token != null && XiniKind.of(token.kind()) != XiniKind.EOF;
                token = token.nextToken()) {
            if (++steps % POLL == 0) {
                this.cancellation.checkCancelled();
            }
            final int at = token.range().start();
            if (at >= this.start && at <= this.end || token.kind().isTrivia() || token.kind().isComment()
                    || token.kind().isDocComment() || !this.startsLine(at)) {
                continue;
            }
            if (this.text.charAt(at) != '#') {
                header = at > this.offset;
                break;
            }
            final SyntaxNode line = token.parent();
            final SyntaxNode around = line == null ? null : line.parent();
            if (around != null && XiniKind.of(around.kind()) == XiniKind.HEADER) {
                module |= XiniKind.of(token.kind()) == XiniKind.KW_MODULE;
                scripts |= XiniKind.of(token.kind()) == XiniKind.KW_SCRIPTS;
            }
        }
        return new Above(header, module, scripts);
    }

    /**
     * Reports whether only blanks stand before an offset on its line.
     *
     * @param at an offset
     * @return whether the offset is the first of its line that is no blank
     */
    private boolean startsLine(final int at) {
        int index = at - 1;
        while (index >= 0 && isBlank(this.text.charAt(index))) {
            index--;
        }
        return index < 0 || this.text.charAt(index) == '\n' || this.text.charAt(index) == '\r'
                || index == 0 && this.text.charAt(0) == '\uFEFF';
    }

    /**
     * Reports whether the caret's line may hold the version marker: only an interpreter line may stand above it.
     *
     * @return whether the line is the first one
     */
    private boolean isFirstLine() {
        final int first = this.text.startsWith("\uFEFF") ? 1 : 0;
        if (this.start <= first) {
            return true;
        }
        if (!this.text.startsWith("#!", first)) {
            return false;
        }
        int index = first;
        while (this.text.charAt(index) != '\n' && this.text.charAt(index) != '\r') {
            index++;
        }
        return index + (this.text.startsWith("\r\n", index) ? 2 : 1) == this.start;
    }

    /**
     * Finds the end of the name of a directive.
     *
     * @param hash the offset of the {@code #}
     * @return the offset behind the letters and an optional question mark
     */
    private int directiveEnd(final int hash) {
        int index = hash + 1;
        while (index < this.end && isLetter(this.text.charAt(index))) {
            index++;
        }
        return index > hash + 1 && index < this.end && this.text.charAt(index) == '?' ? index + 1 : index;
    }

    /**
     * Reads the arguments of a directive up to the caret.
     *
     * @param hash the offset of the {@code #} that starts the line
     * @return what may stand at the caret
     */
    @NotNull
    private CaretContext argument(final int hash) {
        final int nameEnd = this.directiveEnd(hash);
        final String name = this.text.substring(hash, nameEnd);
        if (name.equals("#include") || name.equals("#include?")) {
            return this.above().header() ? this.includePath(nameEnd) : this.none();
        }
        if (this.inComment()) {
            return this.none();
        }
        final TextRange word = this.firstWord(nameEnd);
        return switch (name) {
            case "#xini" -> word == null ? this.none()
                    : new CaretContext.DirectiveArgument(word, CaretContext.Argument.XINI_VERSION);
            case "#scripts" -> word == null ? this.none()
                    : new CaretContext.DirectiveArgument(word, CaretContext.Argument.SCRIPT_MODE);
            case "#ifdef", "#ifndef", "#undef" -> word == null ? this.none()
                    : new CaretContext.Symbol(word, this.start, name.equals("#undef"));
            case "#elifdef", "#elifndef" -> word == null || !this.versionOneOne ? this.none()
                    : new CaretContext.Symbol(word, this.start, false);
            case "#if", "#elif" -> this.condition(nameEnd, name.equals("#elif"));
            default -> this.none();
        };
    }

    /**
     * Finds the first word behind an offset when the caret stands at it.
     *
     * @param from the offset behind the name of the directive
     * @return the range of the word, empty before it, or {@code null} when the caret stands behind it
     */
    @Nullable
    private TextRange firstWord(final int from) {
        if (!isBlank(this.text.charAt(from))) {
            return null;
        }
        final int first = this.skipBlank(from);
        if (first >= this.offset) {
            return TextRange.empty(this.offset);
        }
        int index = first;
        while (index < this.end && !isBlank(this.text.charAt(index)) && this.text.charAt(index) != ';') {
            index++;
        }
        final char start = this.text.charAt(first);
        return this.offset <= index && start != '\'' && start != '"' ? TextRange.of(first, index) : null;
    }

    /**
     * Reads the condition of a branch up to the caret.
     *
     * @param from the offset behind the name of the directive
     * @param branch whether the branch belongs to a group that starts above it
     * @return a symbol where the condition expects an operand
     */
    @NotNull
    private CaretContext condition(final int from, final boolean branch) {
        char quote = 0;
        for (int index = from; index < this.offset; index++) {
            final char current = this.text.charAt(index);
            if (quote != 0) {
                quote = current == quote ? 0 : quote;
            } else if (current == '\'' || current == '"') {
                quote = current;
            }
        }
        final int first = this.wordStart(from);
        if (quote != 0 || first < this.offset && isDigit(this.text.charAt(first))) {
            return this.none();
        }
        int before = first - 1;
        while (before >= from && isBlank(this.text.charAt(before))) {
            before--;
        }
        if (before >= from && "(!&|=<>".indexOf(this.text.charAt(before)) < 0) {
            return this.none();
        }
        int limit = this.start;
        if (branch && this.left != null) {
            for (final SyntaxNode node : this.left.ancestors()) {
                if (XiniKind.of(node.kind()) == XiniKind.CONDITIONAL_GROUP) {
                    limit = node.range().start();
                    break;
                }
            }
        }
        return new CaretContext.Symbol(TextRange.of(first, this.wordEnd(first)), limit, false);
    }

    /**
     * Reads the path of an include up to the caret.
     *
     * @param from the offset behind the name of the directive
     * @return the path when the caret stands between its quotes or behind an opening quote without a partner
     */
    @NotNull
    private CaretContext includePath(final int from) {
        final int open = this.skipBlank(from);
        if (open >= this.offset || this.text.charAt(open) != '\'' && this.text.charAt(open) != '"') {
            return this.none();
        }
        final int close = this.text.indexOf(this.text.charAt(open), open + 1);
        int stop = close;
        if (close < 0 || close > this.end) {
            stop = this.commentStart(this.offset, this.end);
            while (stop > this.offset && isBlank(this.text.charAt(stop - 1))) {
                stop--;
            }
        }
        if (this.offset > stop) {
            return this.none();
        }
        final int slash = this.text.lastIndexOf('/', this.offset - 1);
        final int first = Math.max(open, slash) + 1;
        final int next = this.text.indexOf('/', this.offset);
        return new CaretContext.IncludePath(TextRange.of(first, next < 0 ? stop : Math.min(next, stop)),
                this.text.substring(open + 1, first));
    }

    /**
     * Reads the header of a section up to the caret.
     *
     * @param bracket the offset of the opening bracket
     * @return the name of a section when the caret stands in it
     */
    @NotNull
    private CaretContext section(final int bracket) {
        char quote = 0;
        int dot = bracket;
        for (int index = bracket + 1; index < this.offset; index++) {
            final char current = this.text.charAt(index);
            if (quote != 0) {
                quote = current == quote ? 0 : quote;
            } else if (current == '\'' || current == '"') {
                quote = current;
            } else if (current == ']' || this.commentStart(index, index + 1) == index) {
                return this.none();
            } else if (current == '.') {
                dot = index;
            }
        }
        final int first = Math.min(this.skipBlank(dot + 1), this.offset);
        final int limit = this.commentStart(this.offset, this.end);
        int last = this.offset;
        while (last < limit && ".]'\"".indexOf(this.text.charAt(last)) < 0) {
            last++;
        }
        while (last > this.offset && isBlank(this.text.charAt(last - 1))) {
            last--;
        }
        final String word = this.text.substring(first, last);
        final XiniPath parent = this.path(bracket + 1, dot);
        return quote != 0 || word.indexOf('\'') >= 0 || word.indexOf('"') >= 0 || parent == null ? this.none()
                : new CaretContext.SectionName(TextRange.of(first, last), parent, bracket);
    }

    /**
     * Finds the comment that ends a line: a {@code ;} or a {@code #} behind a blank.
     *
     * @param from the first offset to look at
     * @param to the offset behind the last one
     * @return the offset of the comment sign, or {@code to} without one
     */
    private int commentStart(final int from, final int to) {
        for (int index = from; index < to; index++) {
            final char current = this.text.charAt(index);
            if ((current == ';' || current == '#') && index > this.start && isBlank(this.text.charAt(index - 1))) {
                return index;
            }
        }
        return to;
    }

    /**
     * Reads the path before a word.
     *
     * @param from the start of the path
     * @param dot the offset of the last dot, below {@code from} without one
     * @return the path, the root without a dot, or {@code null} when it is malformed or empty before the dot
     */
    @Nullable
    private XiniPath path(final int from, final int dot) {
        if (dot < from) {
            return XiniPath.root();
        }
        return dot == from ? null : XiniPath.tryParse(this.text.substring(from, dot));
    }

    /**
     * Reads a line that starts with a modifier or a key up to the caret.
     *
     * @param from the offset of the first character of the line that is no blank
     * @return what may stand at the caret
     */
    @NotNull
    private CaretContext keyLine(final int from) {
        final Set<XiniModifier> modifiers = EnumSet.noneOf(XiniModifier.class);
        int key = from;
        int dot = -1;
        int index = from;
        while (index < this.offset) {
            final char current = this.text.charAt(index);
            if (current == '[' && index == key) {
                return this.section(index);
            }
            if (current == '\'' || current == '"') {
                final int close = this.text.indexOf(current, index + 1);
                if (close < 0 || close >= this.offset) {
                    return this.none();
                }
                index = close + 1;
            } else {
                final int first = index;
                index = this.keyWordEnd(first);
                if (this.offset <= index) {
                    final XiniPath parent = this.path(key, dot);
                    final int point = this.text.codePointAt(first);
                    return parent == null || !Character.isUnicodeIdentifierPart(point) && point != '-' ? this.none()
                            : this.keyStart(first, index, modifiers, parent);
                }
                final XiniModifier modifier = dot < 0 && first == key
                        ? modifier(this.text.substring(first, index)) : null;
                final int next = modifier == null ? -1 : this.afterModifier(index);
                if (next >= 0) {
                    modifiers.add(modifier);
                    if (this.offset <= next) {
                        return this.keyStart(this.offset, this.offset, modifiers, XiniPath.root());
                    }
                    key = next;
                    index = next;
                    continue;
                }
            }
            final int delimiter = this.skipBlank(index);
            if (delimiter >= this.offset) {
                return this.none();
            }
            switch (this.text.charAt(delimiter)) {
                case '.' -> {
                    dot = delimiter;
                    index = delimiter + 1;
                    if (index == this.offset) {
                        final XiniPath parent = this.path(key, dot);
                        return parent == null ? this.none()
                                : this.keyStart(index, this.keyWordEnd(index), modifiers, parent);
                    }
                }
                case ':' -> {
                    return this.type(delimiter + 1);
                }
                case '=' -> {
                    return this.value(delimiter + 1, "");
                }
                default -> {
                    return this.none();
                }
            }
        }
        return this.none();
    }

    /**
     * Finds what follows a modifier and its message.
     *
     * @param from the offset behind the word of the modifier
     * @return the offset of the next word or of the end of the line, or {@code -1} when the word is a key
     */
    private int afterModifier(final int from) {
        int index = from;
        if (index < this.end && this.text.charAt(index) == '(') {
            char quote = 0;
            int depth = 0;
            do {
                final char current = this.text.charAt(index++);
                if (quote != 0) {
                    quote = current == quote ? 0 : quote;
                } else if (current == '\'' || current == '"') {
                    quote = current;
                } else if (current == '(') {
                    depth++;
                } else if (current == ')') {
                    depth--;
                }
            } while (depth > 0 && index < this.end);
            if (depth > 0 || index >= this.offset) {
                return -1;
            }
        }
        if (index >= this.end || !isBlank(this.text.charAt(index))) {
            return -1;
        }
        final int next = this.skipBlank(index);
        return next < this.end && (this.text.charAt(next) == '=' || this.text.charAt(next) == ':') ? -1 : next;
    }

    /**
     * Reads the type of a key up to the caret.
     *
     * @param from the offset behind the colon
     * @return the name of a type where one is expected
     */
    @NotNull
    private CaretContext type(final int from) {
        final int equals = this.text.indexOf('=', from);
        if (equals >= 0 && equals < this.offset) {
            return this.value(equals + 1, this.text.substring(from, equals));
        }
        int first = this.wordStart(from);
        String module = null;
        if (first - 2 >= from && this.text.startsWith("::", first - 2)) {
            int moduleStart = first - 2;
            while (moduleStart > from && isWord(this.text.codePointBefore(moduleStart))) {
                moduleStart -= Character.charCount(this.text.codePointBefore(moduleStart));
            }
            module = this.text.substring(moduleStart, first - 2);
            if (module.isEmpty() || !this.expectsType(from, moduleStart)) {
                return this.none();
            }
        } else if (!this.expectsType(from, first)) {
            return this.none();
        }
        int last = this.wordEnd(first);
        if (module == null && this.offset > first && this.text.startsWith("::", last)) {
            last = this.wordEnd(last + 2);
        }
        return new CaretContext.TypeName(TextRange.of(first, last), module,
                last < this.end && this.text.charAt(last) == '<', false);
    }

    /**
     * Reports whether a type may start at an offset.
     *
     * @param from the offset behind the colon of the key
     * @param at the offset
     * @return whether the colon, the angle bracket of a generic type or a comma between its arguments stands before it
     */
    private boolean expectsType(final int from, final int at) {
        int before = at - 1;
        while (before >= from && isBlank(this.text.charAt(before))) {
            before--;
        }
        if (before < from) {
            return true;
        }
        if (this.text.charAt(before) == ',') {
            int depth = 0;
            for (int index = from; index < before; index++) {
                final char current = this.text.charAt(index);
                depth += current == '<' ? 1 : current == '>' ? -1 : 0;
            }
            return depth > 0;
        }
        if (this.text.charAt(before) != '<') {
            return false;
        }
        int last = before;
        while (last > from && isBlank(this.text.charAt(last - 1))) {
            last--;
        }
        int first = last;
        while (first > from && isWord(this.text.codePointBefore(first))) {
            first -= Character.charCount(this.text.codePointBefore(first));
        }
        return first < last && XiniType.builtIn(this.text.substring(first, last)) == null;
    }

    /**
     * Reads the line of a unit declaration up to the caret, when the caret stands at the base of the unit.
     *
     * @param from the offset of the first character of the line that is no blank
     * @return the name of a base type, or {@code null} elsewhere
     */
    @Nullable
    private CaretContext unitBase(final int from) {
        int index = from;
        if (this.text.startsWith("pub ", index) || this.text.startsWith("pub\t", index)) {
            index = this.skipBlank(index + 3);
        }
        if (!this.text.startsWith("unit ", index) && !this.text.startsWith("unit\t", index)) {
            return null;
        }
        index = this.skipBlank(index + 4);
        final int name = index;
        while (index < this.offset && !isBlank(this.text.charAt(index)) && this.text.charAt(index) != ':') {
            index++;
        }
        final int colon = this.skipBlank(index);
        if (index == name || colon >= this.offset || this.text.charAt(colon) != ':') {
            return null;
        }
        final int first = Math.min(this.skipBlank(colon + 1), this.offset);
        for (int letter = first; letter < this.offset; letter++) {
            if (!Character.isUnicodeIdentifierPart(this.text.charAt(letter))) {
                return null;
            }
        }
        return new CaretContext.TypeName(TextRange.of(first, this.wordEnd(first)), null, false, true);
    }

    /**
     * Reads the value of a key up to the caret.
     *
     * @param from the offset behind the equals sign
     * @param type the type as written, or an empty text
     * @return a constant, a variant or a unit where one can stand
     */
    @NotNull
    private CaretContext value(final int from, @NotNull final String type) {
        int first = this.offset;
        while (first > from && isLetter(this.text.charAt(first - 1))) {
            first--;
        }
        int last = this.offset;
        while (last < this.end && isLetter(this.text.charAt(last))) {
            last++;
        }
        int before = first;
        while (before > from && isBlank(this.text.charAt(before - 1))) {
            before--;
        }
        final TextRange word = TextRange.of(first, last);
        if (before == from) {
            final String written = type.strip();
            String required = written.endsWith("?")
                    ? written.substring(0, written.length() - 1).strip() : written;
            final String prelude = AnnotationNames.PRELUDE + "::";
            if (required.startsWith(prelude)) {
                required = required.substring(prelude.length());
            }
            if (required.equals("bool") || required.equals("boolean")) {
                return new CaretContext.Constant(word);
            }
            return required.isEmpty() || required.contains("<") || XiniType.builtIn(required) != null
                    ? this.none() : new CaretContext.Variant(word, required);
        }
        for (int index = this.skipBlank(from); index < before; index++) {
            final char current = this.text.charAt(index);
            if (!isDigit(current) && "_.+-".indexOf(current) < 0 && !isLetter(current) && !isBlank(current)) {
                return this.none();
            }
        }
        final char start = this.text.charAt(this.skipBlank(from));
        final SyntaxNode entry = isDigit(this.text.charAt(before - 1)) && !isLetter(start) ? this.entry() : null;
        return entry == null ? this.none() : new CaretContext.UnitName(TextRange.of(before, last), entry);
    }

    /**
     * Finds the entry of the caret's line.
     *
     * @return the entry, or {@code null} when the tree has none
     */
    @Nullable
    private SyntaxNode entry() {
        if (this.left != null) {
            for (final SyntaxNode node : this.left.ancestors()) {
                if (XiniKind.of(node.kind()) == XiniKind.ENTRY) {
                    return node;
                }
            }
        }
        return null;
    }

    /**
     * Creates the context of the start of a key line.
     *
     * @param first the start of the word
     * @param last the end of the word
     * @param modifiers the modifiers before the word
     * @param parent the path before the word
     * @return the context
     */
    @NotNull
    private CaretContext keyStart(final int first, final int last, @NotNull final Set<XiniModifier> modifiers,
                                  @NotNull final XiniPath parent) {
        SyntaxNode section = null;
        if (this.left != null) {
            for (final SyntaxNode node : this.left.ancestors()) {
                if (XiniKind.of(node.kind()) == XiniKind.SECTION) {
                    section = node;
                    break;
                }
            }
        }
        return new CaretContext.KeyStart(TextRange.of(first, last), modifiers, parent, section);
    }

    /**
     * Creates the empty context.
     *
     * @return the context at the caret
     */
    @NotNull
    private CaretContext none() {
        return new CaretContext.None(TextRange.empty(this.offset));
    }

    /**
     * Finds the identifier at the caret.
     *
     * @return its range, empty between words; directly in front of a name the range covers it, unless it starts with a
     * digit, where the caret is before a number and its unit
     */
    @NotNull
    private TextRange identifier() {
        int first = this.offset;
        while (first > this.start && Character.isUnicodeIdentifierPart(this.text.codePointBefore(first))) {
            first -= Character.charCount(this.text.codePointBefore(first));
        }
        int last = this.offset;
        final boolean number = first == this.offset && this.offset < this.end && isDigit(this.text.charAt(first));
        while (!number && last < this.end && Character.isUnicodeIdentifierPart(this.text.codePointAt(last))) {
            last += Character.charCount(this.text.codePointAt(last));
        }
        return TextRange.of(first, last);
    }

    /**
     * Finds the start of the dotted word before the caret.
     *
     * @param from the lowest possible start
     * @return the start, the caret itself without a word
     */
    private int wordStart(final int from) {
        int first = this.offset;
        while (first > from && isWord(this.text.codePointBefore(first))) {
            first -= Character.charCount(this.text.codePointBefore(first));
        }
        return first;
    }

    /**
     * Finds the end of the dotted word that starts at an offset.
     *
     * @param first the start of the word
     * @return its end, the start itself when the caret stands directly before it
     */
    private int wordEnd(final int first) {
        int last = first;
        while (first != this.offset && last < this.end && isWord(this.text.codePointAt(last))) {
            last += Character.charCount(this.text.codePointAt(last));
        }
        return last;
    }

    /**
     * Finds the end of a word of a key line.
     *
     * @param first the start of the word
     * @return its end, the start itself when the caret stands directly before it
     */
    private int keyWordEnd(final int first) {
        int last = first;
        while (first != this.offset && last < this.end && KEY_ENDS.indexOf(this.text.charAt(last)) < 0) {
            last++;
        }
        return last;
    }

    /**
     * Skips the blanks of a line.
     *
     * @param from an offset on the line
     * @return the offset of the next character that is no blank, at most the end of the line
     */
    private int skipBlank(final int from) {
        int index = from;
        while (index < this.end && isBlank(this.text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Finds a modifier by its spelling.
     *
     * @param word a word
     * @return the modifier, or {@code null}
     */
    @Nullable
    private static XiniModifier modifier(@NotNull final String word) {
        for (final XiniModifier modifier : List.of(XiniModifier.values())) {
            if (modifier.keyword().equals(word)) {
                return modifier;
            }
        }
        return null;
    }

    /**
     * Reports whether a character separates words on a line.
     *
     * @param character a character
     * @return whether it is a blank or a tab
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param character a character
     * @return whether it is one
     */
    private static boolean isLetter(final char character) {
        return character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z';
    }

    /**
     * Reports whether a character belongs to the word of a modifier.
     *
     * @param character a character
     * @return whether it is an ASCII letter or a hyphen
     */
    private static boolean isModifierPart(final char character) {
        return isLetter(character) || character == '-';
    }

    /**
     * Reports whether a character is an ASCII digit.
     *
     * @param character a character
     * @return whether it is one
     */
    private static boolean isDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Reports whether a code point belongs to a dotted name.
     *
     * @param point a code point
     * @return whether it is a part of an identifier or a dot
     */
    private static boolean isWord(final int point) {
        return point == '.' || Character.isUnicodeIdentifierPart(point);
    }

    /**
     * What the lines around a directive tell about it.
     *
     * @param header whether the line belongs to the header
     * @param module whether the header names the module
     * @param scripts whether the header asks for scripts
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Above(boolean header, boolean module, boolean scripts) {
    }
}
