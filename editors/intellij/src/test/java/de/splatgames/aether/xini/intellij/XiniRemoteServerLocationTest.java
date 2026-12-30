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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the server command of projects in a non-local environment against a scripted environment, without the
 * IntelliJ Platform.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniRemoteServerLocationTest {

    /**
     * Path of the copied jar that the scripted environment reports.
     */
    private static final String INSTALLED_JAR = "/home/vscode/.cache/xini-intellij/server/0123/xini-lsp-all.jar";

    @Test
    @DisplayName("refuses a Java on the PATH of the environment that is older than 25")
    void refusesAnOldJava() {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.onPath.put("java", "/usr/bin/java");
        environment.releases.put("/usr/bin/java", "IMPLEMENTOR=\"x\"\nJAVA_VERSION=\"21.0.4\"\n");

        final XiniServerLocation.OldJavaException refused = assertThrows(XiniServerLocation.OldJavaException.class,
                () -> XiniServerLocation.remoteJavaExecutable(environment));

        assertTrue(refused.getMessage().startsWith("XINI needs Java 25 or newer; set XINI_JAVA_HOME."),
                refused.getMessage());
        assertTrue(refused.getMessage().endsWith(
                " /usr/bin/java in the project environment devcontainer is Java 21."), refused.getMessage());
    }

    @Test
    @DisplayName("uses java from the environment's PATH and a copy of the bundled jar")
    void usesEnvironmentJavaAndCopiedJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path bundled = bundledJar(temporary);
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.onPath.put("java", "/usr/lib/jvm/java-25/bin/java");

        final List<String> command = XiniServerLocation.remoteCommand(environment, temporary);

        assertEquals(List.of("/usr/lib/jvm/java-25/bin/java", "-jar", INSTALLED_JAR, "--stdio"), command);
        assertEquals(List.of(bundled), environment.installed);
    }

    @Test
    @DisplayName("prefers the environment's XINI_JAVA_HOME over java on its PATH")
    void prefersConfiguredJavaHome(@TempDir @NotNull final Path temporary) throws Exception {
        bundledJar(temporary);
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_JAVA_HOME", " /opt/jdk-25/ ");
        environment.files.add("/opt/jdk-25/bin/java");
        environment.onPath.put("java", "/usr/bin/java");

        final List<String> command = XiniServerLocation.remoteCommand(environment, temporary);

        assertEquals("/opt/jdk-25/bin/java", command.getFirst());
    }

    @Test
    @DisplayName("treats a blank XINI_JAVA_HOME of the environment as absent")
    void ignoresBlankJavaHome() throws Exception {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_JAVA_HOME", "  ");
        environment.onPath.put("java", "/usr/bin/java");

        assertEquals("/usr/bin/java", XiniServerLocation.remoteJavaExecutable(environment));
    }

    @Test
    @DisplayName("rejects a relative XINI_JAVA_HOME without looking on the PATH")
    void rejectsRelativeJavaHome() {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_JAVA_HOME", "jdk");
        environment.onPath.put("java", "/usr/bin/java");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteJavaExecutable(environment));

        assertEquals("XINI_JAVA_HOME is jdk in the project environment devcontainer; an absolute path inside that"
                + " environment is required.", failure.getMessage());
        assertTrue(environment.lookups.isEmpty());
    }

    @Test
    @DisplayName("rejects a Windows host path as XINI_JAVA_HOME of a POSIX environment")
    void rejectsHostPathInPosixEnvironment() {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_JAVA_HOME", "C:\\Program Files\\Java\\jdk-25");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteJavaExecutable(environment));

        assertTrue(failure.getMessage().endsWith("an absolute path inside that environment is required."));
    }

    @Test
    @DisplayName("reports a XINI_JAVA_HOME without an executable instead of falling back")
    void rejectsJavaHomeWithoutExecutable() {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_JAVA_HOME", "/opt/jdk-25");
        environment.onPath.put("java", "/usr/bin/java");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteJavaExecutable(environment));

        assertEquals("XINI_JAVA_HOME is /opt/jdk-25 in the project environment devcontainer, but"
                + " /opt/jdk-25/bin/java does not exist there.", failure.getMessage());
        assertTrue(environment.lookups.isEmpty());
    }

    @Test
    @DisplayName("reports an environment without Java and names both remedies")
    void reportsMissingJava(@TempDir @NotNull final Path temporary) throws Exception {
        bundledJar(temporary);
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteCommand(environment, temporary));

        assertEquals("No java was found on the PATH of the project environment devcontainer. Install Java 25 in that"
                + " environment, or set XINI_JAVA_HOME there to a Java 25 home inside it.", failure.getMessage());
        assertEquals(List.of("java"), environment.lookups);
        assertTrue(environment.installed.isEmpty());
    }

    @Test
    @DisplayName("uses java.exe and backslashes in a Windows environment")
    void usesWindowsSyntax() throws Exception {
        final ScriptedEnvironment environment = new ScriptedEnvironment(true);
        environment.variables.put("XINI_JAVA_HOME", "C:\\jdk-25\\");
        environment.files.add("C:\\jdk-25\\bin\\java.exe");

        assertEquals("C:\\jdk-25\\bin\\java.exe", XiniServerLocation.remoteJavaExecutable(environment));
    }

    @Test
    @DisplayName("looks java.exe up on the PATH of a Windows environment")
    void looksUpWindowsExecutable() throws Exception {
        final ScriptedEnvironment environment = new ScriptedEnvironment(true);
        environment.onPath.put("java.exe", "C:\\jdk-25\\bin\\java.exe");

        assertEquals("C:\\jdk-25\\bin\\java.exe", XiniServerLocation.remoteJavaExecutable(environment));
        assertEquals(List.of("java.exe"), environment.lookups);
    }

    @Test
    @DisplayName("uses the environment's XINI_SERVER_JAR verbatim and copies nothing")
    void usesConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_SERVER_JAR", " /workspace/xini-lsp-all.jar ");
        environment.files.add("/workspace/xini-lsp-all.jar");

        final String jar = XiniServerLocation.remoteServerJar(environment, temporary);

        assertEquals("/workspace/xini-lsp-all.jar", jar);
        assertTrue(environment.installed.isEmpty());
    }

    @Test
    @DisplayName("rejects a relative XINI_SERVER_JAR without copying the bundled jar")
    void rejectsRelativeServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        bundledJar(temporary);
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_SERVER_JAR", "xini-lsp-all.jar");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteServerJar(environment, temporary));

        assertEquals("XINI_SERVER_JAR is xini-lsp-all.jar in the project environment devcontainer; an absolute path"
                + " inside that environment is required.", failure.getMessage());
        assertTrue(environment.installed.isEmpty());
    }

    @Test
    @DisplayName("rejects a XINI_SERVER_JAR that is missing in the environment without copying the bundled jar")
    void rejectsMissingServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        bundledJar(temporary);
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.variables.put("XINI_SERVER_JAR", "/workspace/missing.jar");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteServerJar(environment, temporary));

        assertEquals("XINI_SERVER_JAR is /workspace/missing.jar in the project environment devcontainer, but it is"
                + " not a regular file there.", failure.getMessage());
        assertTrue(environment.installed.isEmpty());
    }

    @Test
    @DisplayName("reports a missing bundled jar before touching the environment")
    void reportsMissingBundledJar(@TempDir @NotNull final Path temporary) {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteServerJar(environment, temporary));

        assertTrue(failure.getMessage().startsWith("The language server jar was not found at "));
        assertTrue(environment.installed.isEmpty());
    }

    @Test
    @DisplayName("reports an unknown plugin directory in a non-local environment")
    void reportsUnknownPluginDirectory() {
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> XiniServerLocation.remoteServerJar(environment, null));

        assertTrue(failure.getMessage().contains("the plugin directory (unknown)"));
    }

    @Test
    @DisplayName("propagates a failed copy into the environment")
    void propagatesCopyFailure(@TempDir @NotNull final Path temporary) throws Exception {
        bundledJar(temporary);
        final IOException expected = new IOException("disk full");
        final ScriptedEnvironment environment = new ScriptedEnvironment(false);
        environment.installFailure = expected;

        final IOException failure = assertThrows(IOException.class,
                () -> XiniServerLocation.remoteServerJar(environment, temporary));

        assertSame(expected, failure);
    }

    @Test
    @DisplayName("tells absolute paths apart in POSIX syntax")
    void classifiesPosixPaths() {
        assertTrue(XiniServerLocation.isAbsoluteTargetPath("/", false));
        assertTrue(XiniServerLocation.isAbsoluteTargetPath("/usr/bin/java", false));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("usr/bin/java", false));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("C:\\jdk", false));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("", false));
    }

    @Test
    @DisplayName("tells absolute paths apart in Windows syntax")
    void classifiesWindowsPaths() {
        assertTrue(XiniServerLocation.isAbsoluteTargetPath("C:\\jdk", true));
        assertTrue(XiniServerLocation.isAbsoluteTargetPath("d:/jdk", true));
        assertTrue(XiniServerLocation.isAbsoluteTargetPath("\\\\server\\share\\jdk", true));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("C:jdk", true));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("\\jdk", true));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("/usr/bin", true));
        assertFalse(XiniServerLocation.isAbsoluteTargetPath("1:\\jdk", true));
    }

    @Test
    @DisplayName("joins names with the environment's separator and keeps a root")
    void joinsTargetPaths() {
        assertEquals("/bin/java", XiniServerLocation.joinTargetPath("/", false, "bin", "java"));
        assertEquals("/opt/jdk/bin/java", XiniServerLocation.joinTargetPath("/opt/jdk//", false, "bin", "java"));
        assertEquals("C:\\bin\\java.exe", XiniServerLocation.joinTargetPath("C:\\", true, "bin", "java.exe"));
        assertEquals("C:\\jdk\\bin\\java.exe", XiniServerLocation.joinTargetPath("C:\\jdk/", true, "bin", "java.exe"));
    }

    /**
     * Creates the bundled jar below a plugin directory.
     *
     * @param pluginDirectory plugin directory
     * @return the created jar
     * @throws IOException if the jar cannot be created
     */
    @NotNull
    private static Path bundledJar(@NotNull final Path pluginDirectory) throws IOException {
        return Files.writeString(Files.createDirectories(pluginDirectory.resolve("server")).resolve("xini-lsp-all.jar"),
                "jar");
    }

    /**
     * Target environment whose variables, files and {@code PATH} entries a test scripts, recording each lookup and
     * copy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScriptedEnvironment implements XiniTargetEnvironment {

        /**
         * Whether the environment uses Windows syntax.
         */
        private final boolean windows;

        /**
         * Environment variables by name.
         */
        @NotNull
        private final Map<String, String> variables = new HashMap<>();

        /**
         * Paths that name regular files.
         */
        @NotNull
        private final Set<String> files = new HashSet<>();

        /**
         * Lookup results by executable name.
         */
        @NotNull
        private final Map<String, String> onPath = new HashMap<>();

        /**
         * The {@code release} files by executable.
         */
        @NotNull
        private final Map<String, String> releases = new HashMap<>();

        /**
         * Executable names looked up so far.
         */
        @NotNull
        private final List<String> lookups = new ArrayList<>();

        /**
         * Local jars copied so far.
         */
        @NotNull
        private final List<Path> installed = new ArrayList<>();

        /**
         * Failure thrown by the next copy, or {@code null} to succeed.
         */
        @Nullable
        private IOException installFailure;

        /**
         * Creates an empty environment.
         *
         * @param windows whether the environment uses Windows syntax
         */
        private ScriptedEnvironment(final boolean windows) {
            this.windows = windows;
        }

        /**
         * Returns the fixed environment name.
         *
         * @return {@code devcontainer}
         */
        @Override
        @NotNull
        public String name() {
            return "devcontainer";
        }

        /**
         * Returns the scripted syntax.
         *
         * @return whether the environment uses Windows syntax
         */
        @Override
        public boolean windows() {
            return this.windows;
        }

        /**
         * Returns a scripted variable.
         *
         * @param name variable name
         * @return the value, or {@code null}
         */
        @Override
        @Nullable
        public String variable(@NotNull final String name) {
            return this.variables.get(Objects.requireNonNull(name, "name"));
        }

        /**
         * Returns the scripted {@code release} file of the home of an executable.
         *
         * @param java the executable
         * @return the text, or {@code null}
         */
        @Override
        @Nullable
        public String javaRelease(@NotNull final String java) {
            return this.releases.get(Objects.requireNonNull(java, "java"));
        }

        /**
         * Tests for a scripted file.
         *
         * @param path path to test
         * @return whether the path was scripted as a file
         */
        @Override
        public boolean isRegularFile(@NotNull final String path) {
            return this.files.contains(Objects.requireNonNull(path, "path"));
        }

        /**
         * Records a lookup and returns its scripted result.
         *
         * @param executable executable name
         * @return the scripted path, or {@code null}
         */
        @Override
        @Nullable
        public String findExecutable(@NotNull final String executable) {
            this.lookups.add(Objects.requireNonNull(executable, "executable"));
            return this.onPath.get(executable);
        }

        /**
         * Records a copy and returns the fixed installed path, or throws the scripted failure.
         *
         * @param localJar jar to copy
         * @return the fixed installed path
         * @throws IOException if a failure is scripted
         */
        @Override
        @NotNull
        public String installServerJar(@NotNull final Path localJar) throws IOException {
            final IOException failure = this.installFailure;
            if (failure != null) {
                throw failure;
            }
            this.installed.add(Objects.requireNonNull(localJar, "localJar"));
            return INSTALLED_JAR;
        }
    }
}
