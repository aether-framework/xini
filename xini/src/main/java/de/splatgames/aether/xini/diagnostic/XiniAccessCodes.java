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
 * Declares diagnostics raised while configuration values are accessed.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. Applications normally compare the string
 * identifier exposed by an exception rather than importing this declaration enum.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainAccessCode :
 * return XiniCodeSpace.SPACE.explanation(XiniAccessCodes.KEY_MISSING)
 *         .startsWith("# XINI5000");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniAccessCodes implements CodeDeclaration {

    /**
     * Reports a required configuration key that is absent or has no value.
     */
    KEY_MISSING(CodeSpec.of("XINI5000", Severity.ERROR, "key that does not exist",
            "key {key} does not exist")),

    /**
     * Reports a value whose type differs from the requested type.
     */
    TYPE_MISMATCH(CodeSpec.of("XINI5001", Severity.ERROR, "value of another type than the one read",
            "{key} is of type {found}, the application reads it as {expected}")),

    /**
     * Reports a numeric magnitude or character that cannot be represented by the requested type.
     */
    NOT_REPRESENTABLE(CodeSpec.of("XINI5002", Severity.ERROR,
            "value that is not representable in the type read", "{key} does not fit {expected}")),

    /**
     * Reports text outside the grammar of a lenient accessor.
     */
    NOT_LENIENT(CodeSpec.of("XINI5003", Severity.ERROR, "text that cannot be read leniently as the type",
            "{key} cannot be read leniently as {expected}")),

    /**
     * Reports a computed key read while scripts are denied.
     */
    SCRIPT_DENIED(CodeSpec.of("XINI5004", Severity.ERROR, "computed key that cannot be read",
            "computed key {key} cannot be read: scripts are not allowed for its file")),

    /**
     * Reports a function handle requested for a key that is no {@code fn} or {@code mut fn}.
     */
    NOT_A_FUNCTION(CodeSpec.of("XINI5005", Severity.ERROR, "key that is not a function",
            "{path} is not a function")),

    /**
     * Reports a call refused before anything ran because of the number or the types of its arguments.
     */
    CALL_ARGUMENTS(CodeSpec.of("XINI5006", Severity.ERROR, "arguments that do not fit the function",
            "{detail}")),

    /**
     * Reports text that does not uniquely name an enum constant.
     */
    ENUM_CONSTANT_UNKNOWN(CodeSpec.of("XINI5007", Severity.ERROR, "text that names no constant of the enum",
            "{key} names no constant of {expected}")),

    /**
     * Reports an attempt to replace a plain value as a computed expression.
     */
    NOT_COMPUTED(CodeSpec.of("XINI5008", Severity.ERROR, "key is not a computed value",
            "{path} is not a computed value")),

    /**
     * Reports a call of a writing function that may not write: from a snapshot, or without the host's write grant.
     */
    WRITE_NOT_ALLOWED(CodeSpec.of("XINI5009", Severity.ERROR, "writing function that may not write",
            "{path} may not write keys: {reason}")),

    /**
     * Reports diagnostics omitted after a per-load report limit was reached.
     */
    REPORT_LIMIT_REACHED(CodeSpec.of("XINI5010", Severity.INFO,
            "diagnostics left out after the report limit",
            "{count} further {kind} not reported; a load reports at most {max}")),

    /**
     * Reports an internal diagnostic that reached the facade without a declared code.
     */
    INTERNAL_ERROR(CodeSpec.of("XINI5011", Severity.BUG, "internal error", "internal error")),

    /**
     * Reports a call through a function handle whose function now has other parameter or result types.
     *
     * @since 0.2.0
     */
    SIGNATURE_CHANGED(CodeSpec.of("XINI5013", Severity.ERROR, "function whose signature changed since the handle",
            "the signature of {path} changed since the handle was made: {old} is now {new}")),

    /**
     * Reports a load, reload or save that ended because the host cancelled it or the thread was interrupted.
     *
     * @since 0.2.0
     */
    CANCELLED(CodeSpec.of("XINI5014", Severity.ERROR, "operation that was cancelled", "the operation was cancelled"));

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
    XiniAccessCodes(@NotNull final CodeSpec spec) {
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
