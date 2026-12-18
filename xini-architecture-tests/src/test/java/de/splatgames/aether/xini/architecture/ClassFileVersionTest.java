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

import de.splatgames.aether.xini.architecture.support.ClassFileHeader;
import de.splatgames.aether.xini.architecture.support.CompiledClass;
import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks that published class files target Java 25 without preview features.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassFileVersionTest {

    /**
     * Java 25 class-file major version fixed for the 1.x release line.
     */
    private static final int JAVA_25_MAJOR = 69;

    /**
     * Minor version of an ordinary release class file.
     */
    private static final int RELEASE_MINOR = 0;

    @Test
    @DisplayName("every published module with sources has been compiled before the architecture tests")
    void publishedModulesAreCompiled() {
        assertThat(missingOutputs(Repository.current()))
                .as("compiled output directories")
                .isEmpty();
    }

    @Test
    @DisplayName("every compiled class of a published module has class file version 69.0 "
            + "(skipped while the reactor declares no published module with sources)")
    void classFilesTargetJava25() {
        final Repository repository = Repository.current();
        Assumptions.assumeFalse(CompiledClasses.scannedModules(repository).isEmpty(),
                "the reactor declares no published module with sources");
        assertThat(classFileCount(repository))
                .as("scanned compiled classes")
                .isPositive();
        assertThat(versionViolations(repository))
                .as("class file versions")
                .isEmpty();
    }

    /**
     * Counts class files across all published modules that the version check scans.
     *
     * <p>An individual module may legally have no emitted classes, so the count is global. A positive count ensures
     * that the live version check exercises at least one compiled class file.
     *
     * @param repository repository to inspect
     * @return number of compiled class files selected for version checking
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    static int classFileCount(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        return CompiledClasses.scannedModules(repository).stream()
                .mapToInt((final String module) -> CompiledClasses.list(repository, module).size())
                .sum();
    }

    /**
     * Finds published modules whose production output directory is absent.
     *
     * @param repository repository to inspect
     * @return sorted immutable findings
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> missingOutputs(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final Path output = CompiledClasses.outputDirectory(repository, module);
            if (!Files.isDirectory(output)) {
                findings.add(repository.relative(output), 0,
                        "missing; build the whole reactor so that " + module
                                + " is compiled before xini-architecture-tests");
            }
        }
        return findings.list();
    }

    /**
     * Finds malformed, preview or wrong-release class-file headers in published modules.
     *
     * @param repository repository to inspect
     * @return sorted immutable findings
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> versionViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            for (final CompiledClass compiled : CompiledClasses.list(repository, module)) {
                final ClassFileHeader header = ClassFileHeader.read(compiled.path());
                if (header == null) {
                    findings.add(compiled.relativePath(), 0,
                            "is shorter than the 8-byte class file header");
                } else if (!header.isClassFile()) {
                    findings.add(compiled.relativePath(), 0,
                            "does not start with the class file magic CAFEBABE");
                } else if (header.majorVersion() != JAVA_25_MAJOR || header.minorVersion() != RELEASE_MINOR) {
                    final String preview = header.minorVersion() == 65_535
                            ? "; minor version 65535 marks preview features"
                            : "";
                    findings.add(compiled.relativePath(), 0,
                            "has class file version " + header.majorVersion() + "." + header.minorVersion()
                                    + ", expected 69.0 (Java 25 without preview features)" + preview);
                }
            }
        }
        return findings.list();
    }

    /**
     * Verifies version checks against isolated repository trees and raw headers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("accepts a Java 25 release class-file header")
        void acceptsJava25() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/A.class", new byte[]{
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45
            });

            assertThat(versionViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("counts class files globally while allowing a module with no emitted classes")
        void countsClassFilesGlobally() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/A.class", new byte[]{
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45
            });

            assertThat(classFileCount(repository)).isEqualTo(1);
        }

        @Test
        @DisplayName("reports a preview-feature class-file minor version")
        void reportsPreview() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/P.class", new byte[]{
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
                    (byte) 0xFF, (byte) 0xFF, 0, 0x45
            });

            assertThat(versionViolations(repository)).containsExactly(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/P.class: has class file version "
                            + "69.65535, expected 69.0 (Java 25 without preview features); minor version 65535 marks "
                            + "preview features");
        }

        @Test
        @DisplayName("reports a class file from an older Java release")
        void reportsOlderRelease() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/Old.class", new byte[]{
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x41
            });

            assertThat(versionViolations(repository)).containsExactly(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/Old.class: has class file "
                            + "version 65.0, expected 69.0 (Java 25 without preview features)");
        }

        @Test
        @DisplayName("reports a truncated class-file header")
        void reportsTruncated() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/Short.class", new byte[]{
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE
            });

            assertThat(versionViolations(repository)).containsExactly(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/Short.class: is shorter than the "
                            + "8-byte class file header");
        }

        @Test
        @DisplayName("reports a file without class-file magic")
        void reportsWrongMagic() throws IOException {
            final Repository repository = this.repository();
            this.write("xini-model/target/classes/de/splatgames/aether/xini/model/Text.class", new byte[]{
                    0, 0, 0, 0, 0, 0, 0, 0x45
            });

            assertThat(versionViolations(repository)).containsExactly(
                    "xini-model/target/classes/de/splatgames/aether/xini/model/Text.class: does not start with "
                            + "the class file magic CAFEBABE");
        }

        @Test
        @DisplayName("ignores unpublished modules and compiled test output")
        void ignoresUnpublishedAndTestOutput() throws IOException {
            final Repository repository = this.repository();
            final byte[] preview = {
                    (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
                    (byte) 0xFF, (byte) 0xFF, 0, 0x45
            };
            this.write("xini-examples/target/classes/example/Preview.class", preview);
            this.write("xini-model/target/test-classes/example/Preview.class", preview);

            assertThat(versionViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("reports each missing published output directory")
        void reportsMissingOutput() throws IOException {
            final Repository repository = this.repository();
            Files.createDirectories(this.directory.resolve("xini-syntax/target/classes"));

            assertThat(missingOutputs(repository)).containsExactly(
                    "xini-model/target/classes: missing; build the whole reactor so that xini-model is "
                            + "compiled before xini-architecture-tests");
        }

        @Test
        @DisplayName("scanned modules are empty until a published source module is declared")
        void identifiesWhetherTheLiveVersionCheckHasInput() {
            final Repository empty = SyntheticRepository.in(this.directory.resolve("empty"))
                    .module("xini-bom")
                    .module("xini-examples")
                    .build();
            final Repository populated = SyntheticRepository.in(this.directory.resolve("populated"))
                    .module("xini-syntax")
                    .build();

            assertThat(CompiledClasses.scannedModules(empty)).isEmpty();
            assertThat(CompiledClasses.scannedModules(populated)).containsExactly("xini-syntax");
        }

        @Test
        @DisplayName("rejects null repositories")
        void rejectsNullRepositories() {
            assertThatThrownBy(() -> classFileCount(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
            assertThatThrownBy(() -> missingOutputs(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
            assertThatThrownBy(() -> versionViolations(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
        }

        /**
         * Builds the three-module repository used by version-check fixtures.
         *
         * @return synthetic repository with syntax, model and examples modules
         */
        @NotNull
        private Repository repository() {
            return SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .module("xini-model")
                    .module("xini-examples")
                    .build();
        }

        /**
         * Writes raw bytes after creating a fixture's parent directories.
         *
         * @param relativePath repository-relative fixture path
         * @param bytes exact fixture bytes
         * @throws IOException if directories or bytes cannot be written
         */
        private void write(@NotNull final String relativePath, @NotNull final byte[] bytes) throws IOException {
            final Path file = this.directory.resolve(relativePath);
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
        }
    }
}
