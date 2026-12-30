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

package de.splatgames.aether.xini.model.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares model diagnostics for symbols, conditions, inactive branches, and message directives.
 *
 * <p>Identifiers, severities, summaries, and templates are stable API. Each constant is immutable and thread-safe, and
 * {@link #toString()} returns its wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniPreprocessCodes implements CodeDeclaration {
    /**
     * Reports a name outside the condition-language symbol grammar.
     */
    INVALID_SYMBOL_NAME(CodeSpec.of("XINI1700", Severity.ERROR, "invalid symbol name",
            "invalid symbol name {text}")),
    /**
     * Reports a file definition in a host-reserved namespace.
     */
    RESERVED_SYMBOL_NAMESPACE(CodeSpec.of("XINI1701", Severity.ERROR, "symbol in a reserved namespace",
            "symbols in the namespace {namespace} cannot be defined in a file")),
    /**
     * Reports a second definition without an intervening undefinition.
     */
    SYMBOL_ALREADY_DEFINED(CodeSpec.of("XINI1702", Severity.ERROR, "symbol defined twice",
            "symbol {name} is already defined")),
    /**
     * Reports a file attempt to change a protected host or built-in symbol.
     */
    HOST_SYMBOL_CHANGED(CodeSpec.of("XINI1703", Severity.ERROR, "host symbol changed by a file",
            "symbol {name} is set by the host and cannot be changed in a file")),
    /**
     * Reports a definition body that is not one supported literal.
     */
    DEFINE_NOT_LITERAL(CodeSpec.of("XINI1704", Severity.ERROR, "symbol value is not one literal",
            "a `#define` value must be `true`, `false`, an integer without a type suffix or a string; "
                    + "macros are not part of language version 1")),
    /**
     * Reports a function-shaped macro definition.
     */
    FUNCTION_LIKE_MACRO(CodeSpec.of("XINI1705", Severity.ERROR, "function-like macro",
            "{form} - function-like macros are not part of language version 1")),
    /**
     * Reports removal of a symbol that is already undefined.
     */
    UNDEF_NOT_DEFINED(CodeSpec.of("XINI1706", Severity.WARNING, "undefined symbol removed",
            "{form}: the symbol is not defined")),
    /**
     * Reports a problem whose inactive location lowers it to a warning.
     */
    INACTIVE_BRANCH(CodeSpec.of("XINI1716", Severity.WARNING, "problem in an inactive branch",
            "in an inactive branch: {message}")),
    /**
     * Reports an evaluated reference to an undefined symbol.
     */
    UNDEFINED_SYMBOL(CodeSpec.of("XINI1721", Severity.ERROR, "undefined symbol in a condition",
            "symbol {name} is not defined")),
    /**
     * Reports an operator applied to incompatible operand types.
     */
    OPERAND_TYPES(CodeSpec.of("XINI1722", Severity.ERROR, "operator applied to wrong types",
            "operator {op} cannot be applied to {operands}")),
    /**
     * Reports a condition whose result type is not boolean.
     */
    CONDITION_NOT_BOOL(CodeSpec.of("XINI1723", Severity.ERROR, "condition is not a boolean",
            "a condition must be `bool`, found {type}")),
    /**
     * Reports an integer literal outside the signed 64-bit range.
     */
    INTEGER_OUT_OF_RANGE(CodeSpec.of("XINI1724", Severity.ERROR, "integer outside the range of long",
            "integer literal {literal} is outside the range of `long`")),
    /**
     * Reports a script item or quantity type whose name is already a conditional symbol.
     */
    ITEM_NAMED_LIKE_SYMBOL(CodeSpec.of("XINI1726", Severity.ERROR, "script item named like a symbol",
            "{name} is a symbol and cannot be declared as {declaration}")),
    /**
     * Reports a one-name computed value that is not a defined symbol in a file that runs no scripts.
     */
    UNDEFINED_SYMBOL_REFERENCE(CodeSpec.of("XINI1727", Severity.WARNING, "one-name value is no symbol",
            "{name} is not a defined symbol; this value is a script and scripts are not enabled for this file")),
    /**
     * Reports an active error directive.
     */
    ERROR_DIRECTIVE(CodeSpec.of("XINI1730", Severity.ERROR, "error requested by the file", "{message}")),
    /**
     * Reports an active warning directive.
     */
    WARNING_DIRECTIVE(CodeSpec.of("XINI1731", Severity.WARNING, "warning requested by the file", "{message}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one preprocessor diagnostic declaration.
     *
     * @param spec declaration metadata
     */
    XiniPreprocessCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return configured specification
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
     * Returns no configurable lint metadata because these severities are language semantics.
     *
     * @return always {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
