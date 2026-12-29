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
 * Declares diagnostics for names that identify XINI files within one load.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. Each constant is immutable and
 * thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainModuleCode :
 * return XiniCodeSpace.SPACE.explanation(XiniModuleCodes.INVALID_MODULE_NAME)
 *         .startsWith("# XINI1500");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniModuleCodes implements CodeDeclaration {

    /**
     * Reports a module name outside the bounded ASCII dotted-name grammar.
     */
    INVALID_MODULE_NAME(CodeSpec.of("XINI1500", Severity.ERROR, "invalid module name",
            "invalid module name {text}: {reason}")),

    /**
     * Reports a module name in the reserved {@code xini} namespace.
     */
    RESERVED_MODULE_NAMESPACE(CodeSpec.of("XINI1501", Severity.ERROR,
            "module name in a reserved namespace", "module names in the namespace `xini` are reserved")),

    /**
     * Reports two different files that declare the same exact module name.
     */
    DUPLICATE_MODULE_NAME(CodeSpec.of("XINI1502", Severity.ERROR,
            "two files with the same module name", "two files are named {name}")),

    /**
     * Reports two module names whose only difference is ASCII letter case.
     */
    MODULE_NAMES_DIFFER_BY_CASE(CodeSpec.of("XINI1503", Severity.ERROR,
            "module names that differ only by case", "module names {a} and {b} differ only by case"));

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
    XiniModuleCodes(@NotNull final CodeSpec spec) {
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
     * Reports that module-name diagnostics are not configurable lints.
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
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
