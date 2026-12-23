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

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What the grammar allows at a caret in a script.
 *
 * <p>The item around the caret is parsed once more with a name in place of the word under the caret, so the parser
 * says what stands there, whether or not something is typed yet. A place that the parser cannot recognise because the
 * brackets around it are still open is parsed a second time, cut off behind the caret and with the brackets closed.
 *
 * @param kind the kind of the place
 * @param name the token at the caret in the text that was parsed, or {@code null} when nothing can stand there
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ScriptPlace(@NotNull Kind kind, @Nullable SyntaxToken name) {

    /**
     * No place for a name.
     */
    @NotNull
    private static final ScriptPlace NONE = new ScriptPlace(Kind.NONE, null);

    /**
     * A name that nothing in a script has.
     */
    @NotNull
    private static final String NAME = "xiniCaret";

    /**
     * Parts of a file that hold a script and can be parsed on their own.
     */
    @NotNull
    private static final Set<XiniKind> PARTS = EnumSet.of(XiniKind.ENTRY, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM,
            XiniKind.SCRIPT_BLOCK);

    /**
     * Declarations of a script block that can be parsed without the others.
     */
    @NotNull
    private static final Set<XiniKind> DECLARATIONS = EnumSet.of(XiniKind.FN_DECL, XiniKind.IMPL_DECL,
            XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL);

    /**
     * Expressions that name a place in a value, by the name in front of them.
     */
    @NotNull
    private static final Set<XiniKind> PATHS = EnumSet.of(XiniKind.NAME_EXPR, XiniKind.FIELD_EXPR,
            XiniKind.INDEX_EXPR);

    /**
     * Tokens before which an item of a script block ends, and the words that open one.
     */
    @NotNull
    private static final Set<XiniKind> ITEM_STARTS = EnumSet.of(XiniKind.SCRIPT_OPEN, XiniKind.L_BRACE,
            XiniKind.R_BRACE, XiniKind.SEMI, XiniKind.PUB, XiniKind.R_BRACKET);

    /**
     * Nodes whose own expression is followed by a block, so that no struct literal stands in it.
     */
    @NotNull
    private static final Set<XiniKind> HEADS = EnumSet.of(XiniKind.IF_ARM, XiniKind.LET_CONDITION,
            XiniKind.WHILE_EXPR, XiniKind.MATCH_EXPR, XiniKind.FOR_EXPR);

    /**
     * Nodes that close an expression in, so that a struct literal stands in it also inside a head.
     */
    @NotNull
    private static final Set<XiniKind> ENCLOSURES = EnumSet.of(XiniKind.PAREN_EXPR, XiniKind.TUPLE_EXPR,
            XiniKind.ARG_LIST, XiniKind.LIST_EXPR, XiniKind.MAP_EXPR, XiniKind.STRUCT_EXPR, XiniKind.BLOCK_EXPR,
            XiniKind.MATCH_ARM);

    /**
     * Rejects a missing kind.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ScriptPlace {
        Objects.requireNonNull(kind, "kind");
    }

    /**
     * Finds the part of the file that holds the script of a caret.
     *
     * @param caret the word under the caret
     * @return the outermost entry, function, check or script block around it
     */
    @NotNull
    static SyntaxNode part(@NotNull final CaretContext.ScriptName caret) {
        SyntaxNode part = caret.body();
        for (SyntaxNode node = part; node != null; node = node.parent()) {
            if (PARTS.contains(XiniKind.of(node.kind()))) {
                part = node;
            }
        }
        return part;
    }

    /**
     * Recognises the place of a caret.
     *
     * @param at the caret
     * @param caret the word under the caret
     * @return the place
     */
    @NotNull
    static ScriptPlace of(@NotNull final LoadedCaret at, @NotNull final CaretContext.ScriptName caret) {
        final SyntaxNode part = part(caret);
        final String text = at.document().text();
        final TextRange word = caret.word();
        final SyntaxNode declaration = is(part, XiniKind.SCRIPT_BLOCK) ? declaration(at, word) : null;
        final TextRange range = (declaration == null ? part : declaration).range();
        final String before = "#xini 1." + at.own(XiniModelQueries.HEADER).versionMinor() + "\n#scripts allow\n"
                + (declaration == null ? "" : "script {\n")
                + text.substring(Math.min(range.start(), word.start()), word.start());
        final String behind = text.substring(word.end(), Math.max(range.end(), word.end()))
                + (declaration == null ? "" : "\n}");
        final SyntaxToken token = parse(at, before + NAME + behind + "\n", before.length());
        if (token == null) {
            return NONE;
        }
        // a type cannot hold a dotted module name, and closing the text would drop the rest of the path
        final ScriptPlace module = new ScriptPlace(Kind.NONE, token);
        if (module.isModulePart() || module.isModuleBeforePath()) {
            return module;
        }
        final ScriptPlace place = classify(token);
        if (place.kind != Kind.NONE || !is(token.parent(), XiniKind.ERROR)) {
            return place;
        }
        final SyntaxToken closed = parse(at, before + NAME + closing(token) + "\n", before.length());
        return closed == null ? NONE : classify(closed);
    }

    /**
     * Finds the declaration of a script block that holds a word, so that a long block is not parsed again as a whole.
     *
     * @param at the caret
     * @param word the word under the caret
     * @return the declaration, or {@code null} when the word starts one or stands between two
     */
    @Nullable
    private static SyntaxNode declaration(@NotNull final LoadedCaret at, @NotNull final TextRange word) {
        final SyntaxTree tree = at.own(XiniScriptQueries.SCRIPT_SYNTAX).tree();
        final SyntaxToken token = tree == null || word.start() == 0 ? null
                : tree.root().tokenAtOffset(word.start()).left();
        for (SyntaxNode node = token == null ? null : token.parent(); node != null; node = node.parent()) {
            if (is(node.parent(), XiniKind.SCRIPT_BLOCK)) {
                return DECLARATIONS.contains(XiniKind.of(node.kind())) && node.range().start() < word.start()
                        && word.end() <= node.range().end() ? node : null;
            }
        }
        return null;
    }

    /**
     * Reads the path before the last {@code ::} in front of the name.
     *
     * @return the path, or {@code null} when no {@code ::} stands there
     */
    @Nullable
    String qualifier() {
        final SyntaxToken separator = before(this.name);
        return is(separator, XiniKind.COLON_COLON) ? path(separator) : null;
    }

    /**
     * Reads the name behind the {@code ::} that follows the name.
     *
     * @return that name, or {@code null} when no {@code ::} and name follow
     */
    @Nullable
    String following() {
        final SyntaxToken separator = behind(this.name);
        final SyntaxToken next = is(separator, XiniKind.COLON_COLON) ? behind(separator) : null;
        return is(next, XiniKind.IDENT) ? next.text() : null;
    }

    /**
     * Reads the parts of a module name in front of the name.
     *
     * @return the parts with a dot behind each, empty when no name and dot stand there
     */
    @NotNull
    String parts() {
        final SyntaxToken separator = before(this.name);
        final String path = is(separator, XiniKind.DOT) ? path(separator) : "";
        return path.isEmpty() || path.contains("::") ? "" : path + '.';
    }

    /**
     * Reports whether arguments follow the name.
     *
     * @return whether the name is called already
     */
    boolean isCalled() {
        return is(behind(this.name), XiniKind.L_PAREN) || is(this.around(0), XiniKind.METHOD_CALL_EXPR);
    }

    /**
     * Reports whether type arguments follow the name.
     *
     * @return whether the angle bracket is there already
     */
    boolean hasArguments() {
        return is(behind(this.name), XiniKind.LT);
    }

    /**
     * Reports whether the value of a field follows its name.
     *
     * @return whether the colon is there already
     */
    boolean isAssigned() {
        return is(behind(this.name), XiniKind.COLON);
    }

    /**
     * Reports whether the item at the caret is public already.
     *
     * @return whether {@code pub} stands in front of the name
     */
    boolean isPublic() {
        return is(before(this.name), XiniKind.PUB);
    }

    /**
     * Reports whether a path goes on behind the name.
     *
     * @return whether {@code ::} is there already
     */
    boolean isQualifier() {
        return is(behind(this.name), XiniKind.COLON_COLON);
    }

    /**
     * Reports whether the name is a part of a module name that goes on behind it.
     *
     * @return whether another part and then {@code ::} follow
     */
    boolean isModulePart() {
        SyntaxToken token = behind(this.name);
        final boolean dotted = is(token, XiniKind.DOT);
        while (is(token, XiniKind.DOT)) {
            token = behind(token);
            token = is(token, XiniKind.IDENT) ? behind(token) : null;
        }
        return dotted && is(token, XiniKind.COLON_COLON);
    }

    /**
     * Reports whether the name is a part of a dotted module name behind which {@code ::} goes on.
     *
     * @return whether a dot stands in front of the name and {@code ::} with a name behind it
     */
    boolean isModuleBeforePath() {
        return !this.parts().isEmpty() && this.following() != null;
    }

    /**
     * Reports whether the fields of a struct follow the name.
     *
     * @return whether the braces are there already
     */
    boolean isBraced() {
        final SyntaxNode around = this.around(1);
        return is(around, XiniKind.STRUCT_EXPR) && this.around(0).equals(around.firstChild())
                || this.kind == Kind.PATTERN && is(behind(this.name), XiniKind.L_BRACE);
    }

    /**
     * Reports whether an assignment gives the name, or a part of it, another value.
     *
     * @return whether the name leads the assigned place
     */
    boolean isWritten() {
        SyntaxNode node = this.around(0);
        while (node != null && node.parent() != null && PATHS.contains(XiniKind.of(node.kind()))
                && PATHS.contains(XiniKind.of(node.parent().kind())) && node.equals(node.parent().firstChild())) {
            node = node.parent();
        }
        if (node == null || !is(node.parent(), XiniKind.ASSIGN_STMT) || !node.equals(node.parent().firstChild())) {
            return false;
        }
        final SyntaxToken last = node.lastToken();
        final SyntaxToken operator = last == null ? null : behind(last);
        return operator != null && node.parent().equals(operator.parent())
                && XiniKindSets.ASSIGNMENT_OPERATORS.contains(operator.kind());
    }

    /**
     * Reports whether the assigned place is the name itself and no part of it.
     *
     * @return whether the name is the last part of an assigned place
     */
    boolean isTarget() {
        return this.isWritten() && is(this.around(1), XiniKind.ASSIGN_STMT);
    }

    /**
     * Reports whether a construct encloses the name inside its function.
     *
     * @param kinds the constructs
     * @return whether one of them is reached before a closure, a function or a method
     */
    boolean isIn(@NotNull final Set<XiniKind> kinds) {
        for (SyntaxNode node = this.around(0); node != null; node = node.parent()) {
            final XiniKind found = XiniKind.of(node.kind());
            if (kinds.contains(found)) {
                return true;
            }
            if (found == XiniKind.CLOSURE_EXPR || found == XiniKind.FN_DECL) {
                return false;
            }
        }
        return false;
    }

    /**
     * Reads the module or type name in front of the first dot of a member path.
     *
     * @return the text before the last {@code ::} of the first name, or {@code null} when the path starts otherwise
     */
    @Nullable
    String headQualifier() {
        SyntaxNode node = this.around(0);
        while (node != null && !is(node, XiniKind.NAME_EXPR)) {
            node = PATHS.contains(XiniKind.of(node.kind())) || is(node, XiniKind.METHOD_CALL_EXPR)
                    ? node.firstChild() : null;
        }
        final String head = node == null ? "" : node.text();
        final int end = head.lastIndexOf("::");
        return end < 0 ? null : head.substring(0, end).strip();
    }

    /**
     * Reports whether the value before the dot is a whole number.
     *
     * @return whether a unit can stand behind the dot
     */
    boolean isBehindNumber() {
        final SyntaxNode around = this.around(0);
        final SyntaxNode value = around == null ? null : around.firstChild();
        return is(value, XiniKind.LITERAL_EXPR) && is(value.firstToken(), XiniKind.INT_LITERAL);
    }

    /**
     * Reads the name of the struct whose field stands at the caret.
     *
     * @return the name as written, or {@code null} when the caret names no field between braces
     */
    @Nullable
    String struct() {
        final SyntaxNode literal = this.around(1);
        final SyntaxNode type = isStruct(literal) ? literal.firstChild() : null;
        return type == null ? null : type.text();
    }

    /**
     * Collects what the other parts of the construct around the name already write: the fields between the braces or
     * the variants of a {@code match} without a condition.
     *
     * @return the names, those of variants without their enum
     */
    @NotNull
    @Unmodifiable
    Set<String> written() {
        final Set<String> written = new HashSet<>();
        if (this.kind == Kind.FIELD) {
            for (final SyntaxNode field : Objects.requireNonNull(this.around(1)).children()) {
                if ((is(field, XiniKind.FIELD_INIT) || is(field, XiniKind.FIELD_PATTERN))
                        && field.firstToken() != null) {
                    written.add(field.firstToken().text());
                }
            }
        }
        SyntaxNode match = this.around(0);
        while (match != null && !is(match, XiniKind.MATCH_EXPR)) {
            match = match.parent();
        }
        if (this.kind == Kind.PATTERN && match != null) {
            for (final SyntaxNode arm : match.children(XiniKind.MATCH_ARM.kind())) {
                if (arm.child(XiniKind.MATCH_GUARD.kind()) == null && arm.firstChild() != null) {
                    collect(arm.firstChild(), written);
                }
            }
        }
        return Set.copyOf(written);
    }

    /**
     * Collects the variants that a pattern names.
     *
     * @param pattern the pattern of an arm
     * @param written receives the names
     */
    private static void collect(@NotNull final SyntaxNode pattern, @NotNull final Set<String> written) {
        final Iterable<SyntaxNode> parts = is(pattern, XiniKind.OR_PATTERN) ? pattern.children()
                : Set.of(pattern);
        for (final SyntaxNode part : parts) {
            final String text = part.text();
            int end = 0;
            while (end < text.length() && "({".indexOf(text.charAt(end)) < 0) {
                end++;
            }
            final String path = text.substring(0, end).strip();
            written.add(path.substring(path.lastIndexOf(':') + 1).strip());
        }
    }

    /**
     * Returns a node around the name.
     *
     * @param level how many nodes lie between the name and the node
     * @return the node, or {@code null} when there are not that many
     */
    @Nullable
    private SyntaxNode around(final int level) {
        SyntaxNode node = this.name == null ? null : this.name.parent();
        for (int index = 0; index < level && node != null; index++) {
            node = node.parent();
        }
        return node;
    }

    /**
     * Parses a text and finds the token of the name in it.
     *
     * @param at the caret, which knows how its file is read
     * @param text the text
     * @param offset the start of the name
     * @return the token, or {@code null} when the name is part of a comment or of a string
     */
    @Nullable
    private static SyntaxToken parse(@NotNull final LoadedCaret at, @NotNull final String text, final int offset) {
        final SyntaxToken token = XiniLanguage.of(at.document().level(),
                        at.document().options().withScriptStructure(ScriptStructure.STRUCTURED))
                .parse(SourceUnit.standalone(SourceText.of("completion", text)), at.context().cancellation())
                .tree().root().tokenAtOffset(offset + 1).right();
        return token != null && token.text().endsWith(NAME) ? token : null;
    }

    /**
     * Lists the brackets that are open in front of a token.
     *
     * @param name the token
     * @return the closing brackets, the innermost first
     */
    @NotNull
    private static String closing(@NotNull final SyntaxToken name) {
        final Deque<String> open = new ArrayDeque<>();
        for (SyntaxToken token = name.tree().root().firstToken(); token != null && !token.equals(name);
                token = token.nextToken()) {
            switch (XiniKind.of(token.kind())) {
                case L_PAREN -> open.push(")");
                case L_BRACKET -> open.push("]");
                case L_BRACE, SCRIPT_OPEN, INTERPOLATION_OPEN -> open.push("}");
                case TEMPLATE_START -> open.push("\"");
                case R_PAREN, R_BRACKET, R_BRACE, SCRIPT_CLOSE, INTERPOLATION_CLOSE, TEMPLATE_END -> open.poll();
                default -> {
                    // no bracket
                }
            }
        }
        return String.join("", open);
    }

    /**
     * Reads the place from the tree around the name.
     *
     * @param name the token at the caret
     * @return the place
     */
    @NotNull
    private static ScriptPlace classify(@NotNull final SyntaxToken name) {
        final SyntaxNode parent = name.parent();
        final SyntaxNode outer = parent == null ? null : parent.parent();
        if (outer == null) {
            return NONE;
        }
        if (isImport(name)) {
            return new ScriptPlace(Kind.USE, name);
        }
        final Kind kind = switch (XiniKind.of(parent.kind())) {
            case NAME_EXPR -> expression(name, parent, outer);
            case FIELD_EXPR, METHOD_CALL_EXPR -> Kind.MEMBER;
            case LITERAL_EXPR -> Kind.UNIT;
            case TYPE_REFERENCE -> is(outer, XiniKind.ERROR) ? Kind.NONE : Kind.TYPE;
            case NAME_PATTERN, BINDING_PATTERN -> isTested(parent) ? Kind.PATTERN : Kind.NONE;
            case FIELD_INIT, FIELD_PATTERN -> isStruct(outer) ? Kind.FIELD : Kind.NONE;
            case IMPL_DECL -> Kind.IMPL;
            case EXTERN_CAPABILITY_DECL -> Kind.EXTERN;
            case ERROR -> error(name, outer);
            default -> Kind.NONE;
        };
        return kind == Kind.NONE ? NONE : new ScriptPlace(kind, name);
    }

    /**
     * Reads the place of a name in an expression.
     *
     * @param name the token at the caret
     * @param parent the expression of the name
     * @param outer what holds the expression
     * @return the kind of the place
     */
    @NotNull
    private static Kind expression(@NotNull final SyntaxToken name, @NotNull final SyntaxNode parent,
                                   @NotNull final SyntaxNode outer) {
        final SyntaxToken before = before(name);
        if (is(outer, XiniKind.FOR_EXPR) && !is(before, XiniKind.IN)) {
            return Kind.IN;
        }
        if (is(before, XiniKind.COLON_COLON)) {
            return Kind.EXPRESSION;
        }
        SyntaxNode node = parent;
        while (node.parent() != null && !is(node.parent(), XiniKind.BLOCK_EXPR)
                && !is(node.parent(), XiniKind.SCRIPT_BODY)) {
            node = node.parent();
            if (node.range().start() != parent.range().start()) {
                return Kind.EXPRESSION;
            }
        }
        return is(before, XiniKind.EQUALS) ? Kind.EXPRESSION : Kind.STATEMENT;
    }

    /**
     * Reports whether a node names fields between braces.
     *
     * @param node the node, or {@code null}
     * @return whether it is a struct literal or the pattern of one
     */
    private static boolean isStruct(@Nullable final SyntaxNode node) {
        return is(node, XiniKind.STRUCT_EXPR) || is(node, XiniKind.STRUCT_PATTERN);
    }

    /**
     * Reports whether the fields between the braces give a value instead of building one.
     *
     * @return whether the caret stands in a pattern
     */
    boolean isTakenApart() {
        return is(this.around(1), XiniKind.STRUCT_PATTERN);
    }

    /**
     * Reports whether the name stands in the head of a control flow expression, in front of its block.
     *
     * @return whether a struct literal cannot stand here
     */
    boolean isHead() {
        for (SyntaxNode node = this.around(0); node != null && node.parent() != null; node = node.parent()) {
            if (ENCLOSURES.contains(XiniKind.of(node.kind()))) {
                return false;
            }
            if (HEADS.contains(XiniKind.of(node.parent().kind()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether the name stands in a {@code match}.
     *
     * @return whether a {@code match} is around it, where an arm can take every other value
     */
    boolean isInMatch() {
        return this.isIn(Set.of(XiniKind.MATCH_EXPR));
    }

    /**
     * Reports whether a pattern is compared with a value.
     *
     * @param pattern the pattern of the name
     * @return whether it stands in a {@code match} or behind {@code if let}, and not where every name is new
     */
    private static boolean isTested(@NotNull final SyntaxNode pattern) {
        SyntaxNode node = pattern;
        while (node != null && (XiniKindSets.SCRIPT_PATTERNS.contains(node.kind())
                || is(node, XiniKind.FIELD_PATTERN))) {
            node = node.parent();
        }
        return is(node, XiniKind.MATCH_ARM) || is(node, XiniKind.LET_CONDITION);
    }

    /**
     * Reads the place of a name that the parser could not use.
     *
     * @param name the token at the caret
     * @param outer what holds the error
     * @return the kind of the place
     */
    @NotNull
    private static Kind error(@NotNull final SyntaxToken name, @NotNull final SyntaxNode outer) {
        final SyntaxToken before = before(name);
        if (isElsePossible(before)) {
            return Kind.ELSE;
        }
        if (before == null || !ITEM_STARTS.contains(XiniKind.of(before.kind()))) {
            return Kind.NONE;
        }
        if (is(outer, XiniKind.IMPL_DECL)) {
            return Kind.METHOD;
        }
        return is(outer, XiniKind.SCRIPT_BODY) && is(outer.parent(), XiniKind.SCRIPT_BLOCK) ? Kind.ITEM : Kind.NONE;
    }

    /**
     * Reports whether an {@code else} can stand at the name.
     *
     * @return whether an {@code if} without one ends before the name
     */
    boolean isBehindIf() {
        return isElsePossible(before(this.name));
    }

    /**
     * Reports whether an {@code else} can follow a token.
     *
     * @param token the token
     * @return whether it closes the last block of an {@code if} that has no {@code else}
     */
    private static boolean isElsePossible(@Nullable final SyntaxToken token) {
        final SyntaxNode arm = is(token, XiniKind.R_BRACE) && token.parent() != null ? token.parent().parent() : null;
        return is(arm, XiniKind.IF_ARM) && arm.parent() != null
                && arm.parent().child(XiniKind.ELSE_ARM.kind()) == null && token.equals(arm.parent().lastToken());
    }

    /**
     * Reports whether a name stands in the path of a {@code use}.
     *
     * @param name the token at the caret
     * @return whether nothing but the start of a path stands between it and the {@code use}
     */
    private static boolean isImport(@NotNull final SyntaxToken name) {
        SyntaxToken token = before(name);
        while (is(token, XiniKind.DOT) || is(token, XiniKind.COLON_COLON)) {
            token = before(token);
            if (!is(token, XiniKind.IDENT)) {
                return false;
            }
            token = before(token);
        }
        return is(token, XiniKind.USE);
    }

    /**
     * Reads a path backwards.
     *
     * @param separator the separator behind the path
     * @return the path without blanks, empty when no name stands in front of the separator
     */
    @NotNull
    private static String path(@NotNull final SyntaxToken separator) {
        final Deque<String> parts = new ArrayDeque<>();
        SyntaxToken token = separator;
        while (is(token, XiniKind.DOT) || is(token, XiniKind.COLON_COLON)) {
            final SyntaxToken name = before(token);
            if (!is(name, XiniKind.IDENT)) {
                return "";
            }
            if (!parts.isEmpty()) {
                parts.push(token.text());
            }
            parts.push(name.text());
            token = before(name);
        }
        return String.join("", parts);
    }

    /**
     * Reports whether a part of the tree has a kind.
     *
     * @param element the part, or {@code null}
     * @param kind the kind
     * @return whether the part exists and has the kind
     */
    @Contract("null, _ -> false")
    private static boolean is(@Nullable final SyntaxElement element, @NotNull final XiniKind kind) {
        return element != null && XiniKind.of(element.kind()) == kind;
    }

    /**
     * Returns the token in front of another one.
     *
     * @param token the token, or {@code null}
     * @return the nearest token with a text, or {@code null}
     */
    @Nullable
    private static SyntaxToken before(@Nullable final SyntaxToken token) {
        SyntaxToken before = token == null ? null : token.previousToken();
        while (before != null && before.range().isEmpty()) {
            before = before.previousToken();
        }
        return before;
    }

    /**
     * Returns the token behind another one.
     *
     * @param token the token, or {@code null}
     * @return the nearest token with a text, or {@code null}
     */
    @Nullable
    private static SyntaxToken behind(@Nullable final SyntaxToken token) {
        SyntaxToken behind = token == null ? null : token.nextToken();
        while (behind != null && behind.range().isEmpty()) {
            behind = behind.nextToken();
        }
        return behind;
    }

    /**
     * What can stand at a caret in a script.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Kind {
        /**
         * Nothing that has a name already.
         */
        NONE,
        /**
         * An item of a script block.
         */
        ITEM,
        /**
         * A method of an {@code impl}.
         */
        METHOD,
        /**
         * The type of an {@code impl}.
         */
        IMPL,
        /**
         * What an {@code extern} asks the host for.
         */
        EXTERN,
        /**
         * A part of the path of a {@code use}.
         */
        USE,
        /**
         * A type.
         */
        TYPE,
        /**
         * A value.
         */
        EXPRESSION,
        /**
         * A statement or a value.
         */
        STATEMENT,
        /**
         * A pattern that is compared with a value.
         */
        PATTERN,
        /**
         * A member of the value before a dot.
         */
        MEMBER,
        /**
         * A field of a struct literal.
         */
        FIELD,
        /**
         * The unit of a number.
         */
        UNIT,
        /**
         * The {@code in} of a loop.
         */
        IN,
        /**
         * The {@code else} of an {@code if}.
         */
        ELSE
    }
}
