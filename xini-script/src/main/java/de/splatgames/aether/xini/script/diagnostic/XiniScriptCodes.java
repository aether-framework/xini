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

package de.splatgames.aether.xini.script.diagnostic;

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
 * Declares stable diagnostics for script names, structural type rules, expression typing, configuration paths and
 * script lints.
 *
 * <p>Identifiers, severities, summaries and templates are stable API. Placeholders do not contain formatting markup;
 * raising sites choose a typed argument or the exact plain phrase supplied by a type verdict.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainScriptCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniScriptCodes.TYPE_NOT_HOST_PASSABLE);
 * return explanation.startsWith("# XINI2615");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniScriptCodes implements CodeDeclaration {
    /**
     * Reports a name that does not exist where it is written, or that a visible module does not declare.
     *
     * <p>The message reads {@code `name` is not defined} for a name of the place itself and
     * {@code cannot resolve function `name` in module `m`} for one that a module is asked for.
     */
    NAME_NOT_FOUND(CodeSpec.of("XINI2201", Severity.ERROR, "script name not found",
            "{lead}{name}{place}")),
    /**
     * Reports a name that resolves to no script type.
     */
    UNKNOWN_TYPE(CodeSpec.of("XINI2202", Severity.ERROR, "unknown type in a script", "unknown type {name}")),
    /**
     * Reports a second declaration of one name in the same namespace.
     */
    DUPLICATE_DEFINITION(CodeSpec.of("XINI2203", Severity.ERROR, "script name defined more than once",
            "{name} is defined more than once")),
    /**
     * Reports access to a private item or a file whose script declarations are unavailable.
     */
    PRIVATE_ITEM(CodeSpec.of("XINI2204", Severity.ERROR, "private script item",
            "{name} is private to {module}")),
    /**
     * Reports a name behind a module that names both an item and a configuration key.
     */
    ITEM_AND_KEY(CodeSpec.of("XINI2206", Severity.ERROR, "name that is both an item and a key",
            "{item} is both an item and a key; write {key} for the key")),
    /**
     * Reports a declaration or reference of the wrong script kind.
     */
    WRONG_KIND(CodeSpec.of("XINI2208", Severity.ERROR, "wrong script item kind",
            "expected a {expected}, found {kind} {name}")),
    /**
     * Reports access to a field, variant or method that its type does not have.
     */
    NO_MEMBER(CodeSpec.of("XINI2209", Severity.ERROR, "member that a type does not have",
            "no {what} {name} on type {type}")),
    /**
     * Reports an enum variant that is written without the name of its enum.
     */
    UNQUALIFIED_VARIANT(CodeSpec.of("XINI2210", Severity.ERROR, "enum variant without its enum",
            "enum variants are written qualified: {path}")),
    /**
     * Reports a unit literal whose unit names no quantity type in scope declares together.
     */
    UNKNOWN_UNIT(CodeSpec.of("XINI2211", Severity.ERROR, "unit name not in scope",
            "no {what}")),
    /**
     * Reports a unit literal that more than one quantity type in scope could type.
     */
    AMBIGUOUS_UNIT(CodeSpec.of("XINI2212", Severity.ERROR, "unit name of several quantity types",
            "unit {unit} is declared by {a} and {b}")),
    /**
     * Reports a type whose structure exceeds the checker limit.
     */
    TYPE_TOO_LARGE(CodeSpec.of("XINI2300", Severity.ERROR, "script type structural limit exceeded",
            "type exceeds a structural limit")),
    /**
     * Reports a value whose type differs from the expected type.
     */
    MISMATCHED_TYPES(CodeSpec.of("XINI2301", Severity.ERROR, "mismatched types",
            "expected {expected}, but this {verb} {found}")),
    /**
     * Reports two operands of different types.
     */
    TYPES_DO_NOT_MIX(CodeSpec.of("XINI2302", Severity.ERROR, "operand types that do not mix",
            "{left} and {right} do not mix in {op}; convert one side explicitly")),
    /**
     * Reports a literal that its type cannot hold.
     */
    LITERAL_DOES_NOT_FIT(CodeSpec.of("XINI2303", Severity.ERROR, "literal outside its type",
            "{text} does not fit {type}")),
    /**
     * Reports a local whose type stays unsolved.
     */
    CANNOT_INFER(CodeSpec.of("XINI2304", Severity.ERROR, "type that cannot be inferred",
            "the type of {name} is not clear; {advice}")),
    /**
     * Reports the wrong number of arguments applied to a built-in or nominal type, or passed to a function.
     */
    WRONG_ARGUMENT_COUNT(CodeSpec.of("XINI2305", Severity.ERROR, "wrong argument count",
            "{name} takes {expected}, but gets {found}")),
    /**
     * Reports a call of something that is not a function.
     */
    NOT_CALLABLE(CodeSpec.of("XINI2306", Severity.ERROR, "value that is not callable",
            "{type} is not a function")),
    /**
     * Reports an operator applied to a type it is not defined for.
     */
    OPERATOR_NOT_DEFINED(CodeSpec.of("XINI2307", Severity.ERROR, "operator not defined for a type",
            "operator {op} is not defined for {type}")),
    /**
     * Reports a type that cannot be stored by a configuration key.
     */
    TYPE_NOT_KEY_STORABLE(CodeSpec.of("XINI2308", Severity.ERROR, "type that a key cannot hold",
            "{type} cannot be the type of {position}")),
    /**
     * Reports a {@code ?} in a body whose result cannot carry what the operand holds without a value.
     */
    TRY_NOT_ALLOWED(CodeSpec.of("XINI2309", Severity.ERROR, "`?` in a body that cannot return the failure",
            "`?` {problem}")),
    /**
     * Reports a struct or variant value whose fields do not match its declaration.
     */
    STRUCT_FIELD(CodeSpec.of("XINI2310", Severity.ERROR, "fields that do not match the declaration",
            "struct {name} {problem} field {field}")),
    /**
     * Reports an assignment to a binding that is not declared mutable.
     */
    NOT_MUTABLE(CodeSpec.of("XINI2311", Severity.ERROR, "assignment to an immutable binding",
            "{name} {problem}")),
    /**
     * Reports an assignment inside a closure to a local declared outside of it.
     */
    CAPTURED_ASSIGNMENT(CodeSpec.of("XINI2312", Severity.ERROR, "assignment to a captured variable",
            "a closure cannot change {name}, which is declared outside it")),
    /**
     * Reports a condition or logical operand that is not a boolean.
     */
    EXPECTED_BOOLEAN(CodeSpec.of("XINI2313", Severity.ERROR, "condition that is not a boolean",
            "expected `bool`, but this {verb} {type}")),
    /**
     * Reports the negation of an unsigned value.
     */
    NEGATED_UNSIGNED(CodeSpec.of("XINI2314", Severity.ERROR, "negation of an unsigned value",
            "cannot negate a value of unsigned type {type}")),
    /**
     * Reports a type that cannot serve as a script map key.
     */
    TYPE_NOT_A_MAP_KEY(CodeSpec.of("XINI2315", Severity.ERROR, "type that cannot be a map key",
            "{type} cannot be a map key")),
    /**
     * Reports a value that has no text form inside an interpolated string.
     */
    NOT_DISPLAYABLE(CodeSpec.of("XINI2316", Severity.ERROR, "value without a text form",
            "{type} cannot be written as text; convert it first")),
    /**
     * Reports something in a constant that only a script with a key around it can do.
     */
    NOT_CONSTANT(CodeSpec.of("XINI2317", Severity.ERROR, "constant that is not constant",
            "a constant cannot {action}")),
    /**
     * Reports a check whose body yields something that is no verdict.
     */
    CHECK_RESULT(CodeSpec.of("XINI2318", Severity.ERROR, "check without a verdict",
            "a check must be `bool` or `Result<(), string>`, found {type}")),
    /**
     * Reports a directly recursive declaration with no finite value.
     */
    INFINITE_TYPE(CodeSpec.of("XINI2319", Severity.ERROR, "type with no finite value",
            "type {name} contains itself and has no finite value")),
    /**
     * Reports two optional markers applied without an intervening parenthesized type.
     */
    NESTED_OPTIONAL(CodeSpec.of("XINI2320", Severity.ERROR, "nested optional type",
            "`??` is not possible after {type}; write {optional}")),
    /**
     * Reports a conversion method between two types that have no such conversion.
     */
    NO_CONVERSION(CodeSpec.of("XINI2321", Severity.ERROR, "conversion that does not exist",
            "no conversion from {from} to {to}")),
    /**
     * Reports a string literal that is not exactly one character where a character is expected.
     */
    CHAR_LENGTH(CodeSpec.of("XINI2322", Severity.ERROR, "string that is not one character",
            "a char is exactly one character, found {n}")),
    /**
     * A postfix unit whose receiver is no integer that the base type of the unit contains.
     */
    NOT_AN_INTEGER(CodeSpec.of("XINI2323", Severity.ERROR, "postfix unit on a value that is no fitting integer",
            "a postfix unit needs an integer that {base} contains, found {type}")),
    /**
     * Reports a unit literal whose amounts and units do not form a value of its quantity type.
     */
    MALFORMED_UNIT_LITERAL(CodeSpec.of("XINI2324", Severity.ERROR, "malformed unit literal",
            "{text} is not a valid {type}: {reason}")),
    /**
     * Reports a body that has to give a result and ends without one.
     *
     * @since 0.2.0
     */
    MISSING_RETURN(CodeSpec.of("XINI2325", Severity.ERROR, "body without its result",
            "missing return statement")),
    /**
     * Reports a match that has no arm for some value of its scrutinee.
     */
    NON_EXHAUSTIVE_MATCH(CodeSpec.of("XINI2401", Severity.ERROR, "match that does not cover every value",
            "this `match` has no arm for {witnesses}")),
    /**
     * Reports an arm of a match that earlier arms always win over.
     */
    UNREACHABLE_ARM(CodeSpec.of("XINI2402", Severity.WARNING, "match arm that never runs",
            "this arm never runs: the arms above cover it")),
    /**
     * Reports a pattern that can fail in a place that has no other branch.
     */
    REFUTABLE_PATTERN(CodeSpec.of("XINI2403", Severity.ERROR, "pattern that can fail in a binding",
            "this pattern does not fit every value; use `match` or `if let`")),
    /**
     * Reports alternatives of one pattern that do not bind the same names with the same types.
     */
    ALTERNATIVES_DIFFER(CodeSpec.of("XINI2404", Severity.ERROR, "alternatives with different bindings",
            "alternatives of a pattern bind different names or types")),
    /**
     * Reports a pattern that cannot match a value of the tested type.
     */
    PATTERN_TYPE(CodeSpec.of("XINI2405", Severity.ERROR, "pattern of another type",
            "expected {expected}, but this pattern {verb} {found}")),
    /**
     * Reports a range pattern whose bounds leave no value between them.
     */
    EMPTY_RANGE_PATTERN(CodeSpec.of("XINI2406", Severity.ERROR, "range pattern without values",
            "empty range pattern {text}")),
    /**
     * Reports a name that one pattern binds twice.
     */
    REPEATED_BINDING(CodeSpec.of("XINI2407", Severity.ERROR, "name bound twice in a pattern",
            "{name} stands twice in this pattern")),
    /**
     * Reports a match or a pattern in a binding whose coverage cannot be decided within the limits of the checker.
     */
    MATCH_TOO_COMPLEX(CodeSpec.of("XINI2408", Severity.ERROR, "match or pattern that is too complex to check",
            "`match` or pattern is too complex to check; add a `_` arm or split it")),
    /**
     * Reports a match, or the pattern of a {@code let}, a {@code for} or a closure parameter, that covers every variant
     * of an enum of the library that later versions extend, but not the variants they add.
     *
     * @since 0.2.0
     */
    MISSING_CATCH_ALL(CodeSpec.of("XINI2409", Severity.WARNING, "match without an arm for later variants",
            "{lack} for the variants that later versions add to {type}; {remedy}"),
            new LintInfo("missing-catch-all", LintLevel.WARN, null)),
    /**
     * Reports a path that names neither a key nor a section visible from its file.
     */
    KEY_NOT_FOUND(CodeSpec.of("XINI2501", Severity.ERROR, "configuration path not found",
            "there is no key or section {path}")),
    /**
     * Reports an anchor that needs a section in a body that belongs to none.
     */
    NO_SECTION_HERE(CodeSpec.of("XINI2502", Severity.ERROR, "anchor without a section",
            "{anchor} has no section here; items read keys through `root.`")),
    /**
     * Reports a {@code super} that leaves the root section.
     */
    SUPER_ABOVE_ROOT(CodeSpec.of("XINI2503", Severity.ERROR, "`super` above the root section",
            "`super` above the root section")),
    /**
     * Reports a read of a script whose file runs no scripts.
     */
    SCRIPT_DOES_NOT_RUN(CodeSpec.of("XINI2504", Severity.ERROR, "read of a script that does not run",
            "{path} is a script in {file}, where scripts do not run; this read can never succeed")),
    /**
     * Reports computed values or constants that need each other.
     */
    VALUE_CYCLE(CodeSpec.of("XINI2505", Severity.ERROR, "cycle between computed values",
            "{name} needs its own value: {chain}")),
    /**
     * Reports a script that can read a secret key and is not declared secret itself.
     */
    DERIVED_FROM_SECRET(CodeSpec.of("XINI2506", Severity.ERROR, "script that hides a secret it reads",
            "this value is derived from the secret {path}; mark it `secret`")),
    /**
     * Reports a path that names a check where a value is needed.
     */
    NOT_A_VALUE(CodeSpec.of("XINI2507", Severity.ERROR, "path that has no value",
            "{path} is a {kind}, not a value")),
    /**
     * Reports an override that changes the kind, the purity or the signature of a function.
     */
    OVERRIDE_CHANGES_KIND(CodeSpec.of("XINI2510", Severity.ERROR, "override that changes what a key is",
            "an override cannot change {aspect} of {path}")),
    /**
     * Reports a read of a key without a declared type.
     */
    UNDECLARED_KEY_READ(CodeSpec.of("XINI2511", Severity.WARNING, "read of a key without a declared type",
            "{path} is read here, but has no declared type"),
            new LintInfo("undeclared-key-read", LintLevel.ALLOW, null)),
    /**
     * Reports a quoted path segment with interpolation or an invalid escape.
     */
    SEGMENT_NOT_PLAIN(CodeSpec.of("XINI2512", Severity.ERROR, "path segment that is not a plain string",
            "a quoted path segment must be a plain string literal")),
    /**
     * Reports a module name that does not select one visible file.
     */
    MODULE_NOT_VISIBLE(CodeSpec.of("XINI2513", Severity.ERROR, "module not visible from a script",
            "cannot find {what} named {module}")),
    /**
     * Reports an assignment to a key in a body that is not a {@code mut fn}.
     */
    WRITE_OUTSIDE_MUT_FN(CodeSpec.of("XINI2601", Severity.ERROR, "write outside a mut fn",
            "keys can only be written in a `mut fn`")),
    /**
     * Reports a call of a {@code mut fn} in a body that is not one itself.
     */
    MUT_FN_CALL(CodeSpec.of("XINI2602", Severity.ERROR, "mut fn called by a script that changes nothing",
            "`mut fn` {path} cannot be called from {context}")),
    /**
     * Reports an assignment to a key that is {@code read-only}.
     */
    WRITE_READ_ONLY(CodeSpec.of("XINI2603", Severity.ERROR, "write to a read-only key",
            "cannot write {path}: it is `read-only`")),
    /**
     * Reports an assignment to a key that another file made {@code final}.
     */
    WRITE_FINAL(CodeSpec.of("XINI2604", Severity.ERROR, "write to a final key of another file",
            "cannot write {path}: it is `final` in {module}")),
    /**
     * Reports an assignment to a path that leads into the configuration but does not name a data key.
     */
    NOT_WRITABLE(CodeSpec.of("XINI2605", Severity.ERROR, "write to something that is no data key",
            "cannot write {path}: it is a {kind}")),
    /**
     * Reports an assigned value that does not have the type of the key.
     */
    WRITE_TYPE(CodeSpec.of("XINI2606", Severity.ERROR, "written value of the wrong type",
            "cannot write {found} to {path} of type {expected}")),
    /**
     * Reports a secret function that can change a key that is not secret.
     */
    SECRET_WRITES_OPEN(CodeSpec.of("XINI2607", Severity.ERROR, "secret function that writes an open key",
            "a secret function can only write `secret` keys")),
    /**
     * Reports a closure that changes keys itself or through a function.
     */
    CLOSURE_WRITE(CodeSpec.of("XINI2609", Severity.ERROR, "write in a closure",
            "a closure cannot write keys or call a `mut fn`")),
    /**
     * Reports a {@code mut fn} whose writes the host does not allow.
     */
    WRITE_NOT_GRANTED(CodeSpec.of("XINI2610", Severity.WARNING, "write without the capability",
            "{path} writes keys, which this file may not do; calls to it will fail")),
    /**
     * Reports a declared host function that the host does not register.
     */
    HOST_FUNCTION_NOT_REGISTERED(CodeSpec.of("XINI2611", Severity.ERROR, "host function that is not registered",
            "no host function {name} is registered")),
    /**
     * Reports a host function that is registered with another signature than the file declares.
     */
    HOST_SIGNATURE_DIFFERS(CodeSpec.of("XINI2612", Severity.ERROR, "host function with another signature",
            "host function {name}: declared {declared}, registered {registered}")),
    /**
     * Reports a declared capability that the host does not grant.
     */
    CAPABILITY_NOT_GRANTED(CodeSpec.of("XINI2613", Severity.ERROR, "capability that is not granted",
            "capability {name} is not granted to this file")),
    /**
     * Reports a read of an environment variable whose name is not a declared literal.
     */
    VARIABLE_NOT_DECLARED(CodeSpec.of("XINI2614", Severity.ERROR, "environment variable that is not declared",
            "`env::get` needs a literal name declared by `extern env`")),
    /**
     * Reports a type that cannot cross a host function boundary.
     */
    TYPE_NOT_HOST_PASSABLE(CodeSpec.of("XINI2615", Severity.ERROR,
            "type that cannot cross the host boundary", "{type} cannot cross the host boundary")),
    /**
     * Reports a call of a host function that the file does not declare.
     */
    HOST_FUNCTION_NOT_DECLARED(CodeSpec.of("XINI2616", Severity.ERROR, "host function that is not declared",
            "host function {name} is not declared; add {item}")),
    /**
     * Reports {@code @volatile} on an item that is no host function.
     */
    VOLATILE_NOT_ALLOWED(CodeSpec.of("XINI2617", Severity.ERROR, "volatile attribute on another item",
            "`@volatile` applies to `extern fn` only")),
    /**
     * Reports the mention of a {@code mut fn} that is not called.
     */
    MUT_FN_VALUE(CodeSpec.of("XINI2618", Severity.ERROR, "mut fn used as a value",
            "a `mut fn` cannot be used as a value")),
    /**
     * Reports a use of a capability that the file does not declare.
     */
    CAPABILITY_NOT_DECLARED(CodeSpec.of("XINI2619", Severity.ERROR, "capability that is not declared",
            "capability {name} is not declared; add {item}")),
    /**
     * Reports an unused value or variable.
     */
    UNUSED(CodeSpec.of("XINI2801", Severity.WARNING, "unused value or variable",
            "{what} is never used")),
    /**
     * Reports a local that is shadowed in its own block with a different type.
     */
    SHADOW_CHANGES_TYPE(CodeSpec.of("XINI2802", Severity.WARNING, "shadowing that changes the type",
            "this second {name} has another type than the first one")),
    /**
     * Reports an equality test between floating-point values.
     */
    FLOAT_EQUALITY(CodeSpec.of("XINI2806", Severity.WARNING, "equality between floating-point values",
            "{op} on {type} values is rarely exact")),
    /**
     * Reports {@code final} on a script in a section, which no other file can replace anyway.
     */
    REDUNDANT_FINAL(CodeSpec.of("XINI2808", Severity.WARNING, "final on a script key",
            "`final` is redundant: script keys are closed by default")),
    /**
     * Reports a new binding whose name looks like a variant of an enum.
     */
    BINDING_LOOKS_LIKE_VARIANT(CodeSpec.of("XINI2811", Severity.WARNING, "binding that looks like a variant",
            "{name} binds a new variable; a variant is written {path}")),
    /**
     * Reports a name of the file that hides one of the functions that check a program.
     *
     * @since 0.2.0
     */
    CHECK_FUNCTION_HIDDEN(CodeSpec.of("XINI2814", Severity.WARNING, "name that hides a check function",
            "{name} hides the check function {path}"),
            new LintInfo("shadowed-check", LintLevel.WARN, null));

    /**

     * Immutable declaration metadata.

     */
    @NotNull private final CodeSpec spec;
    /**
     * Optional lint metadata, {@code null} for a code that is not a lint.
     */
    @Nullable private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     * @param spec declaration metadata
     */
    XiniScriptCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     */
    XiniScriptCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = spec;
        this.lint = lint;
    }

    /**

     * Returns immutable declaration metadata.

     * @return configured specification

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

     * Returns configurable lint policy.

     * @return the lint policy, or {@code null} for a code that is not a lint

     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**

     * Returns the stable wire identifier.

     * @return configured id

     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
