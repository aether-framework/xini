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
import org.jetbrains.annotations.NotNull;

/**
 * Declares syntax diagnostics for conditional groups and their condition expressions.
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
public enum XiniPreprocessSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a branch or closer without an open conditional group.
     */
    BRANCH_WITHOUT_OPENER(CodeSpec.of("XINI1710", Severity.ERROR,
            "conditional directive without an opener", "{name} without a matching `#if`")),

    /**
     * Reports a branch placed after the fallback branch.
     */
    BRANCH_AFTER_ELSE(CodeSpec.of("XINI1711", Severity.ERROR,
            "conditional branch after the else branch", "{name} after `#else`")),

    /**
     * Reports an open conditional group at the end of its file.
     */
    UNCLOSED_GROUP(CodeSpec.of("XINI1712", Severity.ERROR, "conditional group is not closed",
            "{name} is not closed by `#endif`")),

    /**
     * Reports a conditional-group opener beyond the configured structural limit.
     */
    GROUPS_TOO_DEEP(CodeSpec.of("XINI1713", Severity.ERROR, "conditional groups nested too deeply",
            "conditional groups nested deeper than {limit}")),

    /**
     * Reports a conditional directive without its required argument.
     */
    MISSING_CONDITION(CodeSpec.of("XINI1714", Severity.ERROR,
            "conditional directive without its argument", "{name} needs a {what}")),

    /**
     * Reports content whose containing section differs between conditional branches.
     */
    UNDETERMINED_SECTION(CodeSpec.of("XINI1715", Severity.ERROR, "entry in an undetermined section",
            "entry after a conditional group that contains a section header; repeat the section header")),

    /**
     * Reports a line in a list or map that starts with the name of a directive.
     *
     * @since 0.2.0
     */
    DIRECTIVE_IN_VALUE(CodeSpec.of("XINI1717", Severity.ERROR, "conditional directive between brackets",
            "{name} cannot stand between brackets or braces")),

    /**
     * Reports malformed or unsupported condition syntax.
     */
    INVALID_CONDITION(CodeSpec.of("XINI1720", Severity.ERROR, "invalid condition",
            "this condition is not valid: {reason}")),

    /**
     * Reports condition nesting beyond the effective parser limit.
     */
    CONDITION_TOO_DEEP(CodeSpec.of("XINI1725", Severity.ERROR, "condition nested too deeply",
            "condition nested deeper than {limit}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one immutable declaration.
     *
     * @param spec declaration metadata
     */
    XiniPreprocessSyntaxCodes(@NotNull final CodeSpec spec) {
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
