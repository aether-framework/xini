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
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics for cross-file overriding, grants, section seals, and local definitions.
 *
 * <p>Identifiers, default severities, summaries, and templates are stable API. Each constant is immutable and
 * thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainOverrideCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniOverrideCodes.NOT_OPEN);
 * return explanation.startsWith("# XINI1600");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniOverrideCodes implements CodeDeclaration {

    /**
     * Reports an override of a definition that is closed to the overriding form.
     */
    NOT_OPEN(CodeSpec.of("XINI1600", Severity.ERROR, "definition that is not open for overriding",
            "{path} is not open for overriding")),

    /**
     * Reports a written {@code override} condition without a lower public definition.
     */
    OVERRIDES_NOTHING(CodeSpec.of("XINI1601", Severity.ERROR, "override that overrides nothing",
            "`override` on {path} overrides nothing")),

    /**
     * Reports a script-involved override that omits the checked {@code override} condition.
     */
    OVERRIDE_REQUIRED(CodeSpec.of("XINI1602", Severity.ERROR,
            "script-involved override without override", "overriding a script key needs `override`")),

    /**
     * Reports an override from a file not named by a restricted grant.
     */
    NOT_PERMITTED(CodeSpec.of("XINI1603", Severity.ERROR,
            "override from a file the grant does not name", "{file} may not override {path}")),

    /**
     * Reports a definition below a section sealed in a lower-ranked file.
     */
    SECTION_FINAL(CodeSpec.of("XINI1604", Severity.ERROR,
            "definition below a final section of a lower file",
            "section {section} is final; {path} cannot be defined here")),

    /**
     * Reports a quoted grant target that the resolver snapshot cannot find.
     */
    GRANT_NOT_FOUND(CodeSpec.of("XINI1605", Severity.WARNING,
            "grant to a file that does not exist", "`open` names {path}, which does not exist")),

    /**
     * Reports a required declaration above an already defined value.
     */
    REQUIRED_ALREADY_DEFINED(CodeSpec.of("XINI1606", Severity.ERROR,
            "required on a path a lower file defines", "{path} is required here but already defined in {file}")),

    /**
     * Reports an explicit override between sibling files.
     */
    SIBLING_OVERRIDE(CodeSpec.of("XINI1611", Severity.WARNING,
            "override of a file that is not included",
            "{file} overrides a definition of {other}, which it does not include")),

    /**
     * Reports a local key that would hide a visible key.
     */
    LOCAL_HIDES_KEY(CodeSpec.of("XINI1613", Severity.ERROR,
            "local key that hides a visible key", "local key {path} would hide a key of {file}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one overriding diagnostic declaration.
     *
     * @param spec declaration metadata
     */
    XiniOverrideCodes(@NotNull final CodeSpec spec) {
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
     * Reports that overriding diagnostics are not configurable lints.
     *
     * @return always {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
