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
 * Declares diagnostics for include paths, followed in identifier order by include-graph diagnostics.
 *
 * <p>Identifiers, default severities, summaries, templates and lint names are stable API. Each constant is immutable
 * and thread-safe, and {@link #toString()} returns the wire identifier.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Explanation lookup</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainIncludeCode :
 * return XiniCodeSpace.SPACE.explanation(XiniIncludeCodes.INVALID_INCLUDE_PATH)
 *         .startsWith("# XINI1401");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodeSpace
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniIncludeCodes implements CodeDeclaration {

    /**
     * Reports an include path rejected by the platform-independent shape rules.
     */
    INVALID_INCLUDE_PATH(CodeSpec.of("XINI1401", Severity.ERROR, "invalid include path",
            "invalid include path: {reason}")),

    /**
     * Reports tokens following the path of an include directive.
     */
    INCLUDE_OPTION_RESERVED(CodeSpec.of("XINI1402", Severity.ERROR, "text after an include path",
            "unexpected {token} after the include path; include options are reserved")),

    /**
     * Reports a mandatory include whose target does not exist.
     */
    INCLUDE_NOT_FOUND(CodeSpec.of("XINI1403", Severity.ERROR, "included file that does not exist",
            "included file {path} does not exist")),

    /**
     * Reports an include path that leaves the resolver's allowed roots.
     */
    INCLUDE_OUTSIDE_ROOTS(CodeSpec.of("XINI1404", Severity.ERROR, "include path outside the allowed roots",
            "include path {path} leaves the allowed roots")),

    /**
     * Reports a root or included file that cannot be read.
     */
    FILE_UNREADABLE(CodeSpec.of("XINI1405", Severity.ERROR, "file that cannot be read",
            "file {path} cannot be read: {reason}")),

    /**
     * Reports an include edge that closes a cycle.
     */
    INCLUDE_CYCLE(CodeSpec.of("XINI1406", Severity.ERROR, "include cycle",
            "include cycle: {chain}")),

    /**
     * Reports an include edge beyond the configured nesting limit.
     */
    INCLUDE_TOO_DEEP(CodeSpec.of("XINI1407", Severity.ERROR, "includes nested too deeply",
            "includes nested deeper than {limit}")),

    /**
     * Reports a load graph beyond the configured file-count limit.
     */
    TOO_MANY_FILES(CodeSpec.of("XINI1408", Severity.ERROR, "too many files in one load",
            "more than {limit} {noun} in one load")),

    /**
     * Reports a root or included file above its encoded-byte limit.
     */
    FILE_TOO_LARGE(CodeSpec.of("XINI1409", Severity.ERROR, "file larger than the size limit",
            "file {path} is larger than {limit} bytes")),

    /**
     * Warns that a cached include ranks below an earlier target of the same file.
     */
    INCLUDE_RANKS_BELOW(CodeSpec.of("XINI1410", Severity.WARNING, "include that does not change precedence",
            "\"{path}\" is already included by \"{other}\" and ranks below it; "
                    + "this include does not change precedence")),

    /**
     * Warns that one file includes the same canonical target twice.
     */
    DUPLICATE_INCLUDE(CodeSpec.of("XINI1411", Severity.WARNING, "file included twice by one file",
            "\"{path}\" is included twice by this file")),

    /**
     * Reports a load graph beyond the configured total-byte limit.
     */
    LOAD_TOO_LARGE(CodeSpec.of("XINI1412", Severity.ERROR, "files of a load too large in total",
            "the files of this load are larger than {limit} bytes in total")),

    /**
     * Reports an include path that differs from the name of the found file only by case.
     *
     * <p>The file is loaded all the same. The code is a lint that denies by default, so it is reported as an error, and
     * a diagnostic policy can lower it by the name {@code include-case-mismatch}.
     */
    INCLUDE_CASE_MISMATCH(CodeSpec.of("XINI1413", Severity.WARNING,
            "include path differs from the file name only by case",
            "include path differs from the file name only by case: \"{request}\" names \"{actual}\""),
            new LintInfo("include-case-mismatch", LintLevel.DENY, null)),

    /**
     * Warns that an accepted include path uses a platform-dependent spelling.
     */
    NON_PORTABLE_INCLUDE(CodeSpec.of("XINI1415", Severity.WARNING, "include path that is not portable",
            "include path \"{path}\" is not portable: {reason}"),
            new LintInfo("non-portable-include", LintLevel.WARN, null)),

    /**
     * Reports a load graph beyond the configured include-request limit.
     */
    TOO_MANY_INCLUDE_REQUESTS(CodeSpec.of("XINI1416", Severity.ERROR, "too many include requests in one load",
            "more than {limit} include requests in one load")),

    /**
     * Reports an include target that starts with the prefix {@code xini:}, which is reserved for the XINI standard
     * library.
     *
     * <p>The target is never looked up, also not when the directive is optional.
     */
    RESERVED_SCHEME(CodeSpec.of("XINI1417", Severity.ERROR, "include prefix reserved for the standard library",
            "the include prefix `xini:` is reserved for the XINI standard library")),

    /**
     * Reports a request {@code xini:<id>} of a file at version 1.1 whose id names no module of the standard library.
     *
     * <p>The list of modules is fixed, so an optional include does not skip it.
     *
     * @since 0.2.0
     */
    UNKNOWN_LIBRARY_MODULE(CodeSpec.of("XINI1418", Severity.ERROR, "unknown standard library module",
            "unknown standard library module {module}")),

    /**
     * Reports a prefixed request of a file at version 1.1 whose prefix the host has not registered.
     *
     * @since 0.2.0
     */
    UNKNOWN_INCLUDE_PREFIX(CodeSpec.of("XINI1419", Severity.ERROR, "unknown include prefix",
            "unknown include prefix {prefix}")),

    /**
     * Reports a request of a file at version 1.1 that starts with {@code xini:} in some case but is not a module id
     * in lower case, such as an extension, a part of a module or a prefix in upper case.
     *
     * @since 0.2.0
     */
    MALFORMED_LIBRARY_REQUEST(CodeSpec.of("XINI1420", Severity.ERROR, "malformed standard library request",
            "malformed standard library request {request}")),

    /**
     * Reports a module of the standard library whose compiled text no longer has its compiled hash.
     *
     * <p>The XINI jar is damaged; the load fails and no other copy is tried.
     *
     * @since 0.2.0
     */
    LIBRARY_INTEGRITY(CodeSpec.of("XINI1421", Severity.ERROR, "standard library module failed its integrity check",
            "standard library module {module} failed its integrity check")),

    /**
     * Warns that a file includes a module of the standard library that every file sees already.
     *
     * @since 0.2.0
     */
    ALWAYS_LOADED_INCLUDE(CodeSpec.of("XINI1422", Severity.WARNING, "include of a module that is always loaded",
            "{module} is always loaded; the include does nothing"),
            new LintInfo("prelude-include", LintLevel.WARN, null)),

    /**
     * Reports a relative include whose file could come from more than one member of the loader.
     *
     * <p>Text without a place of its own takes its includes from the one include member of the loader; with several
     * members the include names no single file. Two members that hand out the same file identity cannot both supply
     * it to one load.
     *
     * @since 0.2.0
     */
    INCLUDE_AMBIGUOUS(CodeSpec.of("XINI1423", Severity.ERROR, "include that more than one member could answer",
            "include path {path} could come from more than one place: {reason}"));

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
    XiniIncludeCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores one declaration and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null} for a non-lint code
     */
    XiniIncludeCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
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
     * @return lint metadata for the case-mismatch and portability lints; otherwise {@code null}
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
