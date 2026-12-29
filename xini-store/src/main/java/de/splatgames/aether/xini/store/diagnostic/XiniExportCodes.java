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

package de.splatgames.aether.xini.store.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

/**
 * Declares diagnostics for exporting a resolved configuration as JSON or flattened XINI.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. None of the declarations is a
 * configurable lint, and every constant is an error: an export that raises one of them produces no text at all.
 * No argument of any message holds the value of a key; messages name key paths, counts, limits and value kinds
 * only. Each constant is immutable and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainExportCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniExportCodes.EXPORT_TOO_LARGE);
 * return explanation.startsWith("# XINI4105");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniExportCodes implements CodeDeclaration {

    /**
     * Reports computed keys whose values cannot be evaluated because their file does not run scripts.
     */
    COMPUTED_NOT_EVALUABLE(CodeSpec.of("XINI4100", Severity.ERROR,
            "computed keys cannot be evaluated under their script mode",
            "script mode allow is required to export the evaluated value of {count}: {paths}")),

    /**
     * Reports a computed key for which the caller supplied no evaluated value.
     */
    COMPUTED_VALUE_MISSING(CodeSpec.of("XINI4101", Severity.ERROR, "no value was supplied for a computed key",
            "no evaluated value was supplied for the computed key {path}")),

    /**
     * Reports a computed key whose script source is withheld by script mode deny.
     */
    SCRIPT_SOURCE_UNAVAILABLE(CodeSpec.of("XINI4102", Severity.ERROR,
            "the script source is not available under script mode deny",
            "the script source of {path} is not available: its file runs under script mode deny")),

    /**
     * Reports a value that the chosen export format cannot write.
     */
    VALUE_NOT_EXPORTABLE(CodeSpec.of("XINI4103", Severity.ERROR, "the value cannot be written in this export format",
            "{path} holds a {kind} value, which {format} export cannot write")),

    /**
     * Reports a configuration that is not loaded, truncated by a limit, or holds a key without a value.
     */
    SNAPSHOT_INCOMPLETE(CodeSpec.of("XINI4104", Severity.ERROR, "an incomplete configuration cannot be exported",
            "the configuration cannot be exported: {reason}")),

    /**
     * Reports an export that would exceed its output limit.
     */
    EXPORT_TOO_LARGE(CodeSpec.of("XINI4105", Severity.ERROR, "the export exceeds its output limit",
            "the export exceeds the limit of {limit} characters")),

    /**
     * Reports a computed key whose script needs something that a flattened file does not supply again.
     */
    SCRIPT_ITEM_NOT_CARRIED(CodeSpec.of("XINI4106", Severity.ERROR,
            "the script of a computed key cannot be written as source",
            "the script of {path} cannot be written as source: {reason}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one diagnostic declaration.
     *
     * @param spec declaration metadata
     */
    XiniExportCodes(@NotNull final CodeSpec spec) {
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
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
