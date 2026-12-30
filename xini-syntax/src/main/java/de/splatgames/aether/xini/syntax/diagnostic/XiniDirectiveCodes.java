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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares diagnostics for directive recognition, placement and syntax.
 *
 * <p>Identifiers, severities, summaries, templates and lint names are stable API. Constants are immutable and
 * thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniDirectiveCodes implements CodeDeclaration {

    /**
     * Reports a header-only directive after the first body item.
     */
    MISPLACED_DIRECTIVE(CodeSpec.of("XINI0210", Severity.ERROR, "header directive in the body",
            "{name} must stand in the header, before the first section or key")),

    /**
     * Reports a file-wide module or scripts directive inside a conditional group.
     */
    DIRECTIVE_IN_GROUP(CodeSpec.of("XINI0211", Severity.ERROR, "unconditional directive in a conditional group",
            "{name} must not stand inside a conditional group")),

    /**
     * Reports a second module or scripts directive in one file.
     */
    REPEATED_DIRECTIVE(CodeSpec.of("XINI0212", Severity.ERROR, "directive given twice",
            "{name} is given twice in this file")),

    /**
     * Reports a recognized directive whose arguments have an invalid syntax shape.
     */
    MALFORMED_DIRECTIVE(CodeSpec.of("XINI0220", Severity.ERROR, "malformed directive",
            "{name} is not written correctly: {reason}")),

    /**
     * Reports a reserved directive name with no language-version-1 function.
     */
    RESERVED_DIRECTIVE(CodeSpec.of("XINI0221", Severity.ERROR, "reserved directive name",
            "{name} is reserved and has no function in language version 1")),

    /**
     * Warns when an ordinary comment closely resembles a recognized directive.
     */
    DIRECTIVE_NEAR_MISS(CodeSpec.of("XINI0230", Severity.WARNING, "comment that looks like a directive",
            "this line is a comment; did you mean the directive {name}?"),
            new LintInfo("directive-near-miss", LintLevel.WARN, null)),

    /**
     * Reports an unsupported bare word in a scripts directive.
     */
    UNKNOWN_SCRIPT_MODE(CodeSpec.of("XINI0240", Severity.ERROR, "unknown script mode",
            "unknown script mode {word}; expected `deny`, `text` or `allow`")),

    /**
     * Reports a directive name from another language that XINI keeps only to explain what to write instead.
     *
     * <p>{@code #pragma} and {@code #once} are guard lines of C-like languages. No language version gives them a
     * function, because every file is loaded once per load graph.
     *
     * @since 0.2.0
     */
    NOT_A_XINI_DIRECTIVE(CodeSpec.of("XINI0242", Severity.ERROR, "directive that XINI does not have",
            "{name} is not a XINI directive")),

    /**
     * Reports a {@code #feature} line that names a feature this release does not know.
     *
     * @since 0.2.0
     */
    UNKNOWN_FEATURE(CodeSpec.of("XINI0223", Severity.ERROR, "unknown feature", "unknown feature {name}")),

    /**
     * Reports a {@code #feature} line written for another release line than the running one.
     *
     * @since 0.2.0
     */
    OTHER_RELEASE_LINE(CodeSpec.of("XINI0224", Severity.ERROR, "`#feature` line for another release line",
            "this `#feature` line is for XINI {line}; this is XINI {release}")),

    /**
     * Reports a {@code #feature} line whose stage word differs from the stage the feature has.
     *
     * @since 0.2.0
     */
    WRONG_FEATURE_STAGE(CodeSpec.of("XINI0225", Severity.ERROR, "feature requested at the wrong stage",
            "{name} is a {actual} feature in XINI {line}, not {written}")),

    /**
     * Reports a {@code #feature} line that names a withdrawn or removed feature.
     *
     * @since 0.2.0
     */
    RETIRED_FEATURE(CodeSpec.of("XINI0226", Severity.ERROR, "withdrawn or removed feature",
            "feature {name} was {end} in XINI {line}: {reason}")),

    /**
     * Warns about a {@code #feature} line that names a stable or deprecated feature, which needs no request.
     *
     * <p>The line may name the running release line or an older one: a file written while the feature was unfinished
     * keeps loading after the library makes it stable. The message names the stage, stable or deprecated. The lint
     * {@code stable-feature} controls the warning: the command line sets it with {@code -A}, {@code -W}, {@code -D}
     * or {@code -F}, and a query evaluator with its diagnostic policy. The loader's {@code lint} method sets only the
     * lints of the documentation check.
     *
     * @since 0.2.0
     */
    STABLE_FEATURE(CodeSpec.of("XINI0227", Severity.WARNING, "`#feature` line for a stable feature",
            "feature {name} is {stage} since XINI {line} and needs no `#feature` line"),
            new LintInfo("stable-feature", LintLevel.WARN, null)),

    /**
     * Reports a form of an experimental or preview feature that is not enabled for its file.
     *
     * @since 0.2.0
     */
    FEATURE_NOT_ENABLED(CodeSpec.of("XINI0228", Severity.ERROR, "feature that is not enabled",
            "{form} needs {stage} feature {name}, which is not enabled for this file")),

    /**
     * Reports each {@code #feature} line beyond the thirty-second of one file. Every line of the header outside a
     * conditional group counts, malformed and repeated lines included.
     *
     * @since 0.2.0
     */
    TOO_MANY_FEATURES(CodeSpec.of("XINI0229", Severity.ERROR, "too many `#feature` lines",
            "more than 32 `#feature` lines in one file"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     */
    XiniDirectiveCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and its lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint metadata, or {@code null}
     */
    XiniDirectiveCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * Returns the shared XINI code space.
     *
     * @return {@link XiniCodeSpace#SPACE}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns the lint policy when applicable.
     *
     * @return lint metadata for {@link #DIRECTIVE_NEAR_MISS} and {@link #STABLE_FEATURE}, otherwise {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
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
