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
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Builds syntax-only golden-directory groups with all shared checks attached.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GoldenGroups {

    /**
     * Snapshot kind containing a parse tree and diagnostic lines.
     */
    static final String TREE = "tree";

    /**
     * Prevents instantiation of the golden-group factory.
     */
    private GoldenGroups() {
    }

    /**
     * Builds a fresh INI golden directory without converting its single-use builder.
     *
     * @param root root containing {@code .ini} inputs
     * @param expectations root containing tree expectations with the same relative paths
     * @param profile loader profile shared by every input
     * @param expectErrors whether every input must produce at least one error
     * @return configured single-use golden-directory builder
     * @throws NullPointerException if {@code root}, {@code expectations}, or {@code profile} is {@code null}
     */
    @NotNull
    static GoldenDirectory ini(@NotNull final Path root,
                               @NotNull final Path expectations,
                               @NotNull final XiniProfile profile,
                               final boolean expectErrors) {
        Objects.requireNonNull(profile, "profile");
        return ini(root, expectations, XiniParseOptions.defaults().withProfile(profile), expectErrors);
    }

    /**
     * Builds a fresh INI golden directory with caller-selected parse options.
     *
     * <p>The testkit's directory form stores a snapshot beside its input. The INI-1 profile keeps its grammar
     * regression snapshots in a sibling root instead, so a path-aware check compares each generated tree with the
     * matching tree file.
     *
     * @param root root containing {@code .ini} inputs
     * @param expectations root containing tree expectations with the same relative paths
     * @param options complete INI parser configuration
     * @param expectErrors whether every input must produce at least one error
     * @return configured single-use golden-directory builder
     * @throws NullPointerException if {@code root}, {@code expectations}, or {@code options} is {@code null}
     */
    @NotNull
    static GoldenDirectory ini(@NotNull final Path root,
                               @NotNull final Path expectations,
                               @NotNull final XiniParseOptions options,
                               final boolean expectErrors) {
        return ini(root, expectations, options, expectErrors, UnaryOperator.identity());
    }

    /**
     * Builds a fresh INI golden directory with package-local diagnostic injection for runner meta-tests.
     *
     * @param root root containing {@code .ini} inputs
     * @param expectations root containing matching tree expectations
     * @param options complete INI parser configuration
     * @param expectErrors whether every input must produce at least one error
     * @param diagnostics transformation applied immediately before primary-code checks
     * @return configured single-use golden-directory builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    static GoldenDirectory ini(@NotNull final Path root,
                               @NotNull final Path expectations,
                               @NotNull final XiniParseOptions options,
                               final boolean expectErrors,
                               @NotNull final UnaryOperator<DiagnosticList> diagnostics) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(expectations, "expectations");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        return GoldenDirectory.of(root, ".ini")
                .errorPredicate(input -> IniSyntax.hasErrors(options, input))
                .check((name, input) -> Golden.assertMatches(
                        expectations.resolve(treePath(name)), IniSyntax.tree(options, input)))
                .check(SyntaxChecks.all(options, diagnostics,
                        (name, input) -> SyntaxChecks.everyPrefix(
                                name, XiniLevel.INI, options, input, diagnostics)))
                .check(SyntaxChecks.errors(options, expectErrors));
    }

    /**
     * Maps an input path from a golden root to its tree-expectation path.
     *
     * @param input slash-separated path of an {@code .ini} input
     * @return matching relative path of the tree expectation
     */
    @NotNull
    private static String treePath(@NotNull final String input) {
        return input.substring(0, input.length() - ".ini".length()) + "." + TREE;
    }
}
