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
 * Declares section and path diagnostics raised by the XINI lexer and parser.
 *
 * <p>Identifiers, severities, summaries and templates are stable API. Constants are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniPathSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a path with a leading, doubled, trailing or empty quoted segment.
     */
    EMPTY_PATH_SEGMENT(CodeSpec.of("XINI1200", Severity.ERROR, "empty path segment",
            "a name is missing here")),

    /**
     * Reports an explicit bidirectional text-flow control in a name.
     */
    BIDI_CONTROL_IN_NAME(CodeSpec.of("XINI1207", Severity.ERROR,
            "bidirectional control character in a name", "bidirectional control character in a name")),

    /**
     * Reports the reserved relative-section spelling.
     */
    RELATIVE_SECTION(CodeSpec.of("XINI1210", Severity.ERROR, "reserved relative section",
            "relative sections are reserved; write the full path")),

    /**
     * Reports the reserved array-of-sections spelling.
     */
    SECTION_ARRAY(CodeSpec.of("XINI1211", Severity.ERROR, "reserved array of sections",
            "arrays of sections are reserved; use named sub-sections")),

    /**
     * Reports a reserved block opener behind a completed section header.
     */
    SECTION_BLOCK(CodeSpec.of("XINI1212", Severity.ERROR, "reserved section block",
            "section blocks are reserved")),

    /**
     * Reports a quoted section qualifier written without a separating dot.
     */
    QUALIFIED_SECTION(CodeSpec.of("XINI1213", Severity.ERROR, "qualified section",
            "qualified sections are not supported; write {form}")),

    /**
     * Reports a repeated section under the {@code configparser} profile.
     */
    DUPLICATE_SECTION(CodeSpec.of("XINI1215", Severity.ERROR, "duplicate section",
            "section {name} is defined twice (profile `configparser`)")),

    /**
     * Reports a repeated key inside one section under the {@code configparser} profile.
     */
    DUPLICATE_KEY(CodeSpec.of("XINI1216", Severity.ERROR, "duplicate key",
            "key {key} is defined twice in section {name} (profile `configparser`)")),

    /**
     * Reports a root entry under the {@code configparser} profile.
     */
    ENTRY_BEFORE_SECTION(CodeSpec.of("XINI1217", Severity.ERROR, "entry before the first section",
            "entry before the first section (profile `configparser`)")),

    /**
     * Warns that a closed section header has no name and therefore selects the root section.
     */
    EMPTY_SECTION_NAME(CodeSpec.of("XINI1218", Severity.WARNING, "empty section name",
            "an empty section name selects the root section")),

    /**
     * Warns that {@code DEFAULT} has no inheritance semantics in this profile.
     */
    DEFAULT_SECTION(CodeSpec.of("XINI1219", Severity.WARNING, "ordinary DEFAULT section",
            "section `DEFAULT` is an ordinary section here")),

    /**
     * Warns that text behind a closed section header has no effect under the {@code windows} profile.
     */
    IGNORED_HEADER_TEXT(CodeSpec.of("XINI1220", Severity.WARNING, "ignored text after a section header",
            "text after the section header is ignored")),

    /**
     * Warns that a later section of the same name defines nothing under the {@code windows} profile.
     */
    REPEATED_SECTION(CodeSpec.of("XINI1221", Severity.WARNING, "repeated section",
            "section {name} is repeated; only the first one counts")),

    /**
     * Warns that entries above the first section header define nothing under the {@code windows} profile.
     */
    IGNORED_LEADING_ENTRIES(CodeSpec.of("XINI1222", Severity.WARNING, "ignored entries before the first section",
            "entries before the first section are ignored"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint policy, reserved for path lints added to the enum.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniPathSyntaxCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and its optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     */
    XiniPathSyntaxCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * Returns the shared XINI code space.
     *
     * @return {@link XiniCodeSpace#SPACE}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns configurable lint metadata when present.
     *
     * @return lint metadata, or {@code null} for a non-lint declaration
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
