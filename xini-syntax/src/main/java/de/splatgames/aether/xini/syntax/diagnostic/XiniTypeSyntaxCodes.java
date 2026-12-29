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
 * Declares type diagnostics raised by the XINI lexer and parser.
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
public enum XiniTypeSyntaxCodes implements CodeDeclaration {

    /**
     * Reports source that does not form a syntactic type reference.
     */
    MALFORMED_TYPE(CodeSpec.of("XINI1101", Severity.ERROR, "malformed type",
            "{problem}")),
    /**
     * Reports a committed unit declaration whose head, body or trailer is malformed.
     */
    MALFORMED_UNIT_DECLARATION(CodeSpec.of("XINI1120", Severity.ERROR, "malformed unit declaration",
            "this `unit` is not written correctly; expected {expected}")),
    /**
     * Reports a unit declaration written after the first section header.
     */
    UNIT_DECLARATION_AFTER_SECTION(CodeSpec.of("XINI1131", Severity.ERROR, "misplaced unit declaration",
            "a unit declaration must stand before the first section"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniTypeSyntaxCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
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
     * Returns no lint policy because all type-syntax codes are errors.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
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
