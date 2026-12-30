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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestWatcher;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the configuration of a sample service in its own Maven build, as the documentation shows it.
 *
 * <p>The sample project binds the Aether Nodes Maven plugin, with the XINI command-line module as a plugin
 * dependency, to the {@code validate} phase. A good configuration lets the build pass; a configuration with a type
 * error fails it and names the XINI code. The nested build runs offline against a private repository seeded from this
 * reactor; nothing is installed.
 *
 * <p>Runs only with {@code -Dgroups=integration}, after the reactor jars exist:
 * {@code timeout 300 mvn -B verify -pl xini-examples -am -Dgroups=integration}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("integration")
class ConfigCheckBuildTest {

    /**
     * The launcher shared by the tests, created once the repository is seeded.
     */
    private static MavenLauncher launcher;

    /**
     * The work directory of this test class.
     */
    private static Path work;

    /**
     * The outer local repository, read as the tail.
     */
    private static Path tail;

    /**
     * Whether a test or the seeding failed, which keeps the work directory for diagnosis.
     */
    private static final AtomicBoolean FAILED = new AtomicBoolean();

    /**
     * Records the failure of a test, so that {@link #clean()} keeps the work directory.
     */
    @RegisterExtension
    static final TestWatcher WATCHER = new TestWatcher() {
        @Override
        public void testFailed(@NotNull final ExtensionContext context, @Nullable final Throwable cause) {
            FAILED.set(true);
        }
    };

    /**
     * Seeds the head repository and writes the empty settings file.
     *
     * @throws IOException if the work directory cannot be prepared
     */
    @BeforeAll
    static void seed() throws IOException {
        work = Path.of(property("xini.it.work")).toAbsolutePath().normalize();
        tail = Path.of(property("xini.it.local.repository")).toAbsolutePath().normalize();
        deleteTree(work);
        final Path head = work.resolve("repo");
        Files.createDirectories(head);
        try {
            RepositorySeed.seed(head, property("xini.it.version"), tail);
        } catch (final IOException | RuntimeException | Error failure) {
            FAILED.set(true);
            throw failure;
        }
        final Path settings = work.resolve("settings.xml");
        Files.writeString(settings, "<settings xmlns=\"http://maven.apache.org/SETTINGS/1.2.0\"/>\n",
                StandardCharsets.UTF_8);
        launcher = new MavenLauncher(Path.of(property("xini.it.maven.home")), head, tail, settings);
    }

    /**
     * Deletes the work directory, with the nested projects and the private repository, when every test passed.
     *
     * @throws IOException if a file cannot be deleted
     */
    @AfterAll
    static void clean() throws IOException {
        if (!FAILED.get() && work != null) {
            deleteTree(work);
        }
    }

    @Test
    @DisplayName("a valid configuration passes the validate phase")
    void goodConfigurationPasses() throws IOException, InterruptedException, URISyntaxException {
        final MavenLauncher.MavenRun run = build(sampleProject("good"));
        assertEquals(0, run.exitCode(), () -> MavenLauncher.tail(run.log()));
        assertTrue(run.log().contains("(check-configuration) @ inventory-service"),
                () -> MavenLauncher.tail(run.log()));
        assertNoInstalledXini();
    }

    @Test
    @DisplayName("a configuration with a type error fails the build and names the XINI code")
    void typeErrorFailsTheBuild() throws IOException, InterruptedException, URISyntaxException {
        final Path project = sampleProject("bad");
        Files.copy(resource("/maven/type-error/app.xini"), project.resolve("src/main/resources/app.xini"),
                StandardCopyOption.REPLACE_EXISTING);
        final MavenLauncher.MavenRun run = build(project);
        assertNotEquals(0, run.exitCode(), () -> MavenLauncher.tail(run.log()));
        assertTrue(run.log().contains(
                        "app.xini:5:13: error[XINI1102]: `eighty` is a string, but `server.port` needs `int`"),
                () -> MavenLauncher.tail(run.log()));
        assertNoInstalledXini();
    }

    /**
     * Runs the validate phase of a sample project with the versions of this reactor.
     *
     * @param project the project directory
     * @return the outcome of the build
     * @throws IOException if Maven cannot be started
     * @throws InterruptedException if the wait is interrupted
     */
    @NotNull
    private static MavenLauncher.MavenRun build(@NotNull final Path project)
            throws IOException, InterruptedException {
        return launcher.run(project, List.of("validate"), Map.of(
                "it.nodes.version", property("xini.it.nodes.version"),
                "it.xini.version", property("xini.it.version")));
    }

    /**
     * Copies the sample project into a fresh directory of the work directory.
     *
     * @param name the directory name
     * @return the copy
     * @throws IOException if the copy fails
     * @throws URISyntaxException if the resource location is not a file URI
     */
    @NotNull
    private static Path sampleProject(@NotNull final String name) throws IOException, URISyntaxException {
        final Path source = resource("/maven/config-check/pom.xml").getParent();
        final Path target = work.resolve(name);
        deleteTree(target);
        try (final Stream<Path> files = Files.walk(source)) {
            for (final Path file : files.toList()) {
                final Path copy = target.resolve(source.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(copy);
                } else {
                    Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return target;
    }

    /**
     * Locates a test resource on disk.
     *
     * @param name the absolute resource name
     * @return its file
     * @throws URISyntaxException if the resource location is not a file URI
     */
    @NotNull
    private static Path resource(@NotNull final String name) throws URISyntaxException {
        final URL url = Objects.requireNonNull(ConfigCheckBuildTest.class.getResource(name), name);
        return Path.of(url.toURI());
    }

    /**
     * Asserts that the outer repository still holds no XINI artifact.
     */
    private static void assertNoInstalledXini() {
        assertFalse(Files.exists(tail.resolve(RepositorySeed.GROUP_PATH)),
                "the outer local repository must not hold XINI artifacts");
    }

    /**
     * Deletes a directory tree of this test, if it exists.
     *
     * @param root the directory
     * @throws IOException if a file cannot be deleted
     */
    private static void deleteTree(@NotNull final Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (final Stream<Path> files = Files.walk(root)) {
            for (final Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    /**
     * Reads a system property the integration execution sets.
     *
     * @param name the property name
     * @return its value
     * @throws AssertionError if the property is missing
     */
    @NotNull
    private static String property(@NotNull final String name) {
        final String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new AssertionError(name + " is not set; run with -Dgroups=integration");
        }
        return value;
    }
}
