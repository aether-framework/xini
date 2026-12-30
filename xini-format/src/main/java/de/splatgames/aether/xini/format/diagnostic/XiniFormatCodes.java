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

package de.splatgames.aether.xini.format.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares diagnostics produced while formatting and verifying XINI source text.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. Formatter diagnostics never include
 * token, comment or value text in their messages. Framework formatter conditions are translated to these declarations,
 * and the framework identifier appears only in a note.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants and declaration metadata are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniFormatCodes implements CodeDeclaration {

    /**
     * Reports syntax-error regions retained without reformatting.
     */
    KEPT_ERROR_REGIONS(CodeSpec.of("XINI7000", Severity.INFO,
            "formatting kept regions with syntax errors unchanged",
            "formatting kept {regions} with syntax errors unchanged")),

    /**
     * Reports a formatter layout that omits a comment.
     */
    COMMENT_DROPPED(CodeSpec.of("XINI7001", Severity.BUG,
            "the formatter would drop a comment",
            "the formatter would drop a comment; the file was left unchanged")),

    /**
     * Reports a formatter layout that emits a comment more than once.
     */
    COMMENT_DUPLICATED(CodeSpec.of("XINI7002", Severity.BUG,
            "the formatter would repeat a comment",
            "the formatter would repeat a comment; the file was left unchanged")),

    /**
     * Reports output whose normalized token sequence differs from the input.
     */
    TOKENS_CHANGED(CodeSpec.of("XINI7003", Severity.BUG,
            "the formatter would change the tokens of the file",
            "the formatter would change the tokens of the file; the file was left unchanged")),

    /**
     * Reports output that changes when formatted a second time.
     */
    NOT_IDEMPOTENT(CodeSpec.of("XINI7004", Severity.BUG,
            "the formatter output is not stable",
            "the formatter output is not stable; the file was left unchanged")),

    /**
     * Reports output that would turn a misplaced marker-like line into the language marker.
     */
    MARKER_POSITION(CodeSpec.of("XINI7005", Severity.WARNING,
            "formatting would move a `#xini` line into the marker position",
            "formatting would move a `#xini` line into the marker position; the file was left unchanged")),

    /**
     * Reports an INI-level file retained by formatter policy.
     */
    INI_LEVEL_KEPT(CodeSpec.of("XINI7006", Severity.INFO,
            "the file is at INI level and was left unchanged",
            "the file is at INI level and was left unchanged")),

    /**
     * Reports output that changes the parser's diagnostic-code multiset.
     */
    DIAGNOSTICS_CHANGED(CodeSpec.of("XINI7007", Severity.BUG,
            "the formatter would change what the parser reports",
            "the formatter would change what the parser reports; the file was left unchanged")),

    /**
     * Reports a declaration that stays as it is because no layout of it is safe.
     *
     * @since 0.2.0
     */
    DECLARATION_KEPT(CodeSpec.of("XINI7008", Severity.INFO,
            "formatting kept a declaration without a safe layout unchanged",
            "formatting kept a declaration without a safe layout unchanged"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata; formatter declarations are not configurable lints.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniFormatCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniFormatCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.lint = lint;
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
     * Returns the single XINI code space.
     *
     * @return the shared XINI code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns configurable lint policy.
     *
     * @return {@code null} for every formatter declaration
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return configured identifier
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
