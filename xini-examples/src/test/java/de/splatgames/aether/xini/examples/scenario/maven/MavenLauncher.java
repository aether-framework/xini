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

package de.splatgames.aether.xini.examples.scenario.maven;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Starts an offline Maven build of a sample project in its own process, bounded in time.
 *
 * <p>Maven is started through its class-world launcher with the running JVM, a private head repository, the outer
 * local repository as a read-only tail and an empty settings file. Environment variables that would add JVM or Maven
 * options are removed, so the nested build sees only what the test passes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MavenLauncher {

    /**
     * The bound on one nested build.
     */
    static final Duration RUN_TIMEOUT = Duration.ofSeconds(300);

    /**
     * The number of trailing characters of the output a failure message carries.
     */
    private static final int FAILURE_TAIL_LENGTH = 8_192;

    /**
     * The installation directory of the running Maven.
     */
    @NotNull
    private final Path mavenHome;

    /**
     * The private repository the nested build writes to.
     */
    @NotNull
    private final Path head;

    /**
     * The outer local repository the nested build only reads.
     */
    @NotNull
    private final Path tail;

    /**
     * The empty settings file used as user and global settings.
     */
    @NotNull
    private final Path settings;

    /**
     * Creates a launcher.
     *
     * @param mavenHome the installation directory of Maven
     * @param head the private repository the nested build writes to
     * @param tail the outer local repository the nested build only reads
     * @param settings the settings file
     */
    MavenLauncher(@NotNull final Path mavenHome, @NotNull final Path head, @NotNull final Path tail,
                  @NotNull final Path settings) {
        this.mavenHome = Objects.requireNonNull(mavenHome, "mavenHome");
        this.head = Objects.requireNonNull(head, "head");
        this.tail = Objects.requireNonNull(tail, "tail");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Runs Maven on a project and waits at most {@link #RUN_TIMEOUT}.
     *
     * @param project the project directory holding {@code pom.xml}
     * @param goals the goals or phases to run
     * @param properties the user properties passed with {@code -D}
     * @return the exit code and the output of the build
     * @throws IOException if the process cannot be started or its output cannot be read
     * @throws InterruptedException if the wait is interrupted
     * @throws AssertionError if the build does not finish within the bound; the process tree is destroyed
     */
    @NotNull
    MavenRun run(@NotNull final Path project, @NotNull final List<String> goals,
                 @NotNull final Map<String, String> properties) throws IOException, InterruptedException {
        final Path output = project.resolve("build.log");
        final ProcessBuilder builder = new ProcessBuilder(this.command(project, goals, properties))
                .directory(project.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        final Map<String, String> environment = builder.environment();
        for (final String name : List.of("MAVEN_OPTS", "MAVEN_ARGS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS",
                "_JAVA_OPTIONS")) {
            environment.remove(name);
        }
        final Process process = builder.start();
        final Thread hook = new Thread(() -> destroyTree(process), "nested-maven-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            if (!process.waitFor(RUN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                final boolean ended = destroyTree(process);
                throw new AssertionError("nested Maven did not finish within " + RUN_TIMEOUT + " (destroyed, ended "
                        + ended + "); output tail:\n" + tail(read(output)));
            }
            return new MavenRun(process.exitValue(), read(output));
        } finally {
            destroyTree(process);                       // a no-op after a normal end; covers an interrupted wait
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (final IllegalStateException shuttingDown) {
                // the hook is already running, which is the case it exists for
            }
        }
    }

    /**
     * Destroys a process and every process it started, and waits briefly for it to end.
     *
     * <p>Also runs as a shutdown hook, so that a test JVM that the surefire fork timeout kills does not leave the
     * nested Maven build behind.
     *
     * @param process the nested Maven process
     * @return whether the process had ended after the wait
     */
    private static boolean destroyTree(@NotNull final Process process) {
        final List<ProcessHandle> descendants;
        try (final Stream<ProcessHandle> stream = process.descendants()) {
            descendants = stream.toList();
        }
        descendants.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            return process.waitFor(60, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return !process.isAlive();
        }
    }

    /**
     * Builds the command line of the class-world launcher.
     *
     * @param project the project directory
     * @param goals the goals or phases
     * @param properties the user properties
     * @return the command, starting with the java executable
     */
    @NotNull
    private List<String> command(@NotNull final Path project, @NotNull final List<String> goals,
                                 @NotNull final Map<String, String> properties) {
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("--enable-native-access=ALL-UNNAMED");
        command.add("-classpath");
        command.add(classWorlds(this.mavenHome).toString());
        command.add("-Dclassworlds.conf=" + this.mavenHome.resolve("bin").resolve("m2.conf"));
        command.add("-Dmaven.home=" + this.mavenHome);
        command.add("-Dlibrary.jansi.path=" + this.mavenHome.resolve("lib").resolve("jansi-native"));
        command.add("-Dmaven.multiModuleProjectDirectory=" + project);
        command.add("org.codehaus.plexus.classworlds.launcher.Launcher");
        command.addAll(List.of("-B", "-o", "-e", "-s", this.settings.toString(), "-gs", this.settings.toString()));
        command.add("-Dmaven.repo.local=" + this.head);
        command.add("-Dmaven.repo.local.tail=" + this.tail);
        for (final Map.Entry<String, String> property : properties.entrySet()) {
            command.add("-D" + property.getKey() + "=" + property.getValue());
        }
        command.add("-f");
        command.add(project.resolve("pom.xml").toString());
        command.addAll(goals);
        return command;
    }

    /**
     * Finds the one class-world boot jar of a Maven installation.
     *
     * @param mavenHome the installation directory
     * @return the boot jar
     * @throws AssertionError if the boot directory cannot be read or does not hold exactly one boot jar
     */
    @NotNull
    private static Path classWorlds(@NotNull final Path mavenHome) {
        final List<Path> matches;
        try (final Stream<Path> entries = Files.list(mavenHome.resolve("boot"))) {
            matches = entries.filter(path -> path.getFileName().toString().startsWith("plexus-classworlds-")
                    && path.getFileName().toString().endsWith(".jar")).toList();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read the boot directory of " + mavenHome, exception);
        }
        if (matches.size() != 1) {
            throw new AssertionError("expected one plexus-classworlds jar below " + mavenHome + ", found " + matches);
        }
        return matches.getFirst();
    }

    /**
     * Reads the output file of a build.
     *
     * @param output the file
     * @return its text, empty when the file is missing
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path output) throws IOException {
        return Files.exists(output) ? Files.readString(output, StandardCharsets.UTF_8) : "";
    }

    /**
     * Returns the end of a build output.
     *
     * @param text the output
     * @return at most the last {@link #FAILURE_TAIL_LENGTH} characters
     */
    @NotNull
    static String tail(@NotNull final String text) {
        return text.length() <= FAILURE_TAIL_LENGTH ? text : text.substring(text.length() - FAILURE_TAIL_LENGTH);
    }

    /**
     * The outcome of a nested build.
     *
     * @param exitCode the exit code of the Maven process
     * @param log the standard output and error of the build
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MavenRun(int exitCode, @NotNull String log) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code log} is {@code null}
         */
        MavenRun {
            Objects.requireNonNull(log, "log");
        }
    }
}
