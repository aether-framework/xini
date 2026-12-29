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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

/**
 * Declares diagnostics raised while typed schemas validate configurations.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. Schema validation reports independent
 * key problems together and never includes a secret value in diagnostic data.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniSchemaCodes implements CodeDeclaration {

    /**
     * Reports a required declared key that is absent.
     */
    KEY_MISSING(CodeSpec.of("XINI5060", Severity.ERROR, "required key missing from the configuration",
            "required key {key} is missing")),

    /**
     * Reports a key whose node cannot be decoded with its declared codec.
     */
    WRONG_TYPE(CodeSpec.of("XINI5061", Severity.ERROR, "key with another type than the schema declares",
            "{key} cannot be read as {expected}")),

    /**
     * Reports a decoded value that fails a declared constraint.
     */
    CONSTRAINT_VIOLATED(CodeSpec.of("XINI5062", Severity.ERROR, "value that violates a constraint of the schema",
            "{key} must {rule}")),

    /**
     * Reports a key that no schema declaration or open prefix claims.
     */
    UNKNOWN_KEY(CodeSpec.of("XINI5063", Severity.WARNING, "key the schema does not declare",
            "unknown key {key}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores immutable declaration metadata.
     *
     * @param spec declaration metadata
     */
    XiniSchemaCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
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
