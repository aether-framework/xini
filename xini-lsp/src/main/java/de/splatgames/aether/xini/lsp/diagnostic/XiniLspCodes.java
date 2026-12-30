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

package de.splatgames.aether.xini.lsp.diagnostic;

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
 * Declares the diagnostics the XINI language server adds to those of the model.
 *
 * <p>The identifiers of these codes and their explanations are stable; the Java type that declares them is internal to
 * the server and may change in any release. Most are editor presentation, not findings about the file: a library
 * load of the same file never reports them, and the only source text they quote is a name.
 * {@link #LIBRARY_SOURCE_PROBLEM} and {@link #LIBRARY_LINK_UNRESOLVED} are reported for the source files of the
 * standard library only; their messages name a declaration or a link of such a file.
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
public enum XiniLspCodes implements CodeDeclaration {

    /**
     * Marks the body of a conditional branch that is not taken under the current symbols, so the editor greys it.
     */
    INACTIVE_BRANCH(CodeSpec.of("XINI7200", Severity.HINT,
            "inactive conditional branch",
            "this branch is inactive under the current symbols")),

    /**
     * Reports how many diagnostics of one check were dropped by the per-check bound of the language server.
     */
    DIAGNOSTICS_OMITTED(CodeSpec.of("XINI7201", Severity.INFO,
            "diagnostics omitted",
            "diagnostics of this check not shown: {count}")),

    /**
     * Marks the name of a declaration, an import or a parameter that nothing uses, so the editor greys it.
     *
     * @since 0.2.0
     */
    UNUSED_NAME(CodeSpec.of("XINI7202", Severity.HINT,
            "unused name",
            "{what} is never used")),

    /**
     * Reports a declaration or an item in a source file of the standard library that the library cannot have: a key
     * or a section, a function that has neither a body nor {@code #[intrinsic]}.
     *
     * @since 0.2.0
     */
    LIBRARY_SOURCE_PROBLEM(CodeSpec.of("XINI7203", Severity.ERROR,
            "problem in a source file of the standard library",
            "{problem}")),

    /**
     * Reports a documentation link in a source file of the standard library that names no declaration.
     *
     * @since 0.2.0
     */
    LIBRARY_LINK_UNRESOLVED(CodeSpec.of("XINI7204", Severity.WARNING,
            "documentation link without a declaration",
            "no declaration is named {link}")),

    /**
     * Tells at a declaration, an import or a unit that the standard library has the name too.
     *
     * @since 0.2.0
     */
    ALSO_IN_PRELUDE(CodeSpec.of("XINI7205", Severity.HINT,
            "name that the standard library has too",
            "{name} is also in {prelude} since XINI {version}; {path} is the one of the library")),

    /**
     * Tells at a local variable that the only thing done with it is to hand its value back in the next statement.
     *
     * @since 0.2.0
     */
    REDUNDANT_VARIABLE(CodeSpec.of("XINI7206", Severity.HINT,
            "redundant local variable",
            "local variable {name} is redundant"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata; language-server declarations are not configurable lints.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniLspCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniLspCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * @return {@code null} for every language-server declaration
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
