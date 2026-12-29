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

package de.splatgames.aether.xini.isolation.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares diagnostics produced while encoding and decoding XINI isolation payloads and while running scripts in a
 * worker process.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. A malformed payload is described only by
 * fixed reason text and a structural JSON pointer. Neither a declaration nor a bound message argument contains a value
 * carried by the payload. Framework transport failures are reported by the isolation executor with their framework code
 * in a note rather than as the primary code.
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
public enum XiniIsolationCodes implements CodeDeclaration {

    /**
     * Reports a payload that does not follow the XINI wire format.
     */
    MALFORMED_MESSAGE(CodeSpec.of("XINI6000", Severity.ERROR,
            "a message across the isolation boundary does not follow the XINI wire format",
            "the isolation message is malformed: {reason} at {pointer}")),

    /**
     * Reports a payload using another XINI wire version.
     */
    VERSION_MISMATCH(CodeSpec.of("XINI6001", Severity.ERROR,
            "the worker and the host speak different XINI wire versions",
            "the isolation message has an unsupported wire version: {reason}")),

    /**
     * Reports a model value that cannot be represented by the isolation protocol.
     */
    VALUE_NOT_TRANSFERABLE(CodeSpec.of("XINI6002", Severity.ERROR,
            "a value cannot cross the isolation boundary",
            "the value of {path} cannot cross the isolation boundary: {reason}")),

    /**
     * Reports a script worker that could not be started; the framework code travels in a note.
     */
    WORKER_NOT_STARTED(CodeSpec.of("XINI6003", Severity.ERROR,
            "the script worker could not be started",
            "the script worker could not be started")),

    /**
     * Reports a script worker that ended, or was refused, before it answered; the framework code travels in a note.
     */
    WORKER_ENDED(CodeSpec.of("XINI6004", Severity.ERROR,
            "the script worker ended before it answered",
            "the script worker ended before it answered")),

    /**
     * Reports a script worker stopped at a hard process limit, named by its display text.
     */
    WORKER_LIMIT(CodeSpec.of("XINI6005", Severity.ERROR,
            "the script worker exceeded a hard limit",
            "the script worker exceeded its {limit} limit")),

    /**
     * Reports a worker answer that the host's own program does not accept.
     */
    ANSWER_REJECTED(CodeSpec.of("XINI6006", Severity.ERROR,
            "the script worker's answer does not fit this configuration",
            "the script worker's answer does not fit this configuration")),

    /**
     * Reports a configuration state that has no form a worker can receive.
     */
    STATE_NOT_SHIPPABLE(CodeSpec.of("XINI6007", Severity.ERROR,
            "this configuration state cannot be sent to a script worker",
            "this configuration state cannot be sent to a script worker")),

    /**
     * Reports files whose effective script modes a worker cannot reproduce.
     */
    MODES_NOT_APPLICABLE(CodeSpec.of("XINI6008", Severity.ERROR,
            "the files of this load need script modes a worker cannot apply",
            "the files of this load need script modes a worker cannot apply"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata; isolation declarations are not configurable lints.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniIsolationCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniIsolationCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * Returns the one XINI code space through the granted runtime layer.
     *
     * @return the shared XINI code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniRuntimeCodes.INTEGER_OVERFLOW.space();
    }

    /**
     * Returns configurable lint policy.
     *
     * @return {@code null} for every isolation declaration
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
