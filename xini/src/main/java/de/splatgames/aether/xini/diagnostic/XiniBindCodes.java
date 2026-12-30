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
 * Declares diagnostics raised while Java records and codecs are bound.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. Binding reports all problems it can find
 * in one result so callers can repair a complete record shape at once.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniBindCodes implements CodeDeclaration {

    /**
     * Reports a class that is not a reachable record.
     */
    NOT_BINDABLE(CodeSpec.of("XINI5050", Severity.ERROR, "type that cannot be bound",
            "{type} cannot be bound: {reason}")),

    /**
     * Reports a required record component for which no matching key or section exists.
     */
    COMPONENT_MISSING(CodeSpec.of("XINI5051", Severity.ERROR, "record component without a key",
            "no key for component {component} of {record}")),

    /**
     * Reports multiple names that match one record component.
     */
    COMPONENT_AMBIGUOUS(CodeSpec.of("XINI5052", Severity.ERROR, "two keys for one record component",
            "{first} and {second} both match component {component} of {record}")),

    /**
     * Reports a direct key or section that no record component claims.
     */
    UNKNOWN_KEY(CodeSpec.of("XINI5053", Severity.ERROR, "key that no record component binds",
            "{key} is not bound by any component of {record}")),

    /**
     * Reports a component type for which binding has no built-in or registered codec.
     */
    COMPONENT_UNSUPPORTED(CodeSpec.of("XINI5054", Severity.ERROR, "component type without a codec",
            "component {component} of {record} has type {type}, which binding does not support")),

    /**
     * Reports a value rejected by a codec or canonical record constructor.
     */
    CODEC_REJECTED(CodeSpec.of("XINI5055", Severity.ERROR, "value a codec or record constructor rejected",
            "{node} was rejected: {what}")),

    /**
     * Reports a quantity type whose base type a record registered for its name cannot hold.
     */
    QUANTITY_RECORD_TOO_NARROW(CodeSpec.of("XINI5056", Severity.ERROR, "record too narrow for a quantity type",
            "record {record} cannot hold every value of quantity type {type}: component {component} is {java}, "
                    + "the base type is {base}")),

    /**
     * Reports record or codec binding beyond the supported nesting depth.
     */
    TOO_DEEP(CodeSpec.of("XINI5057", Severity.ERROR, "binding nested too deeply",
            "binding of {path} nests deeper than {limit} records and codecs"));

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
    XiniBindCodes(@NotNull final CodeSpec spec) {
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
