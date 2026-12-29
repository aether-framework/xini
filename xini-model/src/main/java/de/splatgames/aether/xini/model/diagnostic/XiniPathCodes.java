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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics for duplicate definitions and for names across spellings and files.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. Each constant is immutable
 * and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainPathCode :
 * final String explanation = XiniCodeSpace.SPACE.explanation(XiniPathCodes.KEY_DEFINED_TWICE);
 * return explanation.startsWith("# XINI1201");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniPathCodes implements CodeDeclaration {

    /**
     * Reports two XINI-level definitions of the same path in one file.
     */
    KEY_DEFINED_TWICE(CodeSpec.of("XINI1201", Severity.ERROR, "key defined twice in one file",
            "key {path} is defined twice in this file")),

    /**
     * Warns that an INI-level key occurs again in one section.
     */
    KEY_DEFINED_AGAIN(CodeSpec.of("XINI1202", Severity.WARNING, "key defined again at INI level",
            "key {key} is defined again; the {winner} value is used")),

    /**
     * Warns that a section header reopens an earlier section.
     */
    SECTION_REOPENED(CodeSpec.of("XINI1203", Severity.WARNING, "section reopened",
            "section {path} is reopened"), new LintInfo("section-reopened", LintLevel.WARN, null)),

    /**
     * Warns that a path is both a value and a prefix.
     */
    VALUE_AND_SECTION(CodeSpec.of("XINI1204", Severity.WARNING, "path that is a value and a section",
            "{path} is a value and a section"), new LintInfo("value-and-section", LintLevel.ALLOW, null)),

    /**
     * Warns about distinct key names with the same confusable comparison key.
     */
    CONFUSABLE_KEYS(CodeSpec.of("XINI1205", Severity.WARNING, "keys that differ only by case or separators",
            "keys {a} and {b} differ only by case or separators"),
            new LintInfo("confusable-keys", LintLevel.WARN, null)),

    /**
     * Warns that a decoded name is not in NFC.
     */
    NON_NFC_NAME(CodeSpec.of("XINI1206", Severity.WARNING, "name not in Unicode normal form NFC",
            "name {name} is not in Unicode normal form NFC"), new LintInfo("non-nfc-name", LintLevel.WARN, null)),

    /**
     * Warns when one dotted spelling denotes an opaque INI name and a structured XINI path.
     */
    OPAQUE_INI_NAME(CodeSpec.of("XINI1214", Severity.WARNING, "opaque INI name beside a dotted path",
            "{name} is one segment in {file} and the path {path} here; they are different keys"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional configurable lint policy.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniPathCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null} for a non-lint code
     */
    XiniPathCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = spec;
        this.lint = lint;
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
     * Returns configurable lint policy where applicable.
     *
     * @return lint metadata for the four configurable warnings; otherwise {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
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
