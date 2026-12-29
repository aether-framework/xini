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
 * Declares diagnostics for value classification, composite element typing and literal lints.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. A raising site never binds
 * the text of a value belonging to a secret key to a diagnostic argument.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainValueCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniValueCodes.ELEMENT_TYPE_MISMATCH);
 * return explanation.startsWith("# XINI1012");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniValueCodes implements CodeDeclaration {
    /**
     * Reports unquoted text used as a list or map element.
     */
    BARE_ELEMENT(CodeSpec.of("XINI1011", Severity.ERROR, "bare text in a list or map",
            "bare text {text} is not allowed in a list or map; quote it")),
    /**
     * Reports unlike element types in one list or map.
     */
    ELEMENT_TYPE_MISMATCH(CodeSpec.of("XINI1012", Severity.ERROR, "list or map elements of different types",
            "elements have different types: {first} and {other}")),
    /**
     * Reports a repeated map key.
     */
    DUPLICATE_MAP_KEY(CodeSpec.of("XINI1013", Severity.ERROR, "map key defined twice",
            "key {key} occurs twice in this map")),
    /**
     * Warns that a number-shaped value remains text because it exceeds every inferred numeric range.
     */
    NUMBER_OUT_OF_RANGE(CodeSpec.of("XINI1020", Severity.WARNING,
            "number-shaped value out of range, read as text",
            "{text} is out of range for {kind} and is read as text"),
            new LintInfo("number-out-of-range", LintLevel.WARN, null)),
    /**
     * Warns about a numeric value under a text-like key name.
     */
    NUMBER_LIKE_TEXT(CodeSpec.of("XINI1021", Severity.WARNING,
            "number on a key whose name suggests text",
            "{key} looks like text but its value {text} is a number; declare `string`"),
            new LintInfo("number-like-text", LintLevel.ALLOW, null)),
    /**
     * Warns that lower-case long suffix {@code l} resembles the digit one.
     */
    LOWERCASE_LONG_SUFFIX(CodeSpec.of("XINI1022", Severity.WARNING, "lower-case long suffix",
            "suffix `l` is easily read as `1`; write `L`"),
            new LintInfo("lowercase-long-suffix", LintLevel.WARN, null)),
    /**
     * Warns that a double suffix may be mistaken for a duration day unit.
     */
    DOUBLE_SUFFIX_LOOKS_LIKE_UNIT(CodeSpec.of("XINI1023", Severity.WARNING,
            "double suffix that looks like a day unit",
            "{text} is the double {value}, not a duration; there is no day unit"),
            new LintInfo("double-suffix-looks-like-unit", LintLevel.WARN, null)),
    /**
     * Warns about text that differs from a literal only by case.
     */
    NEAR_LITERAL(CodeSpec.of("XINI1024", Severity.WARNING, "text that differs from a literal only by case",
            "{text} is text, not {kind}; did you mean {fix}?"),
            new LintInfo("near-literal", LintLevel.WARN, null)),
    /**
     * Warns that date- or time-shaped text has invalid fields.
     */
    INVALID_DATE_TIME(CodeSpec.of("XINI1026", Severity.WARNING,
            "date or time with invalid fields, read as text",
            "{text} is not a valid {form} and is read as text"),
            new LintInfo("invalid-date-time", LintLevel.WARN, null)),
    /**
     * Warns that a unit-shaped amount is fractional in base units.
     */
    FRACTIONAL_BASE_UNIT(CodeSpec.of("XINI1028", Severity.WARNING,
            "amount that is no whole number of base units, read as text",
            "{text} is not a whole number of {unit} and is read as text"),
            new LintInfo("fractional-base-unit", LintLevel.WARN, null)),
    /**
     * Warns about an escape sequence in text that resembles a path.
     */
    SUSPICIOUS_ESCAPE(CodeSpec.of("XINI1030", Severity.WARNING,
            "escape sequence in what looks like a path",
            "{escape} is an escape; for a path use a raw string `'...'` or `\\\\`"),
            new LintInfo("suspicious-escape", LintLevel.WARN, null)),
    /**
     * Warns that text was written without quotes.
     */
    BARE_TEXT(CodeSpec.of("XINI1031", Severity.WARNING, "unquoted text value",
            "the text of {key} stands without quotes"), new LintInfo("bare-text", LintLevel.ALLOW, null)),
    /**
     * Warns that a unit literal of a nameable quantity type stands on a key without a declared type.
     */
    UNTYPED_UNIT_LITERAL(CodeSpec.of("XINI1032", Severity.WARNING, "unit literal on an untyped key",
            "{text} is read as text; give {key} the type {type}"),
            new LintInfo("untyped-unit-literal", LintLevel.WARN, null)),
    /**
     * Reports the placeholder that an export writes in place of a redacted value.
     *
     * @since 0.2.0
     */
    REDACTED_VALUE(CodeSpec.of("XINI1033", Severity.ERROR, "value redacted by an export",
            "this value was redacted by an export; put the real value here")),
    /**
     * Warns that a size is written in {@code KB}, which means 1000 bytes and is easily taken for 1024.
     *
     * @since 0.2.0
     */
    DECIMAL_KILOBYTE(CodeSpec.of("XINI1034", Severity.WARNING, "size written in KB",
            "`KB` means 1000 bytes here; write `KiB` for 1024 or `kB` for 1000"),
            new LintInfo("decimal-kilobyte", LintLevel.WARN, null));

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
    XiniValueCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     */
    XiniValueCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
