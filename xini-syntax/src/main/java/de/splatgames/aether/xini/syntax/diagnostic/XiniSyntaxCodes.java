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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics for language levels, lexical structure and entry syntax.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. Each constant is immutable
 * and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a marker version newer than the implementation supports.
     */
    UNSUPPORTED_VERSION(CodeSpec.of("XINI0001", Severity.ERROR, "unsupported XINI version",
            "unsupported XINI version {version}; this library supports up to {max}")),

    /**
     * Reports a marker whose version spelling or trailing text is malformed.
     */
    MALFORMED_MARKER(CodeSpec.of("XINI0002", Severity.ERROR, "malformed `#xini` marker",
            "{problem}")),

    /**
     * Reports a marker outside the only permitted marker positions.
     */
    MISPLACED_MARKER(CodeSpec.of("XINI0003", Severity.ERROR, "`#xini` marker outside the marker position",
            "`#xini` must be on the first line of the file, or on the second after a `#!` line")),

    /**
     * Warns that a marker-like line is interpreted as an ordinary comment.
     */
    MARKER_IS_COMMENT(CodeSpec.of("XINI0004", Severity.WARNING, "`#xini` line read as a comment",
            "`#xini` on line {line} is a comment; the marker is only recognised on the first line, or on the second "
                    + "after a `#!` line")),

    /**
     * Warns that a XINI file has no explicit marker.
     */
    MISSING_MARKER(CodeSpec.of("XINI0005", Severity.WARNING, "file without a `#xini` marker",
            "{file} has no `#xini` marker and is read as XINI version 1"),
            new LintInfo("missing-marker", LintLevel.WARN, null)),

    /**
     * Reports a missing marker when host policy requires one.
     */
    MARKER_REQUIRED(CodeSpec.of("XINI0006", Severity.ERROR, "missing `#xini` marker that the host requires",
            "{file} has no `#xini` marker, which this host requires")),

    /**
     * Notes that a forced INI level ignores a marker.
     */
    FORCED_INI_LEVEL(CodeSpec.of("XINI0007", Severity.INFO, "`#xini` marker ignored at a forced INI level",
            "the host forces INI level; the `#xini` marker is a comment")),

    /**
     * Reports source bytes that are malformed in the selected character set.
     */
    MALFORMED_INPUT(CodeSpec.of("XINI0010", Severity.ERROR, "malformed encoded input",
            "malformed {charset} input at byte {offset}")),

    /**
     * Reports a forbidden control character in XINI source text.
     */
    CONTROL_CHARACTER(CodeSpec.of("XINI0011", Severity.ERROR, "control character in source text",
            "control character U+{code} is not allowed here; use an escape inside a string")),

    /**
     * Warns that one trailing end-of-file character is ignored.
     */
    EOF_CHARACTER(CodeSpec.of("XINI0012", Severity.WARNING, "trailing end-of-file character",
            "end-of-file character U+001A is ignored")),

    /**
     * Reports a Unicode text-flow control character.
     */
    TEXT_FLOW_CONTROL(CodeSpec.of("XINI0013", Severity.ERROR, "text-flow control character",
            "text-flow control character U+{code} in {construct}")),

    /**
     * Reports a section header that reaches its line end without a closing bracket.
     */
    UNCLOSED_SECTION_HEADER(CodeSpec.of("XINI0020", Severity.ERROR, "section header is not closed",
            "section header is not closed; missing `]`")),

    /**
     * Reports non-comment text after a complete section header.
     */
    TEXT_AFTER_SECTION_HEADER(CodeSpec.of("XINI0021", Severity.ERROR, "text after a section header",
            "unexpected text after the section header")),

    /**
     * Warns about an INI reference-profile key without a delimiter or value.
     */
    KEY_WITHOUT_VALUE(CodeSpec.of("XINI0022", Severity.WARNING, "key without `=`",
            "key {key} has no `=`; it is stored without a value")),

    /**
     * Reports an entry that requires but lacks a delimiter.
     */
    MISSING_DELIMITER(CodeSpec.of("XINI0023", Severity.ERROR, "entry without `=` or `:`",
            "`=` or `:` is missing after {key}")),

    /**
     * Reports an entry delimiter with no key before it.
     */
    EMPTY_KEY(CodeSpec.of("XINI0024", Severity.ERROR, "empty key", "empty key before {delimiter}")),

    /**
     * Reports non-comment text after a closed value form.
     */
    TEXT_AFTER_VALUE(CodeSpec.of("XINI0026", Severity.ERROR, "text after a closed value",
            "unexpected text after {form}")),

    /**
     * Warns that a bare value starts like an inline comment but remains data.
     */
    COMMENT_LIKE_VALUE(CodeSpec.of("XINI0028", Severity.WARNING, "value that looks like a comment",
            "the value starts with {char} and is not a comment"),
            new LintInfo("comment-like-value", LintLevel.WARN, null)),

    /**
     * Reports a character outside the bare-name production.
     */
    INVALID_NAME_CHARACTER(CodeSpec.of("XINI0029", Severity.ERROR, "invalid character in a name",
            "{char} cannot stand in a name without quotes")),

    /**
     * Reports a character that cannot start any token in the active mode.
     */
    UNEXPECTED_CHARACTER(CodeSpec.of("XINI0030", Severity.ERROR, "unexpected character",
            "unexpected character {char}")),

    /**
     * Reports a token other than the one required by the grammar.
     */
    EXPECTED_TOKEN(CodeSpec.of("XINI0031", Severity.ERROR, "unexpected token",
            "expected {expected}, found {found}")),

    /**
     * Reports that one frontend resource limit was exceeded.
     */
    LIMIT_EXCEEDED(CodeSpec.of("XINI0040", Severity.ERROR, "frontend limit exceeded",
            "{file} exceeds the limit of {max} {unit}")),

    /**
     * Reports the reserved annotation sigil in key position.
     */
    RESERVED_ANNOTATION(CodeSpec.of("XINI0050", Severity.ERROR, "reserved `@` annotation",
            "`@` annotations are reserved; modifiers are written as bare words")),

    /**
     * Reports the reserved append assignment operator.
     */
    RESERVED_APPEND(CodeSpec.of("XINI0051", Severity.ERROR, "reserved `+=` assignment",
            "`+=` is reserved; write the complete value")),

    /**
     * Reports a line that starts with the reserved attribute openers {@code #[} or {@code #![}.
     */
    RESERVED_ATTRIBUTE(CodeSpec.of("XINI0052", Severity.ERROR, "reserved attribute line",
            "attributes `#[...]` are reserved for a later XINI version")),

    /**
     * Reports a name that only files of a later language version may use.
     *
     * @since 0.2.0
     */
    NEEDS_VERSION(CodeSpec.of("XINI0008", Severity.ERROR, "name that needs a later language version",
            "{member} needs language version {n}; this file declares {m}")),

    /**
     * Warns about a deprecated feature that a file still uses.
     *
     * @since 0.2.0
     */
    DEPRECATED_FEATURE(CodeSpec.of("XINI0009", Severity.WARNING, "deprecated feature",
            "{name} is deprecated since XINI {line}: {reason}"),
            new LintInfo("deprecated-feature", LintLevel.WARN, null));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint policy for configurable warnings.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint code declaration.
     *
     * @param spec declaration metadata
     */
    XiniSyntaxCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one code declaration and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null} for a non-lint code
     */
    XiniSyntaxCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = spec;
        this.lint = lint;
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
     * Returns configurable lint policy where the diagnostic is a lint.
     *
     * @return lint metadata for {@link #MISSING_MARKER} and {@link #COMMENT_LIKE_VALUE}; otherwise {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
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
