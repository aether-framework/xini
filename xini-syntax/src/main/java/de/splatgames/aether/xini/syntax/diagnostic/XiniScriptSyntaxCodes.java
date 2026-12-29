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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics raised while delimiting and lexing script forms.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. Warning declarations are not configurable
 * lints. Every constant is immutable and thread-safe, and {@link #toString()} returns its wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniScriptSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a script region that reaches the end of input before its lexical end.
     */
    UNTERMINATED_REGION(CodeSpec.of("XINI2001", Severity.ERROR, "script region is not closed",
            "the script that starts here is not closed")),
    /**
     * Reports text after a complete computed value.
     */
    TEXT_AFTER_COMPUTED_VALUE(CodeSpec.of("XINI2002", Severity.ERROR, "text behind a computed value",
            "a computed value must be the whole value; unexpected text after `}}`")),
    /**
     * Reports a script opener embedded in a bare value.
     */
    SCRIPT_OPENER_IN_TEXT(CodeSpec.of("XINI2003", Severity.WARNING, "script opener inside value text",
            "`${{` inside a value is plain text; a computed value starts the value")),
    /**
     * Reports a number sign used as a script comment.
     */
    HASH_IN_SCRIPT(CodeSpec.of("XINI2004", Severity.ERROR, "number sign in a script",
            "`#` is not valid in a script; comments are `//` and `/* */`")),
    /**
     * Reports a semicolon in a single-expression body.
     */
    SEMICOLON_IN_LINE_BODY(CodeSpec.of("XINI2005", Severity.ERROR, "semicolon in a single-expression body",
            "`;` {problem}")),
    /**
     * Reports a computed value without a body token.
     */
    EMPTY_COMPUTED_VALUE(CodeSpec.of("XINI2006", Severity.ERROR, "computed value is empty",
            "there is no value between the braces")),
    /**
     * Reports a nested computed-value opener in script context.
     */
    NESTED_SCRIPT_OPENER(CodeSpec.of("XINI2007", Severity.ERROR, "nested script opener",
            "`${{` inside a script; this is already script context")),
    /**
     * Reports interpolation syntax in an escaped string outside a script.
     */
    INTERPOLATION_OUTSIDE_SCRIPT(CodeSpec.of("XINI2008", Severity.ERROR, "interpolation outside script context",
            "interpolation `\\{{` needs a script context; use an interpolating string inside `${{ \"...\" }}`")),
    /**
     * Reports a script string or block comment without its closing delimiter.
     */
    UNTERMINATED_LITERAL(CodeSpec.of("XINI2009", Severity.ERROR, "script literal is not closed",
            "this {what} is not closed")),
    /**
     * Reports a malformed script number token.
     */
    MALFORMED_NUMBER(CodeSpec.of("XINI2010", Severity.ERROR, "malformed script number",
            "this is not a valid number")),
    /**
     * Warns that an operator-leading line is not a continuation.
     */
    CONTINUATION_LINE(CodeSpec.of("XINI2012", Severity.WARNING, "operator starts a new line",
            "this line starts with an operator, but the expression ended on the previous line")),
    /**
     * Reports a text-flow control in a script token.
     */
    TEXT_FLOW_CONTROL(CodeSpec.of("XINI2013", Severity.ERROR, "text-flow control in a script",
            "text-flow control character in a script")),
    /**
     * Warns that a file's script forms cannot execute.
     */
    SCRIPTS_WILL_NOT_RUN(CodeSpec.of("XINI2015", Severity.WARNING, "script forms will not run",
            "{scripts} in this file will not run: {reason}")),
    /**
     * Reports a computed-value opener in a composite value.
     */
    SCRIPT_OPENER_NOT_ALLOWED(CodeSpec.of("XINI2016", Severity.ERROR, "script opener is not allowed",
            "`${{` is not allowed here")),
    /**
     * Reports a character outside the script token alphabet.
     */
    UNEXPECTED_CHARACTER(CodeSpec.of("XINI2017", Severity.ERROR, "unexpected script character",
            "unexpected character {char} in a script")),
    /**
     * Reports a token that cannot occur at the current script grammar position.
     */
    EXPECTED_SYNTAX(CodeSpec.of("XINI2100", Severity.ERROR, "unexpected script token",
            "expected {expected}, found {found}")),
    /**
     * Reports an unparenthesized struct literal in a control-flow head.
     */
    STRUCT_LITERAL_IN_HEAD(CodeSpec.of("XINI2103", Severity.ERROR, "struct literal in a head",
            "struct literal is not allowed here; wrap it in parentheses")),
    /**
     * Reports a second comparison operator at the same expression level.
     */
    CHAINED_COMPARISON(CodeSpec.of("XINI2104", Severity.ERROR, "comparison operators are chained",
            "comparison operators cannot be chained")),
    /**
     * Reports a spelling reserved for a later language version.
     */
    RESERVED_FOR_LATER(CodeSpec.of("XINI2105", Severity.ERROR, "reserved word",
            "{word} is reserved for a later version of XINI")),
    /**
     * Reports a guiding spelling that is not part of the script language.
     */
    NOT_PART_OF_XINI(CodeSpec.of("XINI2106", Severity.ERROR, "word that XINI does not use",
            "{word} is not part of XINI script")),
    /**
     * Reports the reserved {@code as} cast syntax.
     */
    AS_CAST(CodeSpec.of("XINI2107", Severity.ERROR, "as cast",
            "`as` casts are not supported; use `.to<{type}>()`")),
    /**
     * Reports user-defined generic parameters reserved for a later version.
     */
    GENERICS_RESERVED(CodeSpec.of("XINI2108", Severity.ERROR, "user-defined generics",
            "user-defined generics are reserved for a later version")),
    /**
     * Reports a computed body that ends after a statement terminator.
     */
    MISSING_TAIL_EXPRESSION(CodeSpec.of("XINI2111", Severity.ERROR,
            "computed value without a tail expression",
            "this block gives no value; its last line must be a value")),
    /**
     * Reports a return expression outside a function or closure.
     */
    RETURN_OUTSIDE_FUNCTION(CodeSpec.of("XINI2112", Severity.ERROR, "return outside of a function",
            "`return` outside of a function")),
    /**
     * Reports a loop jump outside its permitted loop context.
     */
    JUMP_OUTSIDE_LOOP(CodeSpec.of("XINI2113", Severity.ERROR, "break or continue outside of a loop",
            "`break` or `continue` outside of a loop, or `break` with a value outside of `loop`")),
    /**
     * Reports the reserved colon form inside an interpolation.
     */
    FORMAT_SPECIFICATION_RESERVED(CodeSpec.of("XINI2114", Severity.ERROR,
            "format specification in an interpolation",
            "format specifications in interpolations are reserved")),
    /**
     * Reports a declaration in a statement position.
     */
    ITEM_OUTSIDE_SCRIPT_BLOCK(CodeSpec.of("XINI2115", Severity.ERROR,
            "item outside of an item block", "items are only allowed inside a `script {{ }}` block")),
    /**
     * Reports an attribute name outside the language's closed set.
     */
    UNKNOWN_ATTRIBUTE(CodeSpec.of("XINI2116", Severity.ERROR, "unknown attribute",
            "unknown attribute {name}")),
    /**
     * Reports a data-layer unit declaration inside a script item block.
     */
    UNIT_DECLARATION_IN_SCRIPT(CodeSpec.of("XINI2117", Severity.ERROR,
            "unit declaration inside an item block",
            "a unit declaration stands at file level, outside `script {{ }}`")),
    /**
     * Reports script nesting beyond its configured or fixed structural bound.
     */
    SCRIPT_TOO_DEEP(CodeSpec.of("XINI2118", Severity.ERROR, "script nested too deeply",
            "script nested deeper than {limit}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniScriptSyntaxCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return the configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the one XINI code space.
     *
     * @return {@link XiniCodeSpace#SPACE}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns no lint policy because warnings in this catalogue are unconditional.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
    }

    /**
     * Returns the stable diagnostic wire identifier.
     *
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
