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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Implements directory-form cases through the INI-level lossless syntax subject.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniSyntaxSubject implements CaseSubject {

    /**
     * Shared stateless subject instance.
     */
    static final IniSyntaxSubject INSTANCE = new IniSyntaxSubject(null, UnaryOperator.identity());

    /**
     * Fixed options used by an injected test subject, or {@code null} for manifest profile options.
     */
    @Nullable
    private final XiniParseOptions fixedOptions;

    /**
     * Package-local diagnostics transformation used only by runner meta-tests.
     */
    @NotNull
    private final UnaryOperator<DiagnosticList> diagnostics;

    /**
     * Creates a subject whose normal instance follows each manifest profile.
     *
     * @param fixedOptions fixed parser options, or {@code null} to follow the manifest
     * @param diagnostics transformation applied immediately before primary-code checks
     */
    private IniSyntaxSubject(@Nullable final XiniParseOptions fixedOptions,
                             @NotNull final UnaryOperator<DiagnosticList> diagnostics) {
        this.fixedOptions = fixedOptions;
        this.diagnostics = diagnostics;
    }

    /**
     * Creates an INI subject with fixed parse options for a bounded harness control.
     *
     * @param options complete INI parser configuration
     * @return stateless subject using {@code options} for every parse
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    static IniSyntaxSubject withOptions(@NotNull final XiniParseOptions options) {
        return withOptions(options, UnaryOperator.identity());
    }

    /**
     * Creates a fixed-option subject with package-local diagnostic injection for runner meta-tests.
     *
     * @param options complete INI parser configuration
     * @param diagnostics transformation applied immediately before primary-code checks
     * @return stateless subject using the supplied controls for every check
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static IniSyntaxSubject withOptions(@NotNull final XiniParseOptions options,
                                        @NotNull final UnaryOperator<DiagnosticList> diagnostics) {
        return new IniSyntaxSubject(Objects.requireNonNull(options, "options"),
                Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    /**
     * Computes the tree snapshot after enforcing the INI-level tripwire.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return parse tree and diagnostic dump
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the manifest selects XINI level
     * @throws IllegalArgumentException if {@code kind} is not {@code tree}
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(kind, "kind");
        requireIni(subject);
        if (!kind.equals(GoldenGroups.TREE)) {
            throw new IllegalArgumentException("unknown snapshot kind '" + kind + "'");
        }
        return IniSyntax.tree(this.optionsFor(subject.manifest().profile()), subject.text(subject.manifest().root()));
    }

    /**
     * Classifies the root input after enforcing the INI-level tripwire.
     *
     * @param subject case and parsed manifest
     * @return {@code true} when parsing produces an effective error
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest selects XINI level
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        Objects.requireNonNull(subject, "subject");
        requireIni(subject);
        return IniSyntax.hasErrors(this.optionsFor(subject.manifest().profile()),
                subject.text(subject.manifest().root()));
    }

    /**
     * Applies all syntax invariants after enforcing the INI-level tripwire.
     *
     * @param subject case and parsed manifest
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest selects XINI level or an invariant fails
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) throws Exception {
        Objects.requireNonNull(subject, "subject");
        requireIni(subject);
        final String text = subject.text(subject.manifest().root());
        final XiniParseOptions options = this.optionsFor(subject.manifest().profile());
        SyntaxChecks.all(options, this.diagnostics,
                (name, input) -> SyntaxChecks.everyPrefix(
                        name, XiniLevel.INI, options, input, this.diagnostics))
                .check(subject.name(), text);
    }

    /**
     * Selects fixed control options or options whose profile follows the manifest.
     *
     * @param profile manifest-selected loader profile
     * @return parser options for one subject action
     */
    @NotNull
    private XiniParseOptions optionsFor(@NotNull final XiniProfile profile) {
        return this.fixedOptions == null ? XiniParseOptions.defaults().withProfile(profile) : this.fixedOptions;
    }

    /**
     * Rejects a language level for which no directory-case subject exists yet.
     *
     * @param subject case whose manifest is inspected
     * @throws AssertionError if the manifest level is not INI
     */
    private static void requireIni(@NotNull final ConformanceCase subject) {
        if (subject.manifest().level() != XiniLevel.INI) {
            throw new AssertionError(subject.name() + ": level xini has no subject in this harness yet");
        }
    }
}
