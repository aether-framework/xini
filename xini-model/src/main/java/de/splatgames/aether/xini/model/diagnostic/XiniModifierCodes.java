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
 * Declares model diagnostics for modifier combinations, applicability, and required declarations.
 *
 * <p>Identifiers, severities, summaries, and templates are stable API. Each constant is immutable and thread-safe, and
 * {@link #toString()} returns its wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainModifierCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniModifierCodes.OPEN_AND_FINAL);
 * return explanation.startsWith("# XINI1303");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniModifierCodes implements CodeDeclaration {

    /**
     * Reports {@code volatile} combined with inherited or written {@code read-only}.
     */
    VOLATILE_READ_ONLY(CodeSpec.of("XINI1302", Severity.ERROR, "volatile on a read-only path",
            "`volatile` has no effect on a read-only {target}")),
    /**
     * Reports {@code open} combined with inherited or written {@code final}.
     */
    OPEN_AND_FINAL(CodeSpec.of("XINI1303", Severity.ERROR, "open and final on one path",
            "`open` and `final` exclude each other")),
    /**
     * Reports a known modifier on a form that does not accept it.
     */
    NOT_APPLICABLE(CodeSpec.of("XINI1304", Severity.ERROR, "modifier not applicable to this form",
            "{name} cannot be applied to {kind}")),
    /**
     * Reports a secret key with keys below the same path that are not secret.
     *
     * @since 0.2.0
     */
    SECRET_KEY_OPEN_SECTION(CodeSpec.of("XINI1306", Severity.WARNING, "secret key beside a section that is not secret",
            "the key {path} is secret, but not every key below it"),
            new LintInfo("secret-key-section", LintLevel.WARN, null)),
    /**
     * Reports a required declaration that no higher-ranked value fulfils.
     */
    REQUIRED_UNFULFILLED(CodeSpec.of("XINI1310", Severity.ERROR, "required key without a value",
            "required key {path} has no value")),
    /**
     * Reports a required declaration that defines a value.
     */
    REQUIRED_WITH_VALUE(CodeSpec.of("XINI1311", Severity.ERROR, "required key with a value of its own",
            "a `required` key cannot define its own value")),
    /**
     * Reports an override of a path whose lower definition is deprecated.
     */
    DEPRECATED_OVERRIDE(CodeSpec.of("XINI1312", Severity.WARNING, "use of a deprecated path",
            "{path} is deprecated: {message}")),
    /**
     * Reports an accepted data override that omits the explicit condition.
     */
    IMPLICIT_OVERRIDE(CodeSpec.of("XINI1315", Severity.WARNING, "override without override",
            "{path} overrides a definition without `override`"),
            new LintInfo("implicit-override", LintLevel.ALLOW, null)),
    /**
     * Reports an incompatible modifier pair or an optional required type.
     */
    INCOMPATIBLE_MODIFIERS(CodeSpec.of("XINI1316", Severity.ERROR, "modifiers that cannot be combined",
            "{a} and {b} cannot be combined")),
    /**
     * Reports a required declaration without a type annotation.
     */
    REQUIRED_WITHOUT_TYPE(CodeSpec.of("XINI1319", Severity.ERROR, "required declaration without a type",
            "a `required` declaration needs a type"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;
    /**
     * Optional configurable lint metadata.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-configurable modifier diagnostic declaration.
     *
     * @param spec declaration metadata
     */
    XiniModifierCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one modifier diagnostic declaration with optional lint metadata.
     *
     * @param spec declaration metadata
     * @param lint configurable lint metadata
     */
    XiniModifierCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = spec;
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
     * Returns configurable lint metadata for an advisory modifier condition.
     *
     * @return lint metadata, or {@code null} for an unconditional diagnostic
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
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
