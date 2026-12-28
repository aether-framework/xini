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

package de.splatgames.aether.xini.syntax.kind;

import de.splatgames.aether.nodes.kind.KindSet;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Provides registry-bound sets for common XINI syntax-kind categories.
 *
 * <p>{@link #TRIVIA} contains exactly every trivia kind and {@link #COMMENTS} exactly every comment kind. Every set
 * belongs to {@link XiniKind#KINDS}. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniKindSets {

    /**
     * Contains whitespace, newlines, retained file marks and all seven comment kinds.
     */
    @NotNull
    public static final KindSet TRIVIA = XiniKind.KINDS.setOf(
            XiniKind.WHITESPACE, XiniKind.NEWLINE, XiniKind.BYTE_ORDER_MARK, XiniKind.EOF_CHARACTER,
            XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT, XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT,
            XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE);

    /**
     * Contains hash, semicolon, line and block comments and the three forms of documentation comments.
     */
    @NotNull
    public static final KindSet COMMENTS = XiniKind.KINDS.setOf(
            XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT, XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT,
            XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE);

    /**
     * Contains all nine contextual modifier kinds.
     */
    @NotNull
    public static final KindSet MODIFIERS = XiniKind.KINDS.setOf(
            XiniKind.READ_ONLY, XiniKind.VOLATILE, XiniKind.SECRET, XiniKind.FINAL, XiniKind.OPEN,
            XiniKind.OVERRIDE, XiniKind.DEPRECATED, XiniKind.REQUIRED, XiniKind.LOCAL);

    /**
     * Contains the four quoted string forms.
     */
    @NotNull
    public static final KindSet STRINGS = XiniKind.KINDS.setOf(
            XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK, XiniKind.RAW_TEXT_BLOCK);

    /**
     * Contains the opening kinds of the vocabulary's five bracket pairs.
     */
    @NotNull
    public static final KindSet OPEN_BRACKETS = XiniKind.KINDS.setOf(
            XiniKind.L_PAREN, XiniKind.L_BRACKET, XiniKind.L_BRACE, XiniKind.SCRIPT_OPEN,
            XiniKind.INTERPOLATION_OPEN);

    /**
     * Contains the closing kinds of the vocabulary's five bracket pairs.
     */
    @NotNull
    public static final KindSet CLOSE_BRACKETS = XiniKind.KINDS.setOf(
            XiniKind.R_PAREN, XiniKind.R_BRACKET, XiniKind.R_BRACE, XiniKind.SCRIPT_CLOSE,
            XiniKind.INTERPOLATION_CLOSE);

    /**
     * Contains the twenty-seven reserved words of script mode.
     */
    @NotNull
    public static final KindSet SCRIPT_KEYWORDS = XiniKind.KINDS.setOf(
            XiniKind.LET, XiniKind.MUT, XiniKind.FN, XiniKind.STRUCT, XiniKind.ENUM, XiniKind.IMPL,
            XiniKind.CONST, XiniKind.TYPE, XiniKind.USE, XiniKind.EXTERN, XiniKind.PUB, XiniKind.AS,
            XiniKind.SELF, XiniKind.SUPER, XiniKind.ROOT, XiniKind.IF, XiniKind.ELSE, XiniKind.MATCH,
            XiniKind.LOOP, XiniKind.WHILE, XiniKind.FOR, XiniKind.IN, XiniKind.BREAK, XiniKind.CONTINUE,
            XiniKind.RETURN, XiniKind.TRUE, XiniKind.FALSE);

    /**
     * Contains every word that scripts reserve: the script keywords, the words held back for later versions and the
     * words that guide the evolution of the language. None of them can follow a dot or name a unit in a postfix form.
     */
    @NotNull
    public static final Set<String> SCRIPT_RESERVED_WORDS = reservedWords();

    /**
     * Contains the three contextual script-item keyword kinds emitted by the lexer.
     */
    @NotNull
    public static final KindSet ITEM_KEYWORDS = XiniKind.KINDS.setOf(
            XiniKind.KW_FN, XiniKind.KW_CHECK, XiniKind.KW_SCRIPT);

    /**
     * Contains every numeric literal kind emitted in script mode.
     */
    @NotNull
    public static final KindSet NUMBER_LITERALS = XiniKind.KINDS.setOf(
            XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL);

    /**
     * Contains all three comment kinds recognized in script mode.
     */
    @NotNull
    public static final KindSet SCRIPT_COMMENTS = XiniKind.KINDS.setOf(
            XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT, XiniKind.DOC_COMMENT);

    /**
     * Contains all directive keyword tokens in canonical language-version order.
     */
    @NotNull
    public static final KindSet DIRECTIVE_KEYWORDS = XiniKind.KINDS.setOf(
            XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
            XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF, XiniKind.KW_IFDEF,
            XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ERROR,
            XiniKind.KW_WARNING, XiniKind.KW_REGION, XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF,
            XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN, XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE,
            XiniKind.KW_SCHEMA, XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW,
            XiniKind.KW_UNSAFE);

    /**
     * Contains every directive node kind, excluding the containing header node.
     */
    @NotNull
    public static final KindSet DIRECTIVES = XiniKind.KINDS.setOf(
            XiniKind.XINI_DIRECTIVE, XiniKind.MODULE_DIRECTIVE, XiniKind.INCLUDE_DIRECTIVE,
            XiniKind.SCRIPTS_DIRECTIVE, XiniKind.FEATURE_DIRECTIVE, XiniKind.DEFINE_DIRECTIVE,
            XiniKind.UNDEF_DIRECTIVE, XiniKind.ERROR_DIRECTIVE, XiniKind.WARNING_DIRECTIVE, XiniKind.REGION_DIRECTIVE,
            XiniKind.ENDREGION_DIRECTIVE, XiniKind.RESERVED_DIRECTIVE);

    /**
     * Contains the four conditional directive node kinds.
     */
    @NotNull
    public static final KindSet CONDITIONAL_DIRECTIVES = XiniKind.KINDS.setOf(
            XiniKind.IF_DIRECTIVE, XiniKind.ELIF_DIRECTIVE, XiniKind.ELSE_DIRECTIVE,
            XiniKind.ENDIF_DIRECTIVE);

    /**
     * Contains the three conditional branch node kinds.
     */
    @NotNull
    public static final KindSet CONDITIONAL_BRANCHES = XiniKind.KINDS.setOf(
            XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH);

    /**
     * Contains the six complete condition expression node kinds.
     */
    @NotNull
    public static final KindSet CONDITION_EXPRESSIONS = XiniKind.KINDS.setOf(
            XiniKind.BINARY_EXPR, XiniKind.PREFIX_EXPR, XiniKind.PAREN_EXPR,
            XiniKind.LITERAL_EXPR, XiniKind.SYMBOL_REF, XiniKind.DEFINED_EXPR);

    /**
     * Contains every complete script expression node kind.
     *
     * <p>The range helper used only in a {@code for} head is deliberately absent. Recovery nodes are likewise not
     * members, so a caller can distinguish an accepted expression from malformed syntax. Iteration follows ascending
     * kind-id order, as every {@link KindSet} does.
     */
    @NotNull
    public static final KindSet SCRIPT_EXPRESSIONS = XiniKind.KINDS.setOf(
            XiniKind.BINARY_EXPR, XiniKind.PREFIX_EXPR, XiniKind.PAREN_EXPR, XiniKind.LITERAL_EXPR,
            XiniKind.TEMPLATE_EXPR, XiniKind.NAME_EXPR, XiniKind.ANCHOR_EXPR, XiniKind.TUPLE_EXPR,
            XiniKind.LIST_EXPR, XiniKind.MAP_EXPR, XiniKind.STRUCT_EXPR, XiniKind.BLOCK_EXPR,
            XiniKind.IF_EXPR, XiniKind.MATCH_EXPR, XiniKind.LOOP_EXPR, XiniKind.WHILE_EXPR,
            XiniKind.FOR_EXPR, XiniKind.CLOSURE_EXPR, XiniKind.RETURN_EXPR, XiniKind.BREAK_EXPR,
            XiniKind.CONTINUE_EXPR, XiniKind.FIELD_EXPR, XiniKind.METHOD_CALL_EXPR, XiniKind.CALL_EXPR,
            XiniKind.INDEX_EXPR, XiniKind.TRY_EXPR);

    /**
     * Contains every complete script pattern node kind.
     *
     * <p>A field pattern is a component of a struct pattern rather than a pattern accepted by itself.
     */
    @NotNull
    public static final KindSet SCRIPT_PATTERNS = XiniKind.KINDS.setOf(
            XiniKind.WILDCARD_PATTERN, XiniKind.LITERAL_PATTERN, XiniKind.RANGE_PATTERN,
            XiniKind.BINDING_PATTERN, XiniKind.NAME_PATTERN, XiniKind.TUPLE_STRUCT_PATTERN,
            XiniKind.STRUCT_PATTERN, XiniKind.TUPLE_PATTERN, XiniKind.OR_PATTERN);

    /**
     * Contains every complete script statement node kind.
     */
    @NotNull
    public static final KindSet SCRIPT_STATEMENTS = XiniKind.KINDS.setOf(
            XiniKind.LET_STMT, XiniKind.ASSIGN_STMT, XiniKind.EXPR_STMT, XiniKind.EMPTY_STMT);

    /**
     * Contains every declaration accepted directly inside a script item block.
     */
    @NotNull
    public static final KindSet SCRIPT_ITEMS = XiniKind.KINDS.setOf(
            XiniKind.FN_DECL, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL,
            XiniKind.TYPE_ALIAS_DECL, XiniKind.IMPL_DECL, XiniKind.USE_DECL,
            XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL);

    /**
     * Contains every complete script type node kind.
     */
    @NotNull
    public static final KindSet SCRIPT_TYPES = XiniKind.KINDS.setOf(
            XiniKind.TYPE_REFERENCE, XiniKind.TUPLE_TYPE, XiniKind.PAREN_TYPE, XiniKind.FUNCTION_TYPE);

    /**
     * Contains every assignment operator accepted by a script statement.
     */
    @NotNull
    public static final KindSet ASSIGNMENT_OPERATORS = XiniKind.KINDS.setOf(
            XiniKind.EQUALS, XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ,
            XiniKind.SLASH_EQ, XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ,
            XiniKind.CARET_EQ, XiniKind.SHL_EQ, XiniKind.SHR_EQ);

    /**
     * Prevents instantiation of the constants-only namespace.
     */
    private XiniKindSets() {
    }

    /**
     * Collects the reserved words of scripts.
     *
     * @return the fixed texts of the script keywords, the later words and the guide words
     */
    @NotNull
    private static Set<String> reservedWords() {
        final Set<String> result = new HashSet<>();
        for (final XiniKind kind : XiniKind.values()) {
            final String text = kind.spec().fixedText();
            if (text != null && SCRIPT_KEYWORDS.contains(kind.kind())) {
                result.add(text);
            }
        }
        result.addAll(List.of("trait", "where", "dyn", "mod", "static", "async", "await", "yield", "macro", "try",
                "catch", "throw", "hook", "on", "action", "priv", "crate"));
        result.addAll(List.of("null", "nil", "var", "val", "new", "class", "interface", "void", "ref", "move",
                "unsafe", "byte", "short"));
        return Set.copyOf(result);
    }
}
