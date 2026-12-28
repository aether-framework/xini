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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies server process location and command construction without loading the IntelliJ Platform.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniServerLocationTest {

    @Test
    @DisplayName("refuses a runtime whose release file states a Java older than 25, and accepts 25")
    void checksTheVersion(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createDirectories(temporary.resolve("bin")).resolve("java");
        Files.writeString(java, "");
        Files.writeString(temporary.resolve("release"), "JAVA_VERSION=\"21.0.4\"\n");

        final XiniServerLocation.OldJavaException refused = assertThrows(XiniServerLocation.OldJavaException.class,
                () -> XiniServerLocation.javaExecutable(null, temporary.toString(), false));
        assertTrue(refused.getMessage().startsWith("XINI needs Java 25 or newer; set XINI_JAVA_HOME."),
                refused.getMessage());
        assertThrows(XiniServerLocation.OldJavaException.class,
                () -> XiniServerLocation.javaExecutable(temporary.toString(), "unused", false));

        Files.writeString(temporary.resolve("release"), "JAVA_VERSION=\"25\"\n");
        assertEquals(java, XiniServerLocation.javaExecutable(null, temporary.toString(), false));

        Files.writeString(temporary.resolve("release"), "JAVA_VERSION=\"1.8.0_402\"\n");
        final XiniServerLocation.OldJavaException eight = assertThrows(XiniServerLocation.OldJavaException.class,
                () -> XiniServerLocation.javaExecutable(null, temporary.toString(), false));
        assertTrue(eight.getMessage().endsWith(" is Java 8."), eight.getMessage());
    }

    @Test
    @DisplayName("announces a refused runtime once for each project and runtime")
    void announcesARefusedRuntimeOnce() {
        final String refusal = "once " + System.nanoTime();

        assertTrue(XiniServerLocation.firstRefusal("project", refusal));
        assertFalse(XiniServerLocation.firstRefusal("project", refusal));
        assertTrue(XiniServerLocation.firstRefusal("other", refusal));
        assertTrue(XiniServerLocation.firstRefusal("project", refusal + " else"));
    }

    @Test
    @DisplayName("uses the IDE runtime Java executable when no override is configured")
    void usesRuntimeJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final Path result = XiniServerLocation.javaExecutable(null, temporary.toString(), false);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("uses java.exe on Windows")
    void usesWindowsExecutable(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java.exe"));

        final Path result = XiniServerLocation.javaExecutable(null, temporary.toString(), true);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("rejects java without the Windows executable suffix on Windows")
    void rejectsUnixExecutableOnWindows(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable(null, temporary.toString(), true));

        assertEquals("The IDE runtime " + temporary + " has no " + Path.of("bin", "java.exe")
                + ". Set XINI_JAVA_HOME to a Java 25 installation.", failure.getMessage());
    }

    @Test
    @DisplayName("prefers a configured Java home over a valid IDE runtime")
    void prefersConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("configured");
        final Path configuredJava = Files.createFile(
                Files.createDirectories(configured.resolve("bin")).resolve("java"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final Path result = XiniServerLocation.javaExecutable(configured.toString(), runtime.toString(), false);

        assertEquals(configuredJava, result);
    }

    @Test
    @DisplayName("reports an invalid configured Java home without falling back")
    void rejectsMissingConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createDirectory(temporary.resolve("x"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable(configured.toString(), runtime.toString(), false));

        assertEquals("XINI_JAVA_HOME is " + configured + ", but "
                + configured.resolve("bin").resolve("java") + " does not exist.", failure.getMessage());
    }

    @Test
    @DisplayName("treats a blank configured Java home as absent")
    void ignoresBlankConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final Path result = XiniServerLocation.javaExecutable("   ", temporary.toString(), false);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("strips a configured Java home before locating its executable")
    void stripsConfiguredJavaHome(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("configured");
        final Path configuredJava = Files.createFile(
                Files.createDirectories(configured.resolve("bin")).resolve("java"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final Path result = XiniServerLocation.javaExecutable("  " + configured + "  ", runtime.toString(), false);

        assertEquals(configuredJava, result);
    }

    @Test
    @DisplayName("reports a syntactically invalid configured Java home")
    void rejectsInvalidConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));
        final String configured = "invalid\0home";

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable(configured, runtime.toString(), false));

        assertEquals("XINI_JAVA_HOME is " + configured
                + ", but it is not a valid path; set it to a Java 25 home.", failure.getMessage());
    }

    @Test
    @DisplayName("reports an IDE runtime without a Java executable")
    void rejectsRuntimeWithoutJava(@TempDir @NotNull final Path temporary) {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable(null, temporary.toString(), false));

        assertEquals("The IDE runtime " + temporary + " has no " + Path.of("bin", "java")
                + ". Set XINI_JAVA_HOME to a Java 25 installation.", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a null IDE runtime home")
    void rejectsNullRuntimeHome() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> XiniServerLocation.javaExecutable(null, null, false));

        assertEquals("runtimeHome", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a Java executable path that is a directory")
    void rejectsJavaDirectory(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createDirectories(temporary.resolve("bin").resolve("java"));

        assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable(null, temporary.toString(), false));
    }

    @Test
    @DisplayName("rejects a relative configured server jar")
    void rejectsRelativeServerJar() {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar("relative/server.jar", null));

        assertEquals("XINI_SERVER_JAR is relative/server.jar; an absolute path is required.",
                failure.getMessage());
    }

    @Test
    @DisplayName("prefers a configured server jar over the bundled jar")
    void prefersConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createFile(temporary.resolve("configured.jar"));
        final Path plugin = temporary.resolve("plugin");
        Files.createFile(Files.createDirectories(plugin.resolve("server"))
                .resolve("xini-lsp-all.jar"));

        final Path result = XiniServerLocation.serverJar(configured.toString(), plugin);

        assertEquals(configured, result);
    }

    @Test
    @DisplayName("treats a blank configured server jar as absent")
    void ignoresBlankConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path jar = Files.createFile(Files.createDirectories(temporary.resolve("server"))
                .resolve("xini-lsp-all.jar"));

        final Path result = XiniServerLocation.serverJar("   ", temporary);

        assertEquals(jar, result);
    }

    @Test
    @DisplayName("strips a configured server jar before locating it")
    void stripsConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createFile(temporary.resolve("configured.jar"));

        final Path result = XiniServerLocation.serverJar("  " + configured + "  ", null);

        assertEquals(configured, result);
    }

    @Test
    @DisplayName("reports a syntactically invalid configured server jar")
    void rejectsInvalidConfiguredServerJar() {
        final String configured = "invalid\0server.jar";

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar(configured, null));

        assertEquals("XINI_SERVER_JAR is " + configured
                + ", but it is not a valid path; set it to an absolute language-server jar path.",
                failure.getMessage());
    }

    @Test
    @DisplayName("reports a missing configured server jar without falling back")
    void rejectsMissingConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("missing.jar").toAbsolutePath();
        final Path plugin = temporary.resolve("plugin");
        Files.createFile(Files.createDirectories(plugin.resolve("server"))
                .resolve("xini-lsp-all.jar"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar(configured.toString(), plugin));

        assertEquals("XINI_SERVER_JAR is " + configured + ", but that file does not exist.",
                failure.getMessage());
    }

    @Test
    @DisplayName("reports a configured server-jar directory as not a regular file")
    void rejectsConfiguredServerJarDirectory(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createDirectory(temporary.resolve("configured.jar")).toAbsolutePath();

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar(configured.toString(), null));

        assertEquals("XINI_SERVER_JAR is " + configured + ", but it is not a regular file.",
                failure.getMessage());
    }

    @Test
    @DisplayName("uses the server jar bundled below the plugin directory")
    void usesBundledServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path jar = Files.createFile(Files.createDirectories(temporary.resolve("server"))
                .resolve("xini-lsp-all.jar"));

        final Path result = XiniServerLocation.serverJar(null, temporary);

        assertEquals(jar, result);
    }

    @Test
    @DisplayName("accepts a bundled server symbolic link when supported")
    void acceptsBundledServerJarSymbolicLink(@TempDir @NotNull final Path temporary) throws Exception {
        final Path target = Files.createFile(temporary.resolve("server.jar"));
        final Path link = Files.createDirectories(temporary.resolve("server"))
                .resolve("xini-lsp-all.jar");
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | SecurityException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are unavailable: " + exception.getMessage());
            return;
        }

        final Path result = XiniServerLocation.serverJar(null, temporary);

        assertEquals(link, result);
    }

    @Test
    @DisplayName("reports the expected bundled server path when it is absent")
    void reportsMissingBundledServerJar(@TempDir @NotNull final Path temporary) {
        final Path expected = temporary.resolve("server").resolve("xini-lsp-all.jar");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar(null, temporary));

        assertEquals("The language server jar was not found at " + expected
                + ". Build the plugin with the server jar present, or set XINI_SERVER_JAR "
                + "to its absolute path.", failure.getMessage());
    }

    @Test
    @DisplayName("reports an unknown plugin directory when no descriptor is available")
    void reportsUnknownPluginDirectory() {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.serverJar(null, null));

        assertEquals("The language server jar was not found at the plugin directory (unknown). "
                + "Build the plugin with the server jar present, or set XINI_SERVER_JAR "
                + "to its absolute path.", failure.getMessage());
    }

    @Test
    @DisplayName("does not find a server jar placed on the plugin class path")
    void ignoresServerJarInLib(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createFile(Files.createDirectories(temporary.resolve("lib"))
                .resolve("xini-lsp-all.jar"));

        assertThrows(FileNotFoundException.class, () -> XiniServerLocation.serverJar(null, temporary));
    }

    @Test
    @DisplayName("does not find a server jar that kept its versioned build name")
    void ignoresVersionedServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createFile(Files.createDirectories(temporary.resolve("server"))
                .resolve("xini-lsp-0.2.0-SNAPSHOT-all.jar"));

        assertThrows(FileNotFoundException.class, () -> XiniServerLocation.serverJar(null, temporary));
    }

    @Test
    @DisplayName("constructs the four-element standard-I/O command")
    void constructsCommand() {
        final Path java = Path.of("j", "bin", "java");
        final Path jar = Path.of("s", "x.jar");

        final List<String> command = XiniServerLocation.command(java, jar);

        assertEquals(List.of(java.toString(), "-jar", jar.toString(), "--stdio"), command);
    }

    @Test
    @DisplayName("returns an unmodifiable command")
    void returnsUnmodifiableCommand() {
        final List<String> command = XiniServerLocation.command(
                Path.of("/j/bin/java"), Path.of("/s/x.jar"));

        assertThrows(UnsupportedOperationException.class, () -> command.add("extra"));
    }

    @Test
    @DisplayName("rejects a null Java command path")
    void rejectsNullJavaCommandPath() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> XiniServerLocation.command(null, Path.of("/s/x.jar")));

        assertEquals("java", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a null server jar command path")
    void rejectsNullServerJarCommandPath() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> XiniServerLocation.command(Path.of("/j/bin/java"), null));

        assertEquals("jar", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a relative Java home override and names the variable")
    void rejectsRelativeJavaHome() {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.javaExecutable("jdk", "/unused", false));

        assertTrue(failure.getMessage().contains("XINI_JAVA_HOME"), failure.getMessage());
        assertTrue(failure.getMessage().contains("absolute"), failure.getMessage());
    }
}
