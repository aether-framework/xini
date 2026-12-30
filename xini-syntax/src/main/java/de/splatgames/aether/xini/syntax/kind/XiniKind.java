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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares the token and node vocabulary shared by all XINI frontend phases.
 *
 * <p>{@link #VOCABULARY} is the XINI language vocabulary supplied to tokenizers, parsers and language builders. Its
 * pairs are parentheses, square brackets, curly brackets and script delimiters, in that order. The derived
 * {@code KINDS.vocabulary()} is a different object without the script pair and is not the language vocabulary.
 *
 * <p>Modifier kinds are contextual: a lexer emits key text and a parser re-kinds that text when grammar position makes
 * it a modifier. {@link #SCRIPT_CLOSE} is spelled as a right curly bracket but has no fixed text because
 * {@link #R_BRACE} owns that fixed spelling. Kind identifiers follow declaration order, can change when vocabulary
 * grows and must not be persisted. A {@link #STRAY_TEXT} token carries no lexer diagnostic because the parser reports
 * it in context; an {@link #ERROR_TOKEN} always carries the diagnostic that caused lexical recovery. A directive
 * keyword token contains both the number sign and its reserved name. {@link #KW_OPEN} names the reserved directive and
 * is distinct from the {@link #OPEN} modifier. Exactly one kind has each vocabulary role: {@link #EOF},
 * {@link #ERROR_TOKEN} and {@link #ERROR}.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Usage</h2>
 * A kind from another registry maps to {@code null}, which permits an exhaustive switch after a foreign-kind check.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=kindSwitch :
 * final XiniKind constant = XiniKind.of(kind);
 * return constant == null ? "foreign" : switch (constant) {
 *     case READ_ONLY, VOLATILE -> "modifier";
 *     default -> "other";
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <p>Enum constants, specifications, the registry binding and the vocabulary are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniKind implements KindDeclaration {

    // Structure

    /**
     * Marks the virtual end of a file.
     */
    EOF(KindSpec.eof()),
    /**
     * Marks source text that a lexer could not process and always carries a lexer diagnostic.
     */
    ERROR_TOKEN(KindSpec.errorToken()),
    /**
     * Marks a syntax node created for recovery.
     */
    ERROR(KindSpec.errorNode()),

    // Trivia

    /**
     * Marks horizontal blank trivia.
     */
    WHITESPACE(KindSpec.trivia()),
    /**
     * Marks one profile-independent line terminator.
     */
    NEWLINE(KindSpec.trivia()),
    /**
     * Marks an initial byte-order mark retained in decoded source text.
     */
    BYTE_ORDER_MARK(KindSpec.trivia().withDisplay("byte-order mark")),
    /**
     * Marks a trailing U+001A end-of-file character.
     */
    EOF_CHARACTER(KindSpec.trivia().withDisplay("end-of-file character")),
    /**
     * Marks a full-line or inline hash comment.
     */
    HASH_COMMENT(KindSpec.comment()),
    /**
     * Marks a full-line or inline semicolon comment.
     */
    SEMI_COMMENT(KindSpec.comment()),
    /**
     * Marks a script line comment.
     */
    LINE_COMMENT(KindSpec.comment()),
    /**
     * Marks a script block comment.
     */
    BLOCK_COMMENT(KindSpec.comment()),

    // Punctuation

    /**
     * Marks {@code [}.
     */
    L_BRACKET(KindSpec.fixed("[")),
    /**
     * Marks {@code ]}.
     */
    R_BRACKET(KindSpec.fixed("]")),
    /**
     * Marks {@code (}.
     */
    L_PAREN(KindSpec.fixed("(")),
    /**
     * Marks {@code )}.
     */
    R_PAREN(KindSpec.fixed(")")),
    /**
     * Marks the left curly bracket.
     */
    L_BRACE(KindSpec.fixed("{")),
    /**
     * Marks the right curly bracket.
     */
    R_BRACE(KindSpec.fixed("}")),
    /**
     * Marks {@code .}.
     */
    DOT(KindSpec.fixed(".")),
    /**
     * Marks {@code ,}.
     */
    COMMA(KindSpec.fixed(",")),
    /**
     * Marks {@code =}.
     */
    EQUALS(KindSpec.fixed("=")),
    /**
     * Marks {@code :}.
     */
    COLON(KindSpec.fixed(":")),

    // Text tokens

    /**
     * Marks the text of an entry key.
     */
    KEY_TEXT(KindSpec.token().withDisplay("key")),
    /**
     * Marks the text of a section name.
     */
    SECTION_TEXT(KindSpec.token().withDisplay("section name")),
    /**
     * Marks an unquoted value.
     */
    BARE_VALUE(KindSpec.token().withDisplay("value")),
    /**
     * Marks text that is invalid in its line position and awaits a parser diagnostic.
     */
    STRAY_TEXT(KindSpec.token().withDisplay("text")),
    /**
     * Marks a double-quoted string.
     */
    STRING(KindSpec.token()),
    /**
     * Marks a single-quoted raw string.
     */
    RAW_STRING(KindSpec.token()),
    /**
     * Marks a triple-double-quoted text block.
     */
    TEXT_BLOCK(KindSpec.token()),
    /**
     * Marks a triple-single-quoted raw text block.
     */
    RAW_TEXT_BLOCK(KindSpec.token()),

    // Script delimiters

    /**
     * Marks the two-character script opener.
     */
    SCRIPT_OPEN(KindSpec.fixed("${")),
    /**
     * Marks the right curly bracket that closes script mode.
     */
    SCRIPT_CLOSE(KindSpec.token().withDisplay("`}`")),

    // Type syntax

    /**
     * Marks an identifier in type syntax.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),
    /**
     * Marks {@code <}.
     */
    LT(KindSpec.fixed("<")),
    /**
     * Marks {@code >}.
     */
    GT(KindSpec.fixed(">")),
    /**
     * Marks {@code ?}.
     */
    QUESTION(KindSpec.fixed("?")),
    /**
     * Marks {@code ->}.
     */
    ARROW(KindSpec.fixed("->")),
    /**
     * Marks {@code ::}.
     */
    COLON_COLON(KindSpec.fixed("::")),

    // Script punctuation and operators

    /**
     * Marks a script statement terminator.
     */
    SEMI(KindSpec.fixed(";")),
    /**
     * Marks a script attribute prefix.
     */
    AT(KindSpec.fixed("@")),
    /**
     * Marks the stand-alone underscore pattern.
     */
    UNDERSCORE(KindSpec.fixed("_")),
    /**
     * Marks an exclusive range operator.
     */
    DOT_DOT(KindSpec.fixed("..")),
    /**
     * Marks an inclusive range operator.
     */
    DOT_DOT_EQ(KindSpec.fixed("..=")),
    /**
     * Marks a fat arrow.
     */
    FAT_ARROW(KindSpec.fixed("=>")),
    /**
     * Marks equality comparison.
     */
    EQ_EQ(KindSpec.fixed("==")),
    /**
     * Marks inequality comparison.
     */
    BANG_EQ(KindSpec.fixed("!=")),
    /**
     * Marks less-than-or-equal comparison.
     */
    LT_EQ(KindSpec.fixed("<=")),
    /**
     * Marks addition.
     */
    PLUS(KindSpec.fixed("+")),
    /**
     * Marks subtraction or negation.
     */
    MINUS(KindSpec.fixed("-")),
    /**
     * Marks multiplication.
     */
    STAR(KindSpec.fixed("*")),
    /**
     * Marks division.
     */
    SLASH(KindSpec.fixed("/")),
    /**
     * Marks remainder.
     */
    PERCENT(KindSpec.fixed("%")),
    /**
     * Marks wrapping addition.
     */
    PLUS_PERCENT(KindSpec.fixed("+%")),
    /**
     * Marks wrapping subtraction.
     */
    MINUS_PERCENT(KindSpec.fixed("-%")),
    /**
     * Marks wrapping multiplication.
     */
    STAR_PERCENT(KindSpec.fixed("*%")),
    /**
     * Marks saturating addition.
     */
    PLUS_PIPE(KindSpec.fixed("+|")),
    /**
     * Marks saturating subtraction.
     */
    MINUS_PIPE(KindSpec.fixed("-|")),
    /**
     * Marks saturating multiplication.
     */
    STAR_PIPE(KindSpec.fixed("*|")),
    /**
     * Marks bitwise conjunction or a borrow prefix.
     */
    AMP(KindSpec.fixed("&")),
    /**
     * Marks bitwise disjunction or closure punctuation.
     */
    PIPE(KindSpec.fixed("|")),
    /**
     * Marks bitwise exclusive disjunction.
     */
    CARET(KindSpec.fixed("^")),
    /**
     * Marks logical negation.
     */
    BANG(KindSpec.fixed("!")),
    /**
     * Marks a left shift.
     */
    SHL(KindSpec.fixed("<<")),
    /**
     * Marks logical conjunction.
     */
    AMP_AMP(KindSpec.fixed("&&")),
    /**
     * Marks logical disjunction.
     */
    PIPE_PIPE(KindSpec.fixed("||")),
    /**
     * Marks null coalescing.
     */
    QUESTION_QUESTION(KindSpec.fixed("??")),
    /**
     * Marks addition assignment.
     */
    PLUS_EQ(KindSpec.fixed("+=")),
    /**
     * Marks subtraction assignment.
     */
    MINUS_EQ(KindSpec.fixed("-=")),
    /**
     * Marks multiplication assignment.
     */
    STAR_EQ(KindSpec.fixed("*=")),
    /**
     * Marks division assignment.
     */
    SLASH_EQ(KindSpec.fixed("/=")),
    /**
     * Marks remainder assignment.
     */
    PERCENT_EQ(KindSpec.fixed("%=")),
    /**
     * Marks bitwise conjunction assignment.
     */
    AMP_EQ(KindSpec.fixed("&=")),
    /**
     * Marks bitwise disjunction assignment.
     */
    PIPE_EQ(KindSpec.fixed("|=")),
    /**
     * Marks bitwise exclusive-disjunction assignment.
     */
    CARET_EQ(KindSpec.fixed("^=")),
    /**
     * Marks left-shift assignment.
     */
    SHL_EQ(KindSpec.fixed("<<=")),
    /**
     * Marks the synthetic greater-than-or-equal operator built from joint source tokens.
     */
    GT_EQ(KindSpec.fixed(">=")),
    /**
     * Marks the synthetic right-shift operator built from joint source tokens.
     */
    SHR(KindSpec.fixed(">>")),
    /**
     * Marks the synthetic right-shift assignment built from joint source tokens.
     */
    SHR_EQ(KindSpec.fixed(">>=")),

    // Script literals and templates

    /**
     * Marks a script integer literal.
     */
    INT_LITERAL(KindSpec.token().withDisplay("integer")),
    /**
     * Marks a script floating-point literal.
     */
    FLOAT_LITERAL(KindSpec.token().withDisplay("number")),
    /**
     * Marks a script duration literal.
     */
    DURATION_LITERAL(KindSpec.token().withDisplay("duration")),
    /**
     * Marks a script size literal.
     */
    SIZE_LITERAL(KindSpec.token().withDisplay("size")),
    /**
     * Marks a quantity-shaped script literal.
     */
    UNIT_LITERAL(KindSpec.token().withDisplay("unit literal")),
    /**
     * Marks the opening delimiter of an interpolating string.
     */
    TEMPLATE_START(KindSpec.token().withDisplay("string")),
    /**
     * Marks literal text inside an interpolating string.
     */
    TEMPLATE_TEXT(KindSpec.token().withDisplay("string text")),
    /**
     * Marks the closing delimiter of an interpolating string.
     */
    TEMPLATE_END(KindSpec.token().withDisplay("end of string")),
    /**
     * Marks an interpolation opener inside a script template.
     */
    INTERPOLATION_OPEN(KindSpec.fixed("\\{")),
    /**
     * Marks the right curly bracket that closes interpolation.
     */
    INTERPOLATION_CLOSE(KindSpec.token().withDisplay("`}`")),
    /**
     * Marks a script documentation comment.
     */
    DOC_COMMENT(KindSpec.docComment()),
    /**
     * Marks a documentation line before a declaration of a configuration file.
     *
     * @since 0.2.0
     */
    DOC_LINE(KindSpec.docComment()),
    /**
     * Marks a line of the file documentation in the header of a configuration file.
     *
     * @since 0.2.0
     */
    INNER_DOC_LINE(KindSpec.docComment()),

    // Item keywords

    /**
     * Marks {@code fn} when it starts a function item.
     */
    KW_FN(KindSpec.token().withDisplay("`fn`")),
    /**
     * Marks {@code check} when it starts a check item.
     */
    KW_CHECK(KindSpec.token().withDisplay("`check`")),
    /**
     * Marks {@code script} when it starts a script block.
     */
    KW_SCRIPT(KindSpec.token().withDisplay("`script`")),
    /**
     * Marks {@code mut} when the parser associates it with a function item.
     */
    KW_MUT(KindSpec.contextual("mut")),
    /**
     * Marks {@code unit} where a unit-declaration head follows.
     */
    KW_UNIT(KindSpec.token().withDisplay("`unit`")),
    /**
     * Marks {@code pub} directly before the {@code unit} of a public unit declaration.
     */
    KW_PUB(KindSpec.token().withDisplay("`pub`")),

    // Script keywords

    /**
     * Marks the reserved word {@code let}.
     */
    LET(KindSpec.keyword("let")),
    /**
     * Marks the reserved word {@code mut}.
     */
    MUT(KindSpec.keyword("mut")),
    /**
     * Marks the reserved word {@code fn}.
     */
    FN(KindSpec.keyword("fn")),
    /**
     * Marks the reserved word {@code struct}.
     */
    STRUCT(KindSpec.keyword("struct")),
    /**
     * Marks the reserved word {@code enum}.
     */
    ENUM(KindSpec.keyword("enum")),
    /**
     * Marks the reserved word {@code impl}.
     */
    IMPL(KindSpec.keyword("impl")),
    /**
     * Marks the reserved word {@code const}.
     */
    CONST(KindSpec.keyword("const")),
    /**
     * Marks the reserved word {@code type}.
     */
    TYPE(KindSpec.keyword("type")),
    /**
     * Marks the reserved word {@code use}.
     */
    USE(KindSpec.keyword("use")),
    /**
     * Marks the reserved word {@code extern}.
     */
    EXTERN(KindSpec.keyword("extern")),
    /**
     * Marks the reserved word {@code pub}.
     */
    PUB(KindSpec.keyword("pub")),
    /**
     * Marks the reserved word {@code as}.
     */
    AS(KindSpec.keyword("as")),
    /**
     * Marks the reserved word {@code self}.
     */
    SELF(KindSpec.keyword("self")),
    /**
     * Marks the reserved word {@code super}.
     */
    SUPER(KindSpec.keyword("super")),
    /**
     * Marks the reserved word {@code root}.
     */
    ROOT(KindSpec.keyword("root")),
    /**
     * Marks the reserved word {@code if}.
     */
    IF(KindSpec.keyword("if")),
    /**
     * Marks the reserved word {@code else}.
     */
    ELSE(KindSpec.keyword("else")),
    /**
     * Marks the reserved word {@code match}.
     */
    MATCH(KindSpec.keyword("match")),
    /**
     * Marks the reserved word {@code loop}.
     */
    LOOP(KindSpec.keyword("loop")),
    /**
     * Marks the reserved word {@code while}.
     */
    WHILE(KindSpec.keyword("while")),
    /**
     * Marks the reserved word {@code for}.
     */
    FOR(KindSpec.keyword("for")),
    /**
     * Marks the reserved word {@code in}.
     */
    IN(KindSpec.keyword("in")),
    /**
     * Marks the reserved word {@code break}.
     */
    BREAK(KindSpec.keyword("break")),
    /**
     * Marks the reserved word {@code continue}.
     */
    CONTINUE(KindSpec.keyword("continue")),
    /**
     * Marks the reserved word {@code return}.
     */
    RETURN(KindSpec.keyword("return")),
    /**
     * Marks the reserved word {@code true}.
     */
    TRUE(KindSpec.keyword("true")),
    /**
     * Marks the reserved word {@code false}.
     */
    FALSE(KindSpec.keyword("false")),

    // Modifiers

    /**
     * Marks the contextual {@code read-only} modifier.
     */
    READ_ONLY(KindSpec.contextual("read-only")),
    /**
     * Marks the contextual {@code volatile} modifier.
     */
    VOLATILE(KindSpec.contextual("volatile")),
    /**
     * Marks the contextual {@code secret} modifier.
     */
    SECRET(KindSpec.contextual("secret")),
    /**
     * Marks the contextual {@code final} modifier.
     */
    FINAL(KindSpec.contextual("final")),
    /**
     * Marks the contextual {@code open} modifier.
     */
    OPEN(KindSpec.contextual("open")),
    /**
     * Marks the contextual {@code override} modifier.
     */
    OVERRIDE(KindSpec.contextual("override")),
    /**
     * Marks the contextual {@code deprecated} modifier.
     */
    DEPRECATED(KindSpec.contextual("deprecated")),
    /**
     * Marks the contextual {@code required} modifier.
     */
    REQUIRED(KindSpec.contextual("required")),
    /**
     * Marks the contextual {@code local} modifier.
     */
    LOCAL(KindSpec.contextual("local")),

    // Directive tokens

    /**
     * Marks the {@code #xini} directive keyword.
     */
    KW_XINI(KindSpec.fixed("#xini")),
    /**
     * Marks the {@code #module} directive keyword.
     */
    KW_MODULE(KindSpec.fixed("#module")),
    /**
     * Marks the {@code #include} directive keyword.
     */
    KW_INCLUDE(KindSpec.fixed("#include")),
    /**
     * Marks the {@code #include?} directive keyword.
     */
    KW_INCLUDE_OPTIONAL(KindSpec.fixed("#include?")),
    /**
     * Marks the {@code #scripts} directive keyword.
     */
    KW_SCRIPTS(KindSpec.fixed("#scripts")),
    /**
     * Marks the {@code #define} directive keyword.
     */
    KW_DEFINE(KindSpec.fixed("#define")),
    /**
     * Marks the {@code #undef} directive keyword.
     */
    KW_UNDEF(KindSpec.fixed("#undef")),
    /**
     * Marks the {@code #if} directive keyword.
     */
    KW_IF(KindSpec.fixed("#if")),
    /**
     * Marks the {@code #ifdef} directive keyword.
     */
    KW_IFDEF(KindSpec.fixed("#ifdef")),
    /**
     * Marks the {@code #ifndef} directive keyword.
     */
    KW_IFNDEF(KindSpec.fixed("#ifndef")),
    /**
     * Marks the {@code #elif} directive keyword.
     */
    KW_ELIF(KindSpec.fixed("#elif")),
    /**
     * Marks the {@code #else} directive keyword.
     */
    KW_ELSE(KindSpec.fixed("#else")),
    /**
     * Marks the {@code #endif} directive keyword.
     */
    KW_ENDIF(KindSpec.fixed("#endif")),
    /**
     * Marks the {@code #error} directive keyword.
     */
    KW_ERROR(KindSpec.fixed("#error")),
    /**
     * Marks the {@code #warning} directive keyword.
     */
    KW_WARNING(KindSpec.fixed("#warning")),
    /**
     * Marks the {@code #region} directive keyword.
     */
    KW_REGION(KindSpec.fixed("#region")),
    /**
     * Marks the {@code #endregion} directive keyword.
     */
    KW_ENDREGION(KindSpec.fixed("#endregion")),
    /**
     * Marks the reserved {@code #elifdef} directive keyword.
     */
    KW_ELIFDEF(KindSpec.fixed("#elifdef")),
    /**
     * Marks the reserved {@code #elifndef} directive keyword.
     */
    KW_ELIFNDEF(KindSpec.fixed("#elifndef")),
    /**
     * Marks the reserved {@code #open} directive keyword, distinct from the {@link #OPEN} modifier.
     */
    KW_OPEN(KindSpec.fixed("#open")),
    /**
     * Marks the reserved {@code #pragma} directive keyword.
     */
    KW_PRAGMA(KindSpec.fixed("#pragma")),
    /**
     * Marks the reserved {@code #once} directive keyword.
     */
    KW_ONCE(KindSpec.fixed("#once")),
    /**
     * Marks the reserved {@code #require} directive keyword.
     */
    KW_REQUIRE(KindSpec.fixed("#require")),
    /**
     * Marks the reserved {@code #schema} directive keyword.
     */
    KW_SCHEMA(KindSpec.fixed("#schema")),
    /**
     * Marks the reserved {@code #strict} directive keyword.
     */
    KW_STRICT(KindSpec.fixed("#strict")),
    /**
     * Marks the reserved {@code #feature} directive keyword.
     */
    KW_FEATURE(KindSpec.fixed("#feature")),
    /**
     * Marks the reserved {@code #preview} directive keyword.
     */
    KW_PREVIEW(KindSpec.fixed("#preview")),
    /**
     * Marks the reserved {@code #unsafe} directive keyword.
     */
    KW_UNSAFE(KindSpec.fixed("#unsafe")),
    /**
     * Marks one directive argument, including a region label that retains interior blanks.
     */
    DIRECTIVE_ARGUMENT(KindSpec.token().withDisplay("directive argument")),

    // Nodes

    /**
     * Marks the root node of one file.
     */
    FILE(KindSpec.node()),
    /**
     * Marks entries before the first section header.
     */
    ROOT_SECTION(KindSpec.node()),
    /**
     * Marks one section header and its following entries.
     */
    SECTION(KindSpec.node()),
    /**
     * Marks the header line of a section.
     */
    SECTION_HEADER(KindSpec.node()),
    /**
     * Marks one key and its optional delimiter and value.
     */
    ENTRY(KindSpec.node()),
    /**
     * Marks a value written without structural XINI delimiters.
     */
    PLAIN_VALUE(KindSpec.node()),
    /**
     * Marks one continuation line of an INI value under a profile with continuation.
     */
    VALUE_CONTINUATION(KindSpec.node()),
    /**
     * Marks the modifiers attached to one entry or section header.
     */
    MODIFIER_LIST(KindSpec.node()),
    /**
     * Marks one contextual modifier and its optional argument list.
     */
    MODIFIER(KindSpec.node()),
    /**
     * Marks one quoted target or dotted module name in a modifier.
     */
    MODIFIER_ARGUMENT(KindSpec.node()),
    /**
     * Marks the segment sequence of an entry key.
     */
    KEY_PATH(KindSpec.node()),
    /**
     * Marks the segment sequence of a section name.
     */
    SECTION_PATH(KindSpec.node()),
    /**
     * Marks the colon and type reference attached to an entry.
     */
    TYPE_ANNOTATION(KindSpec.node()),
    /**
     * Marks one qualified, parameterized and optionally nullable type reference.
     */
    TYPE_REFERENCE(KindSpec.node()),
    /**
     * Marks the module qualifier of a type reference.
     */
    TYPE_QUALIFIER(KindSpec.node()),
    /**
     * Marks the angle-bracketed arguments of a type reference.
     */
    TYPE_ARGUMENTS(KindSpec.node()),
    /**
     * Marks one of the four quoted string value forms.
     */
    STRING_VALUE(KindSpec.node()),
    /**
     * Marks a square-bracketed list value.
     */
    LIST_VALUE(KindSpec.node()),
    /**
     * Marks a curly-bracketed map value.
     */
    MAP_VALUE(KindSpec.node()),
    /**
     * Marks one key, delimiter and value in a map.
     */
    MAP_ENTRY(KindSpec.node()),

    // Unit declaration nodes

    /**
     * Marks one unit declaration with its head and unit list.
     */
    UNIT_DECLARATION(KindSpec.node()),
    /**
     * Marks the braced list of unit definitions.
     */
    UNIT_LIST(KindSpec.node()),
    /**
     * Marks one unit name, delimiter and factor.
     */
    UNIT_ENTRY(KindSpec.node()),

    // Directive nodes

    /**
     * Marks the leading collection of directive lines.
     */
    HEADER(KindSpec.node()),
    /**
     * Marks one {@code #xini} directive.
     */
    XINI_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #module} directive.
     */
    MODULE_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one required or optional include directive.
     */
    INCLUDE_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #scripts} directive.
     */
    SCRIPTS_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #feature} directive.
     *
     * @since 0.2.0
     */
    FEATURE_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #define} directive.
     */
    DEFINE_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #undef} directive.
     */
    UNDEF_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #error} directive.
     */
    ERROR_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #warning} directive.
     */
    WARNING_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #region} directive.
     */
    REGION_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one {@code #endregion} directive.
     */
    ENDREGION_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one reserved directive that has no function.
     */
    RESERVED_DIRECTIVE(KindSpec.node()),
    /**
     * Marks one complete conditional group.
     */
    CONDITIONAL_GROUP(KindSpec.node()),
    /**
     * Marks the initial branch of a conditional group.
     */
    IF_BRANCH(KindSpec.node()),
    /**
     * Marks an additional conditional branch.
     */
    ELIF_BRANCH(KindSpec.node()),
    /**
     * Marks the fallback branch of a conditional group.
     */
    ELSE_BRANCH(KindSpec.node()),
    /**
     * Marks an {@code #if}, {@code #ifdef} or {@code #ifndef} line.
     */
    IF_DIRECTIVE(KindSpec.node()),
    /**
     * Marks an {@code #elif} line.
     */
    ELIF_DIRECTIVE(KindSpec.node()),
    /**
     * Marks an {@code #else} line.
     */
    ELSE_DIRECTIVE(KindSpec.node()),
    /**
     * Marks an {@code #endif} line.
     */
    ENDIF_DIRECTIVE(KindSpec.node()),
    /**
     * Marks the expression carried by an {@code #if} or {@code #elif} line.
     */
    CONDITION(KindSpec.node()),
    /**
     * Marks a binary condition expression.
     */
    BINARY_EXPR(KindSpec.node()),
    /**
     * Marks a prefix condition expression.
     */
    PREFIX_EXPR(KindSpec.node()),
    /**
     * Marks a parenthesized condition expression.
     */
    PAREN_EXPR(KindSpec.node()),
    /**
     * Marks a literal condition expression.
     */
    LITERAL_EXPR(KindSpec.node()),
    /**
     * Marks a dotted symbol reference in a condition.
     */
    SYMBOL_REF(KindSpec.node()),
    /**
     * Marks a {@code defined(...)} condition expression.
     */
    DEFINED_EXPR(KindSpec.node()),

    // Script nodes

    /**
     * Marks a value computed by an opaque script region.
     */
    COMPUTED_VALUE(KindSpec.node()),
    /**
     * Marks the flat token sequence owned by one script form.
     */
    SCRIPT_BODY(KindSpec.node()),
    /**
     * Marks one function item.
     */
    FN_ITEM(KindSpec.node()),
    /**
     * Marks one check item.
     */
    CHECK_ITEM(KindSpec.node()),
    /**
     * Marks one top-level script block.
     */
    SCRIPT_BLOCK(KindSpec.node()),

    // Script expression nodes

    /**
     * Marks an interpolating string expression.
     */
    TEMPLATE_EXPR(KindSpec.node()),
    /**
     * Marks one expression embedded in an interpolating string.
     */
    INTERPOLATION(KindSpec.node()),
    /**
     * Marks a local, item, symbol or qualified name expression.
     */
    NAME_EXPR(KindSpec.node()),
    /**
     * Marks a {@code self}, {@code super} or {@code root} anchor expression.
     */
    ANCHOR_EXPR(KindSpec.node()),
    /**
     * Marks a tuple expression, including the unit value.
     */
    TUPLE_EXPR(KindSpec.node()),
    /**
     * Marks a list expression.
     */
    LIST_EXPR(KindSpec.node()),
    /**
     * Marks a map expression.
     */
    MAP_EXPR(KindSpec.node()),
    /**
     * Marks one key and value in a map expression.
     */
    MAP_ENTRY_EXPR(KindSpec.node()),
    /**
     * Marks a named struct literal expression.
     */
    STRUCT_EXPR(KindSpec.node()),
    /**
     * Marks one field initializer in a struct literal.
     */
    FIELD_INIT(KindSpec.node()),
    /**
     * Marks the update base of a struct literal.
     */
    STRUCT_BASE(KindSpec.node()),
    /**
     * Marks a braced expression block.
     */
    BLOCK_EXPR(KindSpec.node()),
    /**
     * Marks an expression used as a statement.
     */
    EXPR_STMT(KindSpec.node()),
    /**
     * Marks an empty semicolon statement.
     */
    EMPTY_STMT(KindSpec.node()),
    /**
     * Marks an if expression and its flat arm sequence.
     */
    IF_EXPR(KindSpec.node()),
    /**
     * Marks one conditional arm of an if expression.
     */
    IF_ARM(KindSpec.node()),
    /**
     * Marks the final fallback arm of an if expression.
     */
    ELSE_ARM(KindSpec.node()),
    /**
     * Marks a pattern-binding condition.
     */
    LET_CONDITION(KindSpec.node()),
    /**
     * Marks a match expression and its arms.
     */
    MATCH_EXPR(KindSpec.node()),
    /**
     * Marks one arm of a match expression.
     */
    MATCH_ARM(KindSpec.node()),
    /**
     * Marks the optional guard of a match arm.
     */
    MATCH_GUARD(KindSpec.node()),
    /**
     * Marks an unconditional loop expression.
     */
    LOOP_EXPR(KindSpec.node()),
    /**
     * Marks a conditional loop expression.
     */
    WHILE_EXPR(KindSpec.node()),
    /**
     * Marks an iteration expression.
     */
    FOR_EXPR(KindSpec.node()),
    /**
     * Marks an exclusive or inclusive range in an iteration head.
     */
    RANGE_EXPR(KindSpec.node()),
    /**
     * Marks a closure expression.
     */
    CLOSURE_EXPR(KindSpec.node()),
    /**
     * Marks one closure parameter.
     */
    CLOSURE_PARAM(KindSpec.node()),
    /**
     * Marks a return expression.
     */
    RETURN_EXPR(KindSpec.node()),
    /**
     * Marks a break expression.
     */
    BREAK_EXPR(KindSpec.node()),
    /**
     * Marks a continue expression.
     */
    CONTINUE_EXPR(KindSpec.node()),
    /**
     * Marks field selection or postfix-unit syntax.
     */
    FIELD_EXPR(KindSpec.node()),
    /**
     * Marks a method call expression.
     */
    METHOD_CALL_EXPR(KindSpec.node()),
    /**
     * Marks a direct call expression.
     */
    CALL_EXPR(KindSpec.node()),
    /**
     * Marks an indexing expression.
     */
    INDEX_EXPR(KindSpec.node()),
    /**
     * Marks postfix error propagation.
     */
    TRY_EXPR(KindSpec.node()),
    /**
     * Marks the parenthesized arguments of a call.
     */
    ARG_LIST(KindSpec.node()),

    // Script pattern nodes

    /**
     * Marks the wildcard pattern.
     */
    WILDCARD_PATTERN(KindSpec.node()),
    /**
     * Marks a constant literal pattern.
     */
    LITERAL_PATTERN(KindSpec.node()),
    /**
     * Marks a bounded range pattern.
     */
    RANGE_PATTERN(KindSpec.node()),
    /**
     * Marks a local binding pattern with an optional sub-pattern.
     */
    BINDING_PATTERN(KindSpec.node()),
    /**
     * Marks a qualified constant or constructor name pattern.
     */
    NAME_PATTERN(KindSpec.node()),
    /**
     * Marks a tuple-form constructor pattern.
     */
    TUPLE_STRUCT_PATTERN(KindSpec.node()),
    /**
     * Marks a field-form constructor pattern.
     */
    STRUCT_PATTERN(KindSpec.node()),
    /**
     * Marks one field of a struct pattern.
     */
    FIELD_PATTERN(KindSpec.node()),
    /**
     * Marks a tuple pattern.
     */
    TUPLE_PATTERN(KindSpec.node()),
    /**
     * Marks a flat pattern alternative sequence.
     */
    OR_PATTERN(KindSpec.node()),

    // Script statement, item and type nodes

    /**
     * Marks one local binding statement.
     */
    LET_STMT(KindSpec.node()),
    /**
     * Marks one assignment statement.
     */
    ASSIGN_STMT(KindSpec.node()),
    /**
     * Marks one function declaration inside an item block.
     */
    FN_DECL(KindSpec.node()),
    /**
     * Marks one named-field structure declaration.
     */
    STRUCT_DECL(KindSpec.node()),
    /**
     * Marks one enumeration declaration.
     */
    ENUM_DECL(KindSpec.node()),
    /**
     * Marks one constant declaration.
     */
    CONST_DECL(KindSpec.node()),
    /**
     * Marks one type-alias declaration.
     */
    TYPE_ALIAS_DECL(KindSpec.node()),
    /**
     * Marks one inherent implementation declaration.
     */
    IMPL_DECL(KindSpec.node()),
    /**
     * Marks one named-file import declaration.
     */
    USE_DECL(KindSpec.node()),
    /**
     * Marks one externally supplied function declaration.
     */
    EXTERN_FN_DECL(KindSpec.node()),
    /**
     * Marks one externally supplied capability declaration.
     */
    EXTERN_CAPABILITY_DECL(KindSpec.node()),
    /**
     * Marks one script item attribute.
     */
    ATTRIBUTE(KindSpec.node()),
    /**
     * Marks one parenthesized parameter list.
     */
    PARAM_LIST(KindSpec.node()),
    /**
     * Marks one named and typed parameter.
     */
    PARAM(KindSpec.node()),
    /**
     * Marks one named and typed field declaration.
     */
    FIELD_DECL(KindSpec.node()),
    /**
     * Marks one enumeration variant.
     */
    VARIANT(KindSpec.node()),
    /**
     * Marks a tuple type, including the unit type.
     */
    TUPLE_TYPE(KindSpec.node()),
    /**
     * Marks a parenthesized type.
     */
    PAREN_TYPE(KindSpec.node()),
    /**
     * Marks a function type.
     */
    FUNCTION_TYPE(KindSpec.node()),

    // Forms of library files

    /**
     * Marks the number sign that begins a library attribute.
     *
     * <p>Experimental: library files are new, and the form of their tree may change in a minor release.
     *
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    HASH(KindSpec.token().withDisplay("`#`")),
    /**
     * Marks one library attribute of the form {@code #[name]}.
     *
     * <p>Experimental: library files are new, and the form of their tree may change in a minor release.
     *
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    LIBRARY_ATTRIBUTE(KindSpec.node()),
    /**
     * Marks one list of declared type parameters.
     *
     * <p>Experimental: library files are new, and the form of their tree may change in a minor release.
     *
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    TYPE_PARAM_LIST(KindSpec.node()),
    /**
     * Marks one declared type parameter with its optional bound.
     *
     * <p>Experimental: library files are new, and the form of their tree may change in a minor release.
     *
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    TYPE_PARAM(KindSpec.node()),
    /**
     * Marks one {@code where} clause behind a function head.
     *
     * <p>Experimental: library files are new, and the form of their tree may change in a minor release.
     *
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    WHERE_CLAUSE(KindSpec.node());

    /**
     * Binds every declaration constant to one registry in declaration order.
     */
    @NotNull
    public static final EnumKinds<XiniKind> KINDS = EnumKinds.of(XiniKind.class);

    /**
     * Defines the complete XINI language vocabulary, including the script delimiter pair.
     */
    @NotNull
    public static final Vocabulary VOCABULARY = KINDS.vocabulary().toBuilder()
            .bracket(KINDS.kind(SCRIPT_OPEN), KINDS.kind(SCRIPT_CLOSE))
            .bracket(KINDS.kind(INTERPOLATION_OPEN), KINDS.kind(INTERPOLATION_CLOSE))
            .build();

    /**
     * Immutable declaration metadata read while the registry initializes.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Stores one immutable specification without reading the not-yet-initialized registry binding.
     *
     * @param spec declaration metadata
     */
    XiniKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the immutable properties copied into the registered kind.
     *
     * @return this constant's declaration metadata
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }

    /**
     * Returns the interned syntax kind registered for the constant.
     *
     * @return the kind from {@link #KINDS}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind() {
        return KINDS.kind(this);
    }

    /**
     * Returns the declaration constant of a registered XINI kind.
     *
     * @param kind syntax kind to inspect
     * @return the declaration constant, or {@code null} for a kind of another registry
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static XiniKind of(@NotNull final SyntaxKind kind) {
        return KINDS.constant(kind);
    }
}
