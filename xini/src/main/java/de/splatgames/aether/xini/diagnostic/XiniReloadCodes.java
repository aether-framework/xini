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
 * Declares diagnostics raised when a configuration reads its files again.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. The messages name paths and never hold a
 * configuration value. A merging save reports {@link #CHANGE_DROPPED} as an error, because it then writes nothing.
 * A save raises {@link #KEEPS_CHANGING} as well.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniReloadCodes implements CodeDeclaration {

    /**
     * Precedes the errors of files that could not be loaded again.
     */
    PREVIOUS_KEPT(CodeSpec.of("XINI4060", Severity.INFO, "reload failed, the previous configuration stays in effect",
            "the previous configuration stays in effect")),

    /**
     * Reports unsaved changes that a reload without {@code keepPending} removed.
     */
    UNSAVED_DROPPED(CodeSpec.of("XINI4061", Severity.WARNING, "unsaved changes were dropped by a reload",
            "{count} unsaved changes were dropped")),

    /**
     * Reports one pending or volatile change that the new files do not accept.
     */
    CHANGE_DROPPED(CodeSpec.of("XINI4062", Severity.WARNING, "a pending change or overlay no longer applies",
            "the change to {path} no longer applies")),

    /**
     * Stops a save or a reload whose checks never saw the state that was current when they ended.
     */
    KEEPS_CHANGING(CodeSpec.of("XINI4063", Severity.ERROR, "configuration keeps changing while its files are checked",
            "the configuration was changed again and again while its files were checked"));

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
    XiniReloadCodes(@NotNull final CodeSpec spec) {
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
