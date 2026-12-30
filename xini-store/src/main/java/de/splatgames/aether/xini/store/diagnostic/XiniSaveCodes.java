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
 * Declares diagnostics for file conflicts, write failures and save results.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. None of the declarations is a
 * configurable lint. Each constant is immutable and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainSaveCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniSaveCodes.FILE_CHANGED_ON_DISK);
 * return explanation.startsWith("# XINI4031");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniSaveCodes implements CodeDeclaration {

    /**
     * Reports that a file's bytes changed after loading.
     */
    FILE_CHANGED_ON_DISK(CodeSpec.of("XINI4031", Severity.ERROR, "file changed on disk since it was loaded",
            "{file} changed on disk since it was loaded")),

    /**
     * Reports that a loaded file disappeared before saving.
     */
    FILE_DELETED(CodeSpec.of("XINI4032", Severity.ERROR, "file was deleted since it was loaded",
            "{file} was deleted since it was loaded")),

    /**
     * Reports that all atomic-replacement retries were refused.
     */
    REPLACE_REFUSED(CodeSpec.of("XINI4033", Severity.ERROR,
            "file could not be replaced: access denied after all retries",
            "{file} could not be replaced after {attempts} attempts: {reason}")),

    /**
     * Reports that the target cannot be replaced atomically where it lies.
     */
    NOT_ATOMIC(CodeSpec.of("XINI4034", Severity.ERROR, "file cannot be replaced atomically here",
            "{file} cannot be replaced atomically here")),

    /**
     * Reports another I/O failure while writing a file.
     */
    WRITE_FAILED(CodeSpec.of("XINI4035", Severity.ERROR, "I/O error while writing",
            "{file} could not be written: {reason}")),

    /**
     * Reports an internal mismatch between edited text and its reparsed tree.
     */
    REPARSE_MISMATCH(CodeSpec.of("XINI4037", Severity.BUG,
            "edited text does not parse back to the edited tree",
            "the edited text of {file} does not parse back to the edited tree")),

    /**
     * Reports an internal mismatch between saved text and its intended value.
     */
    VALUE_MISMATCH(CodeSpec.of("XINI4038", Severity.BUG,
            "saved text would not load as the intended value",
            "the saved text of {file} would not load {path} as the intended value")),

    /**
     * Notes that an explicitly allowed fallback rewrote a file in place.
     */
    WRITTEN_IN_PLACE(CodeSpec.of("XINI4039", Severity.INFO, "file was rewritten in place, not atomically",
            "{file} was rewritten in place, not atomically")),

    /**
     * Notes that an edit is effective only while its conditional branch is active.
     */
    EDIT_IN_CONDITIONAL_BRANCH(CodeSpec.of("XINI4040", Severity.INFO,
            "the edit lies in a conditional branch and is effective only while its condition holds",
            "the edit of {path} lies in a conditional branch and is effective only while its condition holds")),

    /**
     * Reports that a multi-file save stopped after writing some files.
     */
    SAVE_INCOMPLETE(CodeSpec.of("XINI4041", Severity.ERROR, "save stopped after writing some files",
            "save stopped after writing {written} of {total} files")),

    /**
     * Notes that an explicit overwrite replaced an external modification.
     */
    EXTERNAL_CHANGE_OVERWRITTEN(CodeSpec.of("XINI4042", Severity.INFO,
            "an external modification was overwritten",
            "an external modification of {file} was overwritten")),

    /**
     * Notes that a removed key still has a definition in an inactive branch.
     */
    STILL_DEFINED_IN_INACTIVE_BRANCH(CodeSpec.of("XINI4043", Severity.INFO,
            "a removed key is still defined in an inactive branch",
            "the removed key {path} is still defined in an inactive branch")),

    /**
     * Reports a destination from which the includes of the loaded files would not work as they did.
     *
     * @since 0.2.0
     */
    INCLUDES_NOT_MOVABLE(CodeSpec.of("XINI4044", Severity.ERROR, "includes do not work from the destination",
            "{file} was not written: {reason}"));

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
    XiniSaveCodes(@NotNull final CodeSpec spec) {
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
