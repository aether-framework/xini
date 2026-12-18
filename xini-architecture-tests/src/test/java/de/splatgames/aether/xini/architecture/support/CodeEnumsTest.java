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

package de.splatgames.aether.xini.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-file discovery of direct XINI diagnostic-code enum declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeEnumsTest {

    /**
     * Common package used by synthetic module classes.
     */
    private static final String DIAGNOSTIC_PACKAGE = "de.splatgames.aether.xini.syntax.diagnostic";

    /**
     * Test-owned directory for synthetic repositories and compiler output.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("finds an enum implementing CodeDeclaration directly")
    void findsEnumImplementingCodeDeclaration() throws IOException {
        final Repository repository = this.compile("declaration", DIAGNOSTIC_PACKAGE + ".XiniFooCodes", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                public enum XiniFooCodes implements CodeDeclaration { VALUE }
                """);
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(findings.list()).isEmpty();
        assertThat(discovered).extracting(CompiledClass::binaryName)
                .containsExactly(DIAGNOSTIC_PACKAGE + ".XiniFooCodes");
    }

    @Test
    @DisplayName("finds an enum implementing DiagnosticCode directly")
    void findsEnumImplementingDiagnosticCode() throws IOException {
        final Repository repository = this.compile("diagnostic", DIAGNOSTIC_PACKAGE + ".XiniFooCodes", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
                public enum XiniFooCodes implements DiagnosticCode { VALUE }
                """);

        assertThat(CodeEnums.discover(CompiledClasses.list(repository, "xini-syntax"), Findings.create()))
                .extracting(CompiledClass::binaryName)
                .containsExactly(DIAGNOSTIC_PACKAGE + ".XiniFooCodes");
    }

    @Test
    @DisplayName("reports and omits an indirect code enum in a diagnostic package")
    void reportsIndirectCodeEnumLookAlike() throws IOException {
        final Repository repository = this.compile("indirect", DIAGNOSTIC_PACKAGE + ".XiniFooCodes", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                interface XiniCode extends CodeDeclaration { }
                public enum XiniFooCodes implements XiniCode { VALUE }
                """);
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(discovered).isEmpty();
        assertThat(findings.list()).containsExactly(
                "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/diagnostic/XiniFooCodes.class: "
                        + DIAGNOSTIC_PACKAGE
                        + ".XiniFooCodes is named like a code enum but does not implement CodeDeclaration directly");
    }

    @Test
    @DisplayName("ignores an indirect code enum outside a diagnostic package")
    void ignoresIndirectCodeEnumOutsideDiagnosticPackage() throws IOException {
        final Repository repository = this.compile("outside", "de.splatgames.aether.xini.syntax.XiniFooCodes", """
                package de.splatgames.aether.xini.syntax;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                interface XiniCode extends CodeDeclaration { }
                public enum XiniFooCodes implements XiniCode { VALUE }
                """);
        final Findings findings = Findings.create();

        assertThat(CodeEnums.discover(CompiledClasses.list(repository, "xini-syntax"), findings)).isEmpty();
        assertThat(findings.list()).isEmpty();
    }

    @Test
    @DisplayName("ignores an indirect code enum without a code-shaped name")
    void ignoresIndirectCodeEnumWithoutCodesSuffix() throws IOException {
        final Repository repository = this.compile("unshaped", DIAGNOSTIC_PACKAGE + ".XiniFoo", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                interface XiniCode extends CodeDeclaration { }
                public enum XiniFoo implements XiniCode { VALUE }
                """);
        final Findings findings = Findings.create();

        assertThat(CodeEnums.discover(CompiledClasses.list(repository, "xini-syntax"), findings)).isEmpty();
        assertThat(findings.list()).isEmpty();
    }

    @Test
    @DisplayName("ignores an enum-constant body and returns its declaration once")
    void ignoresConstantBodyClass() throws IOException {
        final Repository repository = this.compile("body", DIAGNOSTIC_PACKAGE + ".XiniFooCodes", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                public enum XiniFooCodes implements CodeDeclaration { VALUE { } }
                """);
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(findings.list()).isEmpty();
        assertThat(discovered).extracting(CompiledClass::binaryName)
                .containsExactly(DIAGNOSTIC_PACKAGE + ".XiniFooCodes");
    }

    @Test
    @DisplayName("ignores a non-enum implementation and an ordinary enum")
    void ignoresNonCodeDeclarations() throws IOException {
        final Repository repository = this.compile("ordinary", DIAGNOSTIC_PACKAGE + ".DirectCode", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                public final class DirectCode implements CodeDeclaration { }
                enum Mode { VALUE }
                """);
        final Findings findings = Findings.create();

        assertThat(CodeEnums.discover(CompiledClasses.list(repository, "xini-syntax"), findings)).isEmpty();
        assertThat(findings.list()).isEmpty();
    }

    @Test
    @DisplayName("finds a nested code enum by its binary name")
    void findsNestedEnum() throws IOException {
        final Repository repository = this.compile("nested", DIAGNOSTIC_PACKAGE + ".Outer", """
                package de.splatgames.aether.xini.syntax.diagnostic;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                public final class Outer {
                    public enum InnerCodes implements CodeDeclaration { VALUE }
                }
                """);
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(findings.list()).isEmpty();
        assertThat(discovered).extracting(CompiledClass::binaryName)
                .containsExactly(DIAGNOSTIC_PACKAGE + ".Outer$InnerCodes");
    }

    @Test
    @DisplayName("reports a class file that cannot be parsed")
    void reportsUnparsableFile() throws IOException {
        final Repository repository = this.repository("broken");
        final Path file = output(repository).resolve("Broken.class");
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[]{'C', 'A', 'F', 'E'});
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(discovered).isEmpty();
        assertThat(findings.list()).singleElement().asString().startsWith(
                "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/diagnostic/Broken.class: "
                        + "cannot be parsed as a class file: ");
    }

    @Test
    @DisplayName("reports when a class declaration disagrees with its output path")
    void reportsPathNameMismatch() throws IOException {
        final Repository repository = this.compile("mismatch", "x.Y", """
                package x;
                import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
                public enum Y implements CodeDeclaration { VALUE }
                """);
        final Path source = repository.moduleDirectory("xini-syntax").resolve("target/classes/x/Y.class");
        final Path target = output(repository).resolve("Z.class");
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
        Files.delete(source);
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "xini-syntax"), findings);

        assertThat(discovered).isEmpty();
        assertThat(findings.list()).containsExactly(
                "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/diagnostic/Z.class: "
                        + "declares x.Y but its path names " + DIAGNOSTIC_PACKAGE + ".Z");
    }

    @Test
    @DisplayName("wraps a class-file read failure with its repository-relative path")
    void reportsReadFailure() throws IOException {
        final Repository repository = this.repository("read-failure");
        final String relative =
                "xini-syntax/target/classes/de/splatgames/aether/xini/syntax/diagnostic/Unreadable.class";
        final Path directoryPath = repository.root().resolve(relative);
        Files.createDirectories(directoryPath);
        final CompiledClass unreadable = new CompiledClass(
                directoryPath, relative, "xini-syntax", DIAGNOSTIC_PACKAGE + ".Unreadable");

        assertThatThrownBy(() -> CodeEnums.discover(List.of(unreadable), Findings.create()))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read " + relative);
    }

    @Test
    @DisplayName("rejects null discovery arguments and entries")
    void rejectsNullArguments() {
        final List<CompiledClass> classesWithNull = new ArrayList<>();
        classesWithNull.add(null);

        assertAll(
                () -> assertThatThrownBy(() -> CodeEnums.discover(null, Findings.create()))
                        .isInstanceOf(NullPointerException.class).hasMessage("classes"),
                () -> assertThatThrownBy(() -> CodeEnums.discover(List.of(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("findings"),
                () -> assertThatThrownBy(() -> CodeEnums.discover(classesWithNull, Findings.create()))
                        .isInstanceOf(NullPointerException.class));
    }

    /**
     * Compiles one fixture together with minimal diagnostic-code interfaces.
     *
     * @param name test directory name
     * @param binaryName binary name of the public fixture source
     * @param source complete public fixture source
     * @return repository containing compiled fixture classes
     * @throws IOException if a fixture source or output directory cannot be written
     */
    @NotNull
    private Repository compile(@NotNull final String name, @NotNull final String binaryName,
                               @NotNull final String source) throws IOException {
        final Repository repository = this.repository(name);
        final Path sourceRoot = repository.root().resolve("fixture-sources");
        final List<Path> sources = new ArrayList<>();
        sources.add(writeSource(sourceRoot,
                "de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode", """
                        package de.splatgames.aether.nodes.diagnostic.code;
                        public interface DiagnosticCode { }
                        """));
        sources.add(writeSource(sourceRoot,
                "de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration", """
                        package de.splatgames.aether.nodes.diagnostic.code;
                        public interface CodeDeclaration extends DiagnosticCode { }
                        """));
        sources.add(writeSource(sourceRoot, binaryName, source));
        final Path output = repository.moduleDirectory("xini-syntax").resolve("target/classes");
        Files.createDirectories(output);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-d", output.toString()));
        for (final Path sourceFile : sources) {
            arguments.add(sourceFile.toString());
        }
        final int exit = compiler.run(null, null, null, arguments.toArray(String[]::new));
        assertThat(exit).as("fixture compiler exit code").isZero();
        return repository;
    }

    /**
     * Builds the minimal published-module repository used by one test.
     *
     * @param name test directory name
     * @return synthetic repository containing the syntax module
     */
    @NotNull
    private Repository repository(@NotNull final String name) {
        return SyntheticRepository.in(this.directory.resolve(name))
                .module("xini-syntax")
                .build();
    }

    /**
     * Writes one Java fixture source at its package-derived path.
     *
     * @param sourceRoot fixture source root
     * @param binaryName public top-level binary name
     * @param source complete source text
     * @return path of the written source
     * @throws IOException if directories or source text cannot be written
     */
    @NotNull
    private static Path writeSource(@NotNull final Path sourceRoot, @NotNull final String binaryName,
                                    @NotNull final String source) throws IOException {
        final Path file = sourceRoot.resolve(binaryName.replace('.', '/') + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
        return file;
    }

    /**
     * Resolves the diagnostic package output directory.
     *
     * @param repository repository containing the syntax module
     * @return package output path
     */
    @NotNull
    private static Path output(@NotNull final Repository repository) {
        return repository.moduleDirectory("xini-syntax")
                .resolve("target/classes/de/splatgames/aether/xini/syntax/diagnostic");
    }
}
