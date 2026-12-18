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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include identities on a real file system that ignores case.
 *
 * <p>Whether the directory of a test ignores case is found out by looking a file up in another case. Where it does not,
 * the tests are skipped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("windows")
final class IncludeCaseFileSystemTest {

    /**
     * Temporary fixture parent.
     */
    @TempDir
    @NotNull
    private Path temporary;

    /**
     * Skips the test unless the temporary directory ignores case.
     *
     * @throws IOException if the probe file cannot be written
     */
    @BeforeEach
    void requireCaseInsensitiveDirectory() throws IOException {
        write(this.temporary.resolve("probe.txt"), "probe");
        Assumptions.assumeTrue(Files.exists(this.temporary.resolve("PROBE.TXT")),
                "the temporary directory distinguishes case");
    }

    @Test
    @Tag("case-insensitive")
    @DisplayName("a miscased file name loads the stored file and is reported")
    void fileName() throws IOException {
        final Path root = this.root();
        final Path base = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include 'Base.xini'\n");

        final Scenario scenario = load(app, root);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(scenario.messages()).containsExactly(
                        "include path differs from the file name only by case: \"Base.xini\" names \"base.xini\""),
                () -> assertThat(scenario.documents()).containsExactly(identity(base), identity(app)));
    }

    @Test
    @Tag("case-insensitive")
    @DisplayName("a miscased directory name loads the stored file and is reported")
    void directoryName() throws IOException {
        final Path root = this.root();
        final Path base = write(root.resolve("conf/base.xini"), "#xini 1\nbase = 1\n");
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include 'CONF/base.xini'\n");

        final Scenario scenario = load(app, root);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(scenario.documents()).containsExactly(identity(base), identity(app)));
    }

    @Test
    @Tag("case-insensitive")
    @DisplayName("a request through a directory link is judged by the name of the link")
    void directoryLink() throws IOException {
        final Path root = this.root();
        final Path base = write(root.resolve("releases/Config/base.xini"), "#xini 1\nbase = 1\n");
        try {
            Files.createSymbolicLink(root.resolve("config"), Path.of("releases", "Config"));
        } catch (final IOException | UnsupportedOperationException refused) {
            Assumptions.abort("symbolic links cannot be created: " + refused);
        }
        final Path exact = write(root.resolve("exact.xini"), "#xini 1\n#include 'config/base.xini'\n");
        final Path miscased = write(root.resolve("miscased.xini"), "#xini 1\n#include 'CONFIG/base.xini'\n");

        final Scenario correct = load(exact, root);
        final Scenario wrong = load(miscased, root);

        assertAll(
                () -> assertThat(correct.codes()).isEmpty(),
                () -> assertThat(correct.documents()).containsExactly(identity(base), identity(exact)),
                () -> assertThat(wrong.messages()).containsExactly("include path differs from the file name only by "
                        + "case: \"CONFIG/base.xini\" names \"config/base.xini\""));
    }

    // Only on Windows: there a path below the root is recognized in any case. Elsewhere the resolver compares the root
    // exactly and denies the request before any name on disk is looked at.
    @Test
    @DisplayName("an absolute request is also judged by the names above the granted root")
    void nameAboveRoot() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("above/root")).toRealPath();
        final Path base = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n");
        final String request = base.toRealPath().toString().replace("above", "ABOVE");
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include '" + request + "'\n");

        final Scenario scenario = load(app, root);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1415", "XINI1413"),
                () -> assertThat(scenario.documents()).containsExactly(identity(base), identity(app)));
    }

    @Test
    @Tag("case-insensitive")
    @DisplayName("two spellings in a diamond name one document and one module")
    void diamond() throws IOException {
        final Path root = this.root();
        write(root.resolve("leaf.xini"), "#xini 1\n#module app.leaf\nleaf = 1\n");
        write(root.resolve("a.xini"), "#xini 1\n#include 'leaf.xini'\na = 1\n");
        write(root.resolve("b.xini"), "#xini 1\n#include 'Leaf.xini'\nb = 1\n");
        final Path app = write(root.resolve("app.xini"), "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n");

        final Scenario scenario = load(app, root);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1413"),
                () -> assertThat(scenario.documents()).hasSize(4));
    }

    @Test
    @Tag("case-insensitive")
    @DisplayName("a class-path directory finds a resource by its stored spelling only")
    void classpathDirectory() throws IOException {
        final Path root = this.root();
        write(root.resolve("cfg/base.xini"), "#xini 1\nbase = 1\n");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{root.toUri().toURL()}, null)) {
            final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder());

            assertAll(
                    () -> assertThat(resolver.resolve("base.xini", null)).isInstanceOf(ResourceLookup.Found.class),
                    () -> assertThat(resolver.resolve("Base.xini", null)).isEqualTo(
                            new ResourceLookup.NotFound(List.of("classpath:/cfg/Base.xini"))));
        }
    }

    @Test
    @DisplayName("the case of a drive letter never matters")
    void driveLetter() throws IOException {
        final Path root = this.root();
        final String request = write(root.resolve("base.xini"), "#xini 1\nbase = 1\n").toRealPath().toString();
        Assumptions.assumeTrue(request.length() > 2 && request.charAt(1) == ':', "the path has no drive letter");
        final String rest = request.substring(1);
        final String letter = request.substring(0, 1);
        final Path app = write(root.resolve("app.xini"),
                "#xini 1\n#include '" + letter.toUpperCase(Locale.ROOT) + rest + "'\n#include '"
                        + letter.toLowerCase(Locale.ROOT) + rest + "'\n");

        final Scenario scenario = load(app, root);

        assertAll(
                () -> assertThat(scenario.codes()).containsExactly("XINI1415", "XINI1415", "XINI1411"),
                () -> assertThat(scenario.documents()).hasSize(2));
    }

    /**
     * Creates the granted root of one test.
     *
     * @return the real path of the root
     * @throws IOException if the directory cannot be created
     */
    @NotNull
    private Path root() throws IOException {
        return Files.createDirectories(this.temporary.resolve("root")).toRealPath();
    }

    /**
     * Returns the identity the file resolver gives to a stored file.
     *
     * @param path the stored file
     * @return the canonical identity
     * @throws IOException if the real path cannot be read
     * @throws AssertionError if the file cannot be resolved
     */
    @NotNull
    private static String identity(@NotNull final Path path) throws IOException {
        final Path real = path.toRealPath();
        final Path parent = Objects.requireNonNull(real.getParent(), "fixture parent");
        if (XiniResolvers.fileSystem(policy(parent)).resolve(real.toString(), null)
                instanceof ResourceLookup.Found found) {
            return found.resource().canonical();
        }
        throw new AssertionError("fixture not found: " + real);
    }

    /**
     * Loads one root file below a granted directory.
     *
     * @param app root configuration file
     * @param root granted directory
     * @return completed load
     * @throws AssertionError if the root file cannot be resolved
     */
    @NotNull
    private static Scenario load(@NotNull final Path app, @NotNull final Path root) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.fileSystem(policy(root)));
        final ResourceLookup lookup = resources.resolve(app.toString(), null);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            throw new AssertionError("root file not found: " + app + " -> " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        return new Scenario(
                evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).documents().stream()
                        .map(document -> document.image().resource().canonical()).toList(),
                evaluator.accumulated(XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS));
    }

    /**
     * Creates the file policy for one granted directory.
     *
     * @param root granted directory
     * @return immutable resource policy
     */
    @NotNull
    private static ResourcePolicy policy(@NotNull final Path root) {
        return ResourcePolicy.builder().allowRoot(root).symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(decoder()).build();
    }

    /**
     * Creates the bounded UTF-8 decoder.
     *
     * @return source loader
     */
    @NotNull
    private static SourceLoader decoder() {
        return XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
    }

    /**
     * Writes one UTF-8 fixture, creating its parent directories.
     *
     * @param path target path
     * @param text exact text
     * @return the target path
     * @throws IOException if fixture creation fails
     */
    @NotNull
    private static Path write(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.createDirectories(Objects.requireNonNull(path.getParent(), "fixture parent"));
        return Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    /**
     * Holds the observable results of one load.
     *
     * @param documents canonical identities in load order
     * @param diagnostics reports in emission order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scenario(@NotNull List<String> documents, @NotNull List<Diagnostic> diagnostics) {

        /**
         * Returns the code identifiers in emission order.
         *
         * @return code identifiers
         */
        @NotNull
        private List<String> codes() {
            return this.diagnostics.stream().map(diagnostic -> diagnostic.code().id()).toList();
        }

        /**
         * Returns the plain messages in emission order.
         *
         * @return message texts
         */
        @NotNull
        private List<String> messages() {
            return this.diagnostics.stream().map(diagnostic -> diagnostic.message().toPlainString()).toList();
        }
    }
}
