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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics for unknown types, mismatches, range, exactness and types across files.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. A raising site never binds
 * the text of a value belonging to a secret key to a diagnostic argument.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainTypeCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniTypeCodes.TYPE_MISMATCH);
 * return explanation.startsWith("# XINI1102");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniTypeCodes implements CodeDeclaration {
    /**
     * Reports a type name that resolves nowhere.
     */
    UNKNOWN_TYPE(CodeSpec.of("XINI1100", Severity.ERROR, "unknown type name", "unknown type {name}")),
    /**
     * Reports a value whose kind differs from its declared type.
     */
    TYPE_MISMATCH(CodeSpec.of("XINI1102", Severity.ERROR, "value of another type than declared",
            "{text} is {kind}, but {key} needs {type}")),
    /**
     * Reports a value outside the inclusive range of its declared type.
     */
    VALUE_OUT_OF_RANGE(CodeSpec.of("XINI1104", Severity.ERROR, "value out of range for its declared type",
            "{value} is out of range for {type}")),
    /**
     * Reports a value that cannot be represented exactly by its declared type.
     */
    VALUE_NOT_EXACT(CodeSpec.of("XINI1105", Severity.ERROR,
            "value not exactly representable in its declared type",
            "{value} cannot be represented exactly as {type}")),
    /**
     * Reports a declaration that provides no value or absence rule.
     */
    DECLARATION_WITHOUT_VALUE(CodeSpec.of("XINI1106", Severity.ERROR, "declaration without a value",
            "{key} is declared without a value; add a value, `required`, or make the type optional")),
    /**
     * Reports an empty value under a declared type.
     */
    EMPTY_TYPED_VALUE(CodeSpec.of("XINI1107", Severity.ERROR, "empty value under a declared type",
            "{key} has no value, but needs {type}")),
    /**
     * Reports two declarations of one path with different types.
     */
    DECLARED_TYPE_DIFFERS(CodeSpec.of("XINI1108", Severity.ERROR, "path declared with two types",
            "{key} is declared {type} in {file} and {other} here")),
    /**
     * Reports text that names no variant of its declared enum.
     */
    UNKNOWN_ENUM_VARIANT(CodeSpec.of("XINI1112", Severity.ERROR, "text that names no variant",
            "{text} is not a variant of {enum}")),
    /**
     * Reports text that is not a valid path or URI.
     */
    INVALID_PATH_OR_URI(CodeSpec.of("XINI1113", Severity.ERROR, "invalid path or URI text",
            "{text} is not a valid {form}")),
    /**
     * Warns that an override changes the inferred value kind.
     */
    OVERRIDE_CHANGES_KIND(CodeSpec.of("XINI1114", Severity.WARNING,
            "override that changes the kind of a value", "{key} is {kind} in {file} and {other} here"),
            new LintInfo("override-changes-kind", LintLevel.WARN, null)),
    /**
     * Reports a map annotation whose key type is not string.
     */
    MAP_KEY_NOT_STRING(CodeSpec.of("XINI1115", Severity.ERROR, "map key type other than string",
            "the key type of a `Map` must be `string`")),
    /**
     * Reports an optional marker applied to an already optional type.
     */
    NESTED_OPTIONAL(CodeSpec.of("XINI1116", Severity.ERROR, "optional type marked optional again",
            "an optional type cannot be optional again")),
    /**
     * Reports text of another code-point length than one under {@code char}.
     */
    CHAR_LENGTH(CodeSpec.of("XINI1117", Severity.ERROR, "char value of another length than one",
            "`char` needs exactly one character, found {count}")),
    /**
     * Reports a quantity declaration whose base is not a sized integer.
     */
    QUANTITY_BASE_NOT_INTEGER(CodeSpec.of("XINI1121", Severity.ERROR,
            "base type of a quantity type is no integer type",
            "the base type of a quantity type must be an integer type, found {type}")),
    /**
     * Reports a name reserved from the quantity-type namespace.
     */
    QUANTITY_NAME_RESERVED(CodeSpec.of("XINI1122", Severity.ERROR,
            "name that cannot name a quantity type", "{name} cannot name a quantity type: it is {reason}")),
    /**
     * Reports a second declaration of one quantity type in a file.
     */
    QUANTITY_DECLARED_TWICE(CodeSpec.of("XINI1123", Severity.ERROR,
            "quantity type declared twice in one file", "quantity type {name} is declared twice in this file")),
    /**
     * Reports a unit name reserved by built-in literals.
     */
    UNIT_NAME_RESERVED(CodeSpec.of("XINI1124", Severity.ERROR,
            "unit name that is reserved", "{unit} cannot be a unit name: it is {reason}")),
    /**
     * Reports repeated or ASCII-case-equivalent units in one quantity type.
     */
    UNIT_DEFINED_TWICE(CodeSpec.of("XINI1125", Severity.ERROR,
            "unit defined twice", "unit {unit} is defined twice in {type}")),
    /**
     * Reports a quantity declaration without a factor-one unit.
     */
    QUANTITY_WITHOUT_BASE_UNIT(CodeSpec.of("XINI1126", Severity.ERROR,
            "quantity type without base unit",
            "quantity type {type} has no base unit; exactly one unit must be `= 1`")),
    /**
     * Reports two units of one quantity type with an equal factor.
     */
    UNITS_SAME_FACTOR(CodeSpec.of("XINI1127", Severity.ERROR,
            "two units with one factor", "units {a} and {b} of {type} have the same factor")),
    /**
     * Reports a unit factor that cannot resolve to a positive in-range base-unit count.
     */
    INVALID_UNIT_FACTOR(CodeSpec.of("XINI1128", Severity.ERROR,
            "invalid unit factor", "invalid factor of unit {unit}: {reason}")),
    /**
     * Reports a unit name absent from the declared quantity type.
     */
    UNIT_NOT_OF_TYPE(CodeSpec.of("XINI1129", Severity.ERROR,
            "unit that the quantity type does not declare", "{unit} is not a unit of {type}")),
    /**
     * Reports an invalid ordering or fraction position in a unit literal.
     */
    MALFORMED_UNIT_LITERAL(CodeSpec.of("XINI1130", Severity.ERROR,
            "malformed unit literal", "{text} is not a valid amount: {reason}")),
    /**
     * Reports a qualified quantity type name whose declaration carries no {@code pub}.
     */
    QUANTITY_NOT_PUBLIC(CodeSpec.of("XINI1132", Severity.ERROR, "quantity type that is not public",
            "quantity type {name} is private to {module}")),
    /**
     * Reports a quantity type name that two files of one module both declare.
     *
     * @since 0.2.0
     */
    QUANTITY_DECLARED_IN_MODULE(CodeSpec.of("XINI1133", Severity.ERROR,
            "quantity type declared in two files of one module",
            "quantity type {name} is already declared in another file of module {module}")),
    /**
     * Warns that public visibility is declared in a file that has no module name.
     */
    PUB_WITHOUT_MODULE(CodeSpec.of("XINI2812", Severity.WARNING, "pub in an unnamed file",
            "pub has no effect in a file without #module")),
    /**
     * Warns that a unit name is a reserved word of scripts, so that scripts reach the unit by a literal only.
     */
    UNIT_NAME_SCRIPT_WORD(CodeSpec.of("XINI2813", Severity.WARNING, "unit name that is a script word",
            "unit {unit} of {type} is a reserved word in scripts and has no postfix form; scripts write {example}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;
    /**
     * Optional configurable lint policy.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniTypeCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     */
    XiniTypeCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = spec;
        this.lint = lint;
    }

    /**
     * Returns immutable declaration metadata.
     * @return the configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the one XINI code space.
     * @return {@link XiniCodeSpace#SPACE}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns configurable lint policy where applicable.
     * @return lint metadata or null
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire identifier.
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
