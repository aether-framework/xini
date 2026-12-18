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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies module selection and class-file naming below compiled output directories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CompiledClassesTest {

    /**
     * Test-owned directory for synthetic repositories.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("keeps published modules with source packages in root-POM order")
    void scannedModulesKeepsPublishedModulesWithSources() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-bom")
                .module("xini-model")
                .module("xini-examples")
                .module("xini-script")
                .build();

        assertThat(CompiledClasses.scannedModules(repository))
                .containsExactly("xini-model", "xini-script");
    }

    @Test
    @DisplayName("lists class files below target/classes in repository-relative order")
    void listWalksTargetClasses() throws IOException {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-script")
                .build();
        writeBytes(this.directory.resolve(
                "xini-script/target/classes/de/splatgames/aether/xini/script/B.class"));
        writeBytes(this.directory.resolve(
                "xini-script/target/classes/de/splatgames/aether/xini/script/A.class"));
        writeBytes(this.directory.resolve("xini-script/target/classes/module-info.class"));
        writeBytes(this.directory.resolve("xini-script/target/test-classes/X.class"));

        final List<CompiledClass> classes = CompiledClasses.list(repository, "xini-script");

        assertThat(classes).extracting(CompiledClass::relativePath, CompiledClass::binaryName)
                .containsExactly(
                        tuple("xini-script/target/classes/de/splatgames/aether/xini/script/A.class",
                                "de.splatgames.aether.xini.script.A"),
                        tuple("xini-script/target/classes/de/splatgames/aether/xini/script/B.class",
                                "de.splatgames.aether.xini.script.B"));
        assertThat(classes).extracting(CompiledClass::module)
                .containsExactly("xini-script", "xini-script");
        assertThat(classes).extracting(CompiledClass::path).allSatisfy(path -> assertThat(path).isAbsolute());
    }

    @Test
    @DisplayName("returns an empty class list when compiled output is absent")
    void listReturnsEmptyWithoutOutput() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-script")
                .build();

        assertThat(CompiledClasses.list(repository, "xini-script")).isEmpty();
    }

    @Test
    @DisplayName("retains the nested-class marker in a binary name")
    void binaryNameKeepsNestedMarker() throws IOException {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-script")
                .build();
        writeBytes(this.directory.resolve(
                "xini-script/target/classes/de/splatgames/aether/xini/script/Outer$InnerCodes.class"));

        assertThat(CompiledClasses.list(repository, "xini-script"))
                .singleElement()
                .extracting(CompiledClass::binaryName)
                .isEqualTo("de.splatgames.aether.xini.script.Outer$InnerCodes");
    }

    @Test
    @DisplayName("compiled-class values reject null components")
    void compiledClassRejectsNullComponents() {
        final Path path = Path.of("A.class");

        assertThatThrownBy(() -> new CompiledClass(null, "A.class", "xini-model", "A"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("path");
        assertThatThrownBy(() -> new CompiledClass(path, null, "xini-model", "A"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("relativePath");
        assertThatThrownBy(() -> new CompiledClass(path, "A.class", null, "A"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("module");
        assertThatThrownBy(() -> new CompiledClass(path, "A.class", "xini-model", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("binaryName");
    }

    @Test
    @DisplayName("rejects null repository and module arguments")
    void rejectsNullArguments() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("xini-model")
                .build();

        assertThatThrownBy(() -> CompiledClasses.scannedModules(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("repository");
        assertThatThrownBy(() -> CompiledClasses.outputDirectory(null, "xini-model"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("repository");
        assertThatThrownBy(() -> CompiledClasses.outputDirectory(repository, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("module");
        assertThatThrownBy(() -> CompiledClasses.list(null, "xini-model"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("repository");
        assertThatThrownBy(() -> CompiledClasses.list(repository, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("module");
    }

    /**
     * Creates an empty binary fixture after its parent directories.
     *
     * @param path fixture path
     * @throws IOException if the fixture cannot be written
     */
    private static void writeBytes(@NotNull final Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, new byte[0]);
    }
}
