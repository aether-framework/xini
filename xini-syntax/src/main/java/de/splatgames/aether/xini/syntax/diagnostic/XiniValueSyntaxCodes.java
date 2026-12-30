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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares syntax diagnostics for values and literal forms.
 *
 * <p>Identifiers, default severities, summaries and templates are stable API. No declaration is a configurable lint.
 * Each constant is immutable and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniValueSyntaxCodes implements CodeDeclaration {

    /**
     * Reports a double-quoted string that reaches its line end without a closing quote.
     */
    UNCLOSED_STRING(CodeSpec.of("XINI1000", Severity.ERROR, "string is not closed",
            "string is not closed; missing `\"`")),

    /**
     * Reports an escape sequence outside the supported string escape set.
     */
    UNKNOWN_ESCAPE(CodeSpec.of("XINI1001", Severity.ERROR, "unknown escape sequence",
            "unknown escape sequence")),

    /**
     * Reports a triple-double-quoted text block without a closing delimiter.
     */
    UNCLOSED_TEXT_BLOCK(CodeSpec.of("XINI1003", Severity.ERROR, "text block is not closed",
            "text block is not closed; missing `\"\"\"`")),

    /**
     * Reports a text-block opener not followed by blanks and a line break.
     */
    TEXT_BLOCK_OPENER(CodeSpec.of("XINI1004", Severity.ERROR, "text block opener without a line break",
            "the opening {delimiter} must be followed by a line break")),

    /**
     * Reports a triple-single-quoted raw text block without a closing delimiter.
     */
    UNCLOSED_RAW_TEXT_BLOCK(CodeSpec.of("XINI1005", Severity.ERROR, "raw text block is not closed",
            "raw text block is not closed; missing `'''`")),

    /**
     * Reports the reserved dollar-prefixed string form.
     */
    RESERVED_TEMPLATE_STRING(CodeSpec.of("XINI1006", Severity.ERROR, "reserved template string",
            "`$\"` is reserved; write a template as `${{ \"...\" }}`")),

    /**
     * Reports a single-quoted raw string that reaches its line end without a closing quote.
     */
    UNCLOSED_RAW_STRING(CodeSpec.of("XINI1007", Severity.ERROR, "raw string is not closed",
            "raw string is not closed; missing `'`")),

    /**
     * Reports a list or map without its closing delimiter.
     */
    UNCLOSED_COLLECTION(CodeSpec.of("XINI1010", Severity.ERROR, "list or map is not closed",
            "{form} is not closed; expected {token}"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one non-lint code declaration.
     *
     * @param spec declaration metadata
     */
    XiniValueSyntaxCodes(@NotNull final CodeSpec spec) {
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
     * Returns no lint policy because malformed value syntax is always an error.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
    }

    /**
     * Returns the stable diagnostic wire identifier.
     *
     * @return the configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
