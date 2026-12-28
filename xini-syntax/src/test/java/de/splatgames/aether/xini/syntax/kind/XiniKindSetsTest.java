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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared category sets of XINI kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniKindSetsTest {

    @Test
    @DisplayName("trivia is exactly every trivia kind")
    void triviaIsExactlyTriviaKinds() {
        final List<XiniKind> computed = new ArrayList<>();
        for (final XiniKind constant : XiniKind.values()) {
            if (constant.spec().isTrivia()) {
                computed.add(constant);
            }
        }
        assertAll(
                () -> assertThat(XiniKindSets.TRIVIA.toList()).extracting(XiniKind::of)
                        .containsExactlyElementsOf(computed),
                () -> assertThat(XiniKindSets.TRIVIA.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.WHITESPACE, XiniKind.NEWLINE, XiniKind.BYTE_ORDER_MARK, XiniKind.EOF_CHARACTER,
                        XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT, XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT,
                        XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE));
    }

    @Test
    @DisplayName("comments are exactly every comment kind")
    void commentsAreExactlyCommentKinds() {
        final List<XiniKind> computed = new ArrayList<>();
        for (final XiniKind constant : XiniKind.values()) {
            if (constant.spec().isComment()) {
                computed.add(constant);
            }
        }
        assertAll(
                () -> assertThat(XiniKindSets.COMMENTS.toList()).extracting(XiniKind::of)
                        .containsExactlyElementsOf(computed),
                () -> assertThat(XiniKindSets.COMMENTS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT, XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT,
                        XiniKind.DOC_COMMENT, XiniKind.DOC_LINE, XiniKind.INNER_DOC_LINE));
    }

    @Test
    @DisplayName("modifier and string sets contain their literal categories")
    void modifierAndStringSetsAreLiteral() {
        assertAll(
                () -> assertThat(XiniKindSets.MODIFIERS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.READ_ONLY, XiniKind.VOLATILE, XiniKind.SECRET, XiniKind.FINAL, XiniKind.OPEN,
                        XiniKind.OVERRIDE, XiniKind.DEPRECATED, XiniKind.REQUIRED, XiniKind.LOCAL),
                () -> assertThat(XiniKindSets.STRINGS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK, XiniKind.RAW_TEXT_BLOCK));
    }

    @Test
    @DisplayName("directive sets contain exactly their keyword and node categories")
    void directiveSetsAreLiteral() {
        assertAll(
                () -> assertThat(XiniKindSets.DIRECTIVE_KEYWORDS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE,
                        XiniKind.KW_INCLUDE_OPTIONAL, XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE,
                        XiniKind.KW_UNDEF, XiniKind.KW_IF, XiniKind.KW_IFDEF, XiniKind.KW_IFNDEF,
                        XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ERROR,
                        XiniKind.KW_WARNING, XiniKind.KW_REGION, XiniKind.KW_ENDREGION,
                        XiniKind.KW_ELIFDEF, XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN, XiniKind.KW_PRAGMA,
                        XiniKind.KW_ONCE, XiniKind.KW_REQUIRE, XiniKind.KW_SCHEMA, XiniKind.KW_STRICT,
                        XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW, XiniKind.KW_UNSAFE),
                () -> assertThat(XiniKindSets.DIRECTIVES.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.XINI_DIRECTIVE, XiniKind.MODULE_DIRECTIVE, XiniKind.INCLUDE_DIRECTIVE,
                        XiniKind.SCRIPTS_DIRECTIVE, XiniKind.FEATURE_DIRECTIVE,
                        XiniKind.DEFINE_DIRECTIVE, XiniKind.UNDEF_DIRECTIVE,
                        XiniKind.ERROR_DIRECTIVE, XiniKind.WARNING_DIRECTIVE, XiniKind.REGION_DIRECTIVE,
                        XiniKind.ENDREGION_DIRECTIVE, XiniKind.RESERVED_DIRECTIVE));
    }

    @Test
    @DisplayName("conditional sets contain exactly their node categories")
    void conditionalSetsAreLiteral() {
        assertAll(
                () -> assertThat(XiniKindSets.CONDITIONAL_DIRECTIVES.toList())
                        .extracting(XiniKind::of).containsExactly(
                                XiniKind.IF_DIRECTIVE, XiniKind.ELIF_DIRECTIVE,
                                XiniKind.ELSE_DIRECTIVE, XiniKind.ENDIF_DIRECTIVE),
                () -> assertThat(XiniKindSets.CONDITIONAL_BRANCHES.toList())
                        .extracting(XiniKind::of).containsExactly(
                                XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH),
                () -> assertThat(XiniKindSets.CONDITION_EXPRESSIONS.toList())
                        .extracting(XiniKind::of).containsExactly(
                                XiniKind.BINARY_EXPR, XiniKind.PREFIX_EXPR, XiniKind.PAREN_EXPR,
                                XiniKind.LITERAL_EXPR, XiniKind.SYMBOL_REF, XiniKind.DEFINED_EXPR));
    }

    @Test
    @DisplayName("bracket sets contain the vocabulary openers and closers")
    void bracketSetsContainVocabularyPairs() {
        assertAll(
                () -> assertThat(XiniKindSets.OPEN_BRACKETS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.L_BRACKET, XiniKind.L_PAREN, XiniKind.L_BRACE, XiniKind.SCRIPT_OPEN,
                        XiniKind.INTERPOLATION_OPEN),
                () -> assertThat(XiniKindSets.CLOSE_BRACKETS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.R_BRACKET, XiniKind.R_PAREN, XiniKind.R_BRACE, XiniKind.SCRIPT_CLOSE,
                        XiniKind.INTERPOLATION_CLOSE),
                () -> assertThat(XiniKindSets.OPEN_BRACKETS.toList()).extracting(XiniKind::of)
                        .containsExactlyInAnyOrderElementsOf(XiniKind.VOCABULARY.brackets().stream()
                                .map(pair -> XiniKind.of(pair.open()))
                                .toList()),
                () -> assertThat(XiniKindSets.CLOSE_BRACKETS.toList()).extracting(XiniKind::of)
                        .containsExactlyInAnyOrderElementsOf(XiniKind.VOCABULARY.brackets().stream()
                                .map(pair -> XiniKind.of(pair.close()))
                                .toList()));
    }

    @Test
    @DisplayName("script sets contain their literal categories")
    void scriptSetsAreLiteral() {
        assertAll(
                () -> assertThat(XiniKindSets.ITEM_KEYWORDS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.KW_FN, XiniKind.KW_CHECK, XiniKind.KW_SCRIPT),
                () -> assertThat(XiniKindSets.NUMBER_LITERALS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL,
                        XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL),
                () -> assertThat(XiniKindSets.SCRIPT_COMMENTS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT, XiniKind.DOC_COMMENT),
                () -> assertThat(XiniKindSets.SCRIPT_KEYWORDS.toList()).hasSize(27),
                () -> assertThat(XiniKindSets.SCRIPT_EXPRESSIONS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.BINARY_EXPR, XiniKind.PREFIX_EXPR, XiniKind.PAREN_EXPR, XiniKind.LITERAL_EXPR,
                        XiniKind.TEMPLATE_EXPR, XiniKind.NAME_EXPR, XiniKind.ANCHOR_EXPR, XiniKind.TUPLE_EXPR,
                        XiniKind.LIST_EXPR, XiniKind.MAP_EXPR, XiniKind.STRUCT_EXPR, XiniKind.BLOCK_EXPR,
                        XiniKind.IF_EXPR, XiniKind.MATCH_EXPR, XiniKind.LOOP_EXPR, XiniKind.WHILE_EXPR,
                        XiniKind.FOR_EXPR, XiniKind.CLOSURE_EXPR, XiniKind.RETURN_EXPR, XiniKind.BREAK_EXPR,
                        XiniKind.CONTINUE_EXPR, XiniKind.FIELD_EXPR, XiniKind.METHOD_CALL_EXPR, XiniKind.CALL_EXPR,
                        XiniKind.INDEX_EXPR, XiniKind.TRY_EXPR),
                () -> assertThat(XiniKindSets.SCRIPT_PATTERNS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.WILDCARD_PATTERN, XiniKind.LITERAL_PATTERN, XiniKind.RANGE_PATTERN,
                        XiniKind.BINDING_PATTERN, XiniKind.NAME_PATTERN, XiniKind.TUPLE_STRUCT_PATTERN,
                        XiniKind.STRUCT_PATTERN, XiniKind.TUPLE_PATTERN, XiniKind.OR_PATTERN),
                () -> assertThat(XiniKindSets.SCRIPT_STATEMENTS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.EXPR_STMT, XiniKind.EMPTY_STMT, XiniKind.LET_STMT, XiniKind.ASSIGN_STMT),
                () -> assertThat(XiniKindSets.SCRIPT_ITEMS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.FN_DECL, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL,
                        XiniKind.TYPE_ALIAS_DECL, XiniKind.IMPL_DECL, XiniKind.USE_DECL,
                        XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL),
                () -> assertThat(XiniKindSets.SCRIPT_TYPES.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.TYPE_REFERENCE, XiniKind.TUPLE_TYPE, XiniKind.PAREN_TYPE, XiniKind.FUNCTION_TYPE),
                () -> assertThat(XiniKindSets.ASSIGNMENT_OPERATORS.toList()).extracting(XiniKind::of).containsExactly(
                        XiniKind.EQUALS, XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ,
                        XiniKind.SLASH_EQ, XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ,
                        XiniKind.CARET_EQ, XiniKind.SHL_EQ, XiniKind.SHR_EQ));
    }

    @Test
    @DisplayName("all shared sets belong to the XINI kind registry")
    void setsBelongToKindRegistry() {
        final List<KindSet> sets = List.of(
                XiniKindSets.TRIVIA, XiniKindSets.COMMENTS, XiniKindSets.MODIFIERS,
                XiniKindSets.STRINGS, XiniKindSets.OPEN_BRACKETS, XiniKindSets.CLOSE_BRACKETS,
                XiniKindSets.DIRECTIVE_KEYWORDS, XiniKindSets.DIRECTIVES, XiniKindSets.CONDITIONAL_DIRECTIVES,
                XiniKindSets.CONDITIONAL_BRANCHES, XiniKindSets.CONDITION_EXPRESSIONS, XiniKindSets.SCRIPT_KEYWORDS,
                XiniKindSets.ITEM_KEYWORDS, XiniKindSets.NUMBER_LITERALS, XiniKindSets.SCRIPT_COMMENTS,
                XiniKindSets.SCRIPT_EXPRESSIONS, XiniKindSets.SCRIPT_PATTERNS, XiniKindSets.SCRIPT_STATEMENTS,
                XiniKindSets.SCRIPT_ITEMS, XiniKindSets.SCRIPT_TYPES, XiniKindSets.ASSIGNMENT_OPERATORS);
        assertThat(sets).allSatisfy(set -> assertThat(set.registry()).isSameAs(XiniKind.KINDS.registry()));
    }
}
