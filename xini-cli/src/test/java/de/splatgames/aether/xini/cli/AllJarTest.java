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
package de.splatgames.aether.xini.cli;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the self-contained {@code all} jar that runs {@code java -jar xini-cli-all.jar}.
 *
 * <p>The jar is made in the {@code package} phase, so this test runs after it: in its own execution of the
 * {@code integration-test} phase, or by a test run after the module was built.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AllJarTest {

    /**
     * Service file the Aether Nodes tooling reads to find drivers.
     */
    private static final String SERVICES =
            "META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider";

    /**
     * Package prefixes of the libraries the project bans; the jar holds none of their classes.
     */
    private static final List<String> BANNED = List.of("org/objectweb/asm/", "javassist/", "net/bytebuddy/",
            "net/sf/cglib/", "org/springframework/cglib/", "net/jqwik/", "org/eclipse/lsp4j/",
            "com/oracle/truffle/", "org/graalvm/", "com/google/gson/", "com/fasterxml/jackson/",
            "com/google/common/", "lombok/", "org/mockito/", "org/slf4j/", "org/apache/logging/", "org/apache/log4j/",
            "ch/qos/logback/", "org/apache/commons/logging/", "picocli/", "com/dylibso/chicory/compiler/");

    @Test
    @DisplayName("the all jar holds no class of a banned library")
    void allJarHoldsNoBannedLibrary() throws IOException {
        try (JarFile file = new JarFile(allJar().toFile())) {
            final List<String> found = file.stream().map(JarEntry::getName)
                    .filter(name -> BANNED.stream().anyMatch(name::startsWith)).toList();
            assertThat(found).isEmpty();
        }
    }

    @Test
    @DisplayName("java -jar of the all jar prints the version and ends with status 0")
    void allJarRuns() throws IOException, InterruptedException {
        final Path jar = allJar().toAbsolutePath();
        final String launcher = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final Process process = new ProcessBuilder(launcher, "-jar", jar.toString(), "--version")
                .redirectErrorStream(true).start();
        try {
            final boolean finished = process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(finished).as("java -jar --version ends within 60 seconds").isTrue();
            final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertAll(
                    () -> assertThat(process.exitValue()).isZero(),
                    () -> assertThat(output).startsWith("xini "));
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    @DisplayName("the all jar starts XiniMain, lists the provider, carries the explanations and no module descriptor")
    void allJarIsSelfContained() throws IOException {
        final Path jar = allJar();
        try (JarFile file = new JarFile(jar.toFile())) {
            final List<String> modules = file.stream().map(JarEntry::getName)
                    .filter(name -> name.endsWith("module-info.class")).toList();
            assertAll(
                    () -> assertThat(file.getManifest().getMainAttributes().getValue("Main-Class"))
                            .isEqualTo("de.splatgames.aether.xini.cli.XiniMain"),
                    () -> assertThat(text(file, SERVICES).lines().map(String::strip))
                            .contains("de.splatgames.aether.xini.cli.XiniDriverProvider"),
                    () -> assertThat(file.getEntry("META-INF/aether-nodes/explain/XINI/XINI0001.md")).isNotNull(),
                    () -> assertThat(file.getEntry("META-INF/aether-nodes/explain/XINI/XINI7100.md")).isNotNull(),
                    () -> assertThat(file.getEntry("de/splatgames/aether/xini/cli/XiniMain.class")).isNotNull(),
                    () -> assertThat(file.getEntry("de/splatgames/aether/xini/Xini.class")).isNotNull(),
                    () -> assertThat(file.getEntry("de/splatgames/aether/nodes/driver/CompilerDriver.class"))
                            .isNotNull(),
                    () -> assertThat(modules).isEmpty());
        }
    }

    /**
     * Finds the one {@code all} jar of this module.
     *
     * @return path of the jar
     * @throws IOException if the build directory cannot be listed
     */
    @NotNull
    private static Path allJar() throws IOException {
        final Path target = Path.of("target");
        assertThat(target).as("build directory of xini-cli").isDirectory();
        try (Stream<Path> files = Files.list(target)) {
            final List<Path> jars = files.filter(path -> {
                final String name = path.getFileName().toString();
                return name.startsWith("xini-cli-") && name.endsWith("-all.jar");
            }).toList();
            assertThat(jars).as("all jar in " + target.toAbsolutePath()).hasSize(1);
            return jars.getFirst();
        }
    }

    /**
     * Reads one entry of a jar as UTF-8 text.
     *
     * @param file open jar
     * @param name entry name
     * @return entry text
     * @throws IOException if the entry cannot be read
     */
    @NotNull
    private static String text(@NotNull final JarFile file, @NotNull final String name) throws IOException {
        final JarEntry entry = file.getJarEntry(name);
        assertThat(entry).as(name).isNotNull();
        try (InputStream input = file.getInputStream(entry)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
