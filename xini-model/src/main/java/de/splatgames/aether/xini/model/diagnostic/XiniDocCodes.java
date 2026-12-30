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
 * Declares the diagnostics of the documentation check: links, tags, examples, limits, secrets and missing docs.
 *
 * <p>The check reads the doc comments and file docs of the files of a load at version 1.1 or later. It runs only when
 * it is asked for; a load that does not ask reports none of these codes. Every code except {@code XINI0126} and
 * {@code XINI0127} is a lint, and {@code XINI0128} is allowed by default. {@code XINI0127} is an error that no lint
 * level lowers, and its message names the key, never the value.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. Each constant is immutable
 * and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniDocCodes implements CodeDeclaration {

    /**
     * Warns about a link whose target names nothing, or whose destination is neither a target nor an allowed URL.
     */
    BROKEN_LINK(CodeSpec.of("XINI0120", Severity.WARNING, "unresolved doc link", "unresolved link {target}"),
            new LintInfo("broken-doc-link", LintLevel.WARN, null)),

    /**
     * Warns about a link whose target names declarations of more than one kind.
     */
    AMBIGUOUS_LINK(CodeSpec.of("XINI0121", Severity.WARNING, "ambiguous doc link", "{target} names {kinds}"),
            new LintInfo("ambiguous-doc-link", LintLevel.WARN, null)),

    /**
     * Warns about a link in the doc of a {@code pub} member to a member that other files cannot see.
     */
    PRIVATE_LINK(CodeSpec.of("XINI0122", Severity.WARNING, "doc link to a member other files cannot see",
            "the doc of pub member {member} links to {target}, which other files cannot see"),
            new LintInfo("private-doc-link", LintLevel.WARN, null)),

    /**
     * Warns about an unknown tag or an unknown option of an example.
     */
    UNKNOWN_TAG(CodeSpec.of("XINI0123", Severity.WARNING, "unknown doc tag", "unknown {kind} {name}"),
            new LintInfo("unknown-doc-tag", LintLevel.WARN, null)),

    /**
     * Warns about a tag that breaks its rule.
     */
    INVALID_TAG(CodeSpec.of("XINI0124", Severity.WARNING, "invalid doc tag", "{tag} {detail}"),
            new LintInfo("invalid-doc-tag", LintLevel.WARN, null)),

    /**
     * Warns about an example that is no file or does not pass.
     */
    BROKEN_EXAMPLE(CodeSpec.of("XINI0125", Severity.WARNING, "broken doc example",
            "example {n} of {target} {detail}"), new LintInfo("broken-doc-example", LintLevel.WARN, null)),

    /**
     * Warns about documentation beyond one of its limits.
     */
    LIMIT(CodeSpec.of("XINI0126", Severity.WARNING, "documentation beyond its limit",
            "the documentation of {target} exceeds {limit}")),

    /**
     * Reports documentation that repeats the value of a {@code secret} key.
     */
    SECRET_IN_DOC(CodeSpec.of("XINI0127", Severity.ERROR, "secret value in documentation",
            "the documentation contains the value of secret key {path}")),

    /**
     * Reports a member or a module without documentation, when the lint is enabled.
     */
    MISSING_DOCS(CodeSpec.of("XINI0128", Severity.WARNING, "missing documentation", "{member} has no documentation"),
            new LintInfo("missing-docs", LintLevel.ALLOW, null));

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
    XiniDocCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and its optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null} for a code that is no lint
     */
    XiniDocCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * Returns the lint policy where the code is a lint.
     *
     * @return lint metadata, or {@code null} for {@code XINI0126} and {@code XINI0127}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
