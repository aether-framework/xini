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
 * Declares syntax diagnostics for the documentation comments of configuration files.
 *
 * <p>Identifiers, severities, summaries and templates are stable API. Constants are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniDocSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a documentation comment that no declaration follows.
     */
    DANGLING_DOC(CodeSpec.of("XINI0100", Severity.ERROR, "doc comment without a declaration",
            "this doc comment documents nothing")),

    /**
     * Reports a line of the file documentation behind the header.
     */
    FILE_DOC_OUTSIDE_HEADER(CodeSpec.of("XINI0101", Severity.ERROR, "file doc outside the header",
            "a file doc stands in the header")),

    /**
     * Reports a documentation comment before several units on one line.
     */
    SHARED_DOC_LINE(CodeSpec.of("XINI0102", Severity.ERROR, "doc comment before several units on one line",
            "a doc comment documents one member, and {name} shares its line")),

    /**
     * Warns about a doc comment in script code that documents nothing, which the documentation check reports.
     */
    DANGLING_SCRIPT_DOC(CodeSpec.of("XINI0103", Severity.WARNING, "doc comment in script code without a target",
            "this doc comment in script code documents nothing"),
            new LintInfo("dangling-doc-comment", LintLevel.WARN, null));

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
     * Stores one immutable declaration that is no lint.
     *
     * @param spec declaration metadata
     */
    XiniDocSyntaxCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one immutable declaration and its optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null} for a code that is no lint
     */
    XiniDocSyntaxCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * Returns the lint policy where the code is a lint.
     *
     * @return lint metadata, or {@code null} for {@code XINI0100} to {@code XINI0102}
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
