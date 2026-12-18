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

package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.xini.architecture.support.ApiListing;
import de.splatgames.aether.xini.architecture.support.ApiSurface;
import de.splatgames.aether.xini.architecture.support.CompiledClass;
import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Compares one generated signature listing per compiled published module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApiSurfaceGoldenTest {

    /**
     * Repository-relative directory of generated module listings.
     */
    private static final String SURFACE_DIRECTORY =
            "xini-architecture-tests/src/test/resources/api/surface";

    @TestFactory
    @DisplayName("compiled API listings equal their reviewed goldens")
    @NotNull
    Stream<DynamicTest> listingEqualsCompiledApi() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);
        return CompiledClasses.scannedModules(repository).stream().map(module -> DynamicTest.dynamicTest(module, () -> {
            final List<CompiledClass> classes = CompiledClasses.list(repository, module);
            assertModuleHasClasses(module, classes);
            assertGeneratedPinMatches(repository.root().resolve(SURFACE_DIRECTORY).resolve(module + ".txt"),
                    ApiListing.render(surface, module));
        }));
    }

    @Test
    @DisplayName("every listing belongs to a scanned reactor module")
    void everyListingBelongsToAScannedModule() {
        assertThat(orphanListings(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("every scanned module has compiled classes")
    void everyScannedModuleIsCompiled() {
        assertThat(uncompiledModules(Repository.current())).isEmpty();
    }

    /**
     * Fails before a golden comparison could write a header-only listing.
     *
     * @param module scanned module artifact id
     * @param classes compiled classes of that module
     */
    static void assertModuleHasClasses(@NotNull final String module, @NotNull final List<CompiledClass> classes) {
        Objects.requireNonNull(module, "module");
        assertThat(List.copyOf(Objects.requireNonNull(classes, "classes")))
                .withFailMessage(module + " has no compiled classes; build it before comparing or updating its listing")
                .isNotEmpty();
    }

    /**
     * Compares a generated API pin and adds the only safe regeneration command to a mismatch.
     *
     * @param file generated pin file
     * @param actual newly rendered pin text
     * @throws NullPointerException if either argument is {@code null}
     */
    static void assertGeneratedPinMatches(@NotNull final Path file, @NotNull final String actual) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        try {
            Golden.assertMatches(file, actual);
        } catch (final SnapshotMismatchError error) {
            throw new AssertionError("generated API pin mismatch; review the diff, then run:\n"
                    + ApiListing.regenerationCommand() + "\n\n" + error.getMessage(), error);
        }
    }

    /**
     * Finds listing files whose module is no longer scanned.
     *
     * @param repository repository to inspect
     * @return sorted immutable repair messages
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if the listing directory cannot be read
     */
    @NotNull
    static List<String> orphanListings(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Path directory = repository.root().resolve(SURFACE_DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        final Set<String> expected = CompiledClasses.scannedModules(repository).stream()
                .map(module -> module + ".txt")
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(Files::isRegularFile)
                    .filter(path -> !expected.contains(path.getFileName().toString()))
                    .map(path -> repository.relative(path) + " lists no module of the reactor; delete it")
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + repository.relative(directory), exception);
        }
    }

    /**
     * Finds scanned modules without production class files.
     *
     * @param repository repository to inspect
     * @return sorted immutable module ids
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> uncompiledModules(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        return CompiledClasses.scannedModules(repository).stream()
                .filter(module -> CompiledClasses.list(repository, module).isEmpty())
                .sorted()
                .toList();
    }

    /**
     * Verifies listing comparison and repository-state checks on synthetic inputs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned synthetic repository directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("a changed signature prints the filtered regeneration command")
        void aChangedSignaturePrintsTheFilteredRegenerationCommand() throws IOException {
            Assumptions.assumeFalse(ExpectMode.current().rewritesMismatches(),
                    "update mode intentionally accepts changed expectations");
            final Repository repository = this.repository("changed");
            this.compile(repository, "int");
            final Path golden = this.directory.resolve("listing.txt");
            final String original = ApiListing.render(ApiSurface.scan(repository), "xini-syntax");
            Files.writeString(golden, original, StandardCharsets.UTF_8);
            this.compile(repository, "long");

            assertThatThrownBy(() -> assertGeneratedPinMatches(golden,
                    ApiListing.render(ApiSurface.scan(repository), "xini-syntax")))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining(ApiListing.regenerationCommand())
                    .hasCauseInstanceOf(SnapshotMismatchError.class);
            assertThat(Files.readString(golden, StandardCharsets.UTF_8)).isEqualTo(original);
        }

        @Test
        @DisplayName("reports a listing without a scanned module")
        void reportsAListingWithoutModule() {
            final Repository repository = SyntheticRepository.in(this.directory.resolve("orphan"))
                    .file(SURFACE_DIRECTORY + "/xini-gone.txt", "stale\n")
                    .build();

            assertThat(orphanListings(repository)).containsExactly(
                    SURFACE_DIRECTORY + "/xini-gone.txt lists no module of the reactor; delete it");
        }

        @Test
        @DisplayName("refuses a listing comparison before an uncompiled module can update its pin")
        void refusesAListingComparisonForAnUncompiledModule() {
            final Repository repository = this.repository("uncompiled");

            assertThat(uncompiledModules(repository)).containsExactly("xini-syntax");
            assertThatThrownBy(() -> assertModuleHasClasses("xini-syntax", List.of()))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("xini-syntax has no compiled classes; "
                            + "build it before comparing or updating its listing");
        }

        @Test
        @DisplayName("accepts a missing surface directory")
        void acceptsAMissingSurfaceDirectory() {
            final Repository repository = this.repository("missing");

            assertThat(orphanListings(repository)).isEmpty();
        }

        /**
         * Builds a synthetic syntax-module repository.
         *
         * @param name unique test directory name
         * @return repository ready for compilation
         */
        @NotNull
        private Repository repository(@NotNull final String name) {
            return SyntheticRepository.in(this.directory.resolve(name)).module("xini-syntax").build();
        }

        /**
         * Compiles a class whose method uses the supplied primitive return type.
         *
         * @param repository synthetic repository
         * @param returnType Java primitive return type
         * @throws IOException if source or output files cannot be written
         */
        private void compile(@NotNull final Repository repository,
                             @NotNull final String returnType) throws IOException {
            final Path source = repository.moduleDirectory("xini-syntax").resolve("generated-test-sources/p/Api.java");
            final Path output = CompiledClasses.outputDirectory(repository, "xini-syntax");
            Files.createDirectories(source.getParent());
            Files.createDirectories(output);
            Files.writeString(source, "package p; public class Api { public " + returnType
                    + " f(String value) { return 0; } }", StandardCharsets.UTF_8);
            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertThat(compiler).as("system Java compiler").isNotNull();
            try (StandardJavaFileManager files = compiler.getStandardFileManager(null, Locale.ROOT,
                    StandardCharsets.UTF_8)) {
                final List<String> options = new ArrayList<>(List.of(
                        "--release", "25", "-proc:none", "-classpath", System.getProperty("java.class.path"),
                        "-d", output.toString()));
                final Boolean succeeded = compiler.getTask(null, files, null, options, null,
                        files.getJavaFileObjectsFromPaths(List.of(source))).call();
                assertThat(succeeded).as("synthetic source compilation").isTrue();
            }
        }
    }
}
