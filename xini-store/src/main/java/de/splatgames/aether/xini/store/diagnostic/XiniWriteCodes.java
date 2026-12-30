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

import java.util.Objects;

/**
 * Declares diagnostics raised while a requested configuration change is planned.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. No declaration is a configurable lint.
 * Constants are immutable and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniWriteCodes implements CodeDeclaration {

    /**
     * Reports a change below a read-only modifier.
     */
    READ_ONLY(CodeSpec.of("XINI4000", Severity.ERROR, "key or section is read-only",
            "{path} is read-only")),

    /**
     * Reports a value that does not fit the key type.
     */
    TYPE_MISMATCH(CodeSpec.of("XINI4001", Severity.ERROR, "value does not fit the type of the key",
            "{path} has type {expected}, the value is {found}")),

    /**
     * Reports a computed or script item that cannot be set.
     */
    NOT_SETTABLE(CodeSpec.of("XINI4002", Severity.ERROR, "computed key, function or check cannot be set",
            "{path} is {form} and cannot be set")),

    /**
     * Reports a source that cannot accept a persistent change.
     *
     * <p>{@code target} is the changed key path in code style; only a replacement of a whole text, which changes no
     * single key, names the file there. {@code reason} is prose. The file that cannot be written is named by a note.
     */
    NOT_WRITABLE(CodeSpec.of("XINI4003", Severity.ERROR, "defining file is not writable",
            "{target} cannot be written: {reason}")),

    /**
     * Reports a policy refusal or an illegal policy target.
     */
    REFUSED_BY_POLICY(CodeSpec.of("XINI4004", Severity.ERROR,
            "change refused by the write policy, or the policy's target is not legal",
            "the change of {path} was refused: {reason}")),

    /**
     * Reports a value or name that INI text cannot represent.
     */
    NOT_INI_TEXT(CodeSpec.of("XINI4005", Severity.ERROR, "value cannot be written at INI level",
            "{path} cannot be written to the INI file {file}: {reason}")),

    /**
     * Reports a value that the target charset cannot encode.
     */
    UNENCODABLE(CodeSpec.of("XINI4006", Severity.ERROR,
            "value contains a character the file's charset cannot encode",
            "the value of {path} contains a character that {charset} cannot encode")),

    /**
     * Reports removal of a required key.
     */
    REQUIRED(CodeSpec.of("XINI4007", Severity.ERROR, "required key cannot be removed",
            "{path} is required and cannot be removed")),

    /**
     * Reports a selected target outside the loaded graph.
     */
    OUTSIDE_GRAPH(CodeSpec.of("XINI4008", Severity.ERROR, "target file is not part of the load graph",
            "{file} is not part of the load graph")),

    /**
     * Warns that a deprecated key was changed.
     */
    DEPRECATED_WRITTEN(CodeSpec.of("XINI4009", Severity.WARNING, "a deprecated key was written",
            "{path} is deprecated: {message}")),

    /**
     * Reports a target that cannot name a quantity type.
     */
    QUANTITY_TYPE_UNNAMED(CodeSpec.of("XINI4012", Severity.ERROR,
            "a new key of a quantity type cannot be written: the target file cannot name the quantity type",
            "{file} cannot name the quantity type {type} of {path}")),

    /**
     * Reports a change of a configuration that was loaded without one of the files it includes.
     *
     * <p>The keys and modifiers of the missing file are unknown, so a saved change could define a key a second time
     * or override a protected one.
     *
     * @since 0.2.0
     */
    INCLUDE_UNRESOLVED(CodeSpec.of("XINI4013", Severity.ERROR,
            "a configuration with an include that could not be loaded cannot be changed",
            "{path} cannot be changed: the include of {request} could not be loaded"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one diagnostic declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniWriteCodes(@NotNull final CodeSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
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
