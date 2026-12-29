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
 * Declares diagnostics raised when a change would break the scripts or the checks that read the configuration.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. The messages name paths and never hold a
 * configuration value.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniCommitCodes implements CodeDeclaration {

    /**
     * Refuses a change after which at least one check of the configuration fails; the failed checks follow.
     */
    CHECK_FAILED(CodeSpec.of("XINI4010", Severity.ERROR, "change refused by checks",
            "the change was rolled back: {count} check(s) fail")),

    /**
     * Refuses the removal of a key that a running script reads through a static path.
     */
    STATIC_READER(CodeSpec.of("XINI4011", Severity.ERROR, "key that a script reads cannot be removed",
            "{path} cannot be removed: {reader} reads it through a static path"));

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
    XiniCommitCodes(@NotNull final CodeSpec spec) {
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
     * Returns the stable wire identifier.
     *
     * @return the configured identifier
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
