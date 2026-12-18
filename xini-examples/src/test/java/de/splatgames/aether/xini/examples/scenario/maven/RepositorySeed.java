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
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Seeds the private head repository of a nested Maven build with the XINI jars of this reactor.
 *
 * <p>Nothing is installed: the jars and their {@code pom.xml} files are copied from the test class path, which holds
 * the reactor jars when the build ran the {@code verify} phase, and from the reactor's root POM. Aether Nodes and
 * Maven's own plugins come from the outer local repository, which the nested build reads as a tail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RepositorySeed {

    /**
     * The repository path of the XINI group.
     */
    static final String GROUP_PATH = "de/splatgames/aether/xini";

    /**
     * The artifacts the Maven plugin needs to check a configuration: the command-line driver and what it depends on.
     */
    private static final Set<String> REQUIRED_ARTIFACTS = Set.of(
            "xini", "xini-cli", "xini-format", "xini-model", "xini-runtime", "xini-script", "xini-store",
            "xini-syntax");

    /**
     * The parent POM every module names.
     */
    private static final String PARENT_ARTIFACT = "xini-parent";

    /**
     * The module running this test, whose classes are a directory on the class path.
     */
    private static final String OWN_MODULE = "xini-examples";

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private RepositorySeed() {
        throw new AssertionError("no instances");
    }

    /**
     * Copies the reactor jars, their POMs and the parent POM into the head repository.
     *
     * @param head the private repository the nested build writes to
     * @param version the version of this reactor
     * @param tail the outer local repository the nested build only reads
     * @return the artifact identifiers copied, sorted
     * @throws IOException if a copy fails
     * @throws AssertionError if the class path holds class directories, misses a required artifact, or the tail holds
     *                        an installed XINI artifact
     */
    @NotNull
    static @Unmodifiable List<String> seed(@NotNull final Path head, @NotNull final String version,
                                           @NotNull final Path tail) throws IOException {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(tail, "tail");
        if (Files.exists(tail.resolve(GROUP_PATH))) {
            throw new AssertionError(tail.resolve(GROUP_PATH) + " holds installed XINI artifacts; XINI is never"
                    + " installed, delete that directory");
        }
        final List<Path> jars = reactorJars(version);
        final TreeSet<String> artifactIds = new TreeSet<>();
        Path parentPom = null;
        for (final Path jar : jars) {
            final Path module = jar.getParent().getParent();
            final String artifactId = module.getFileName().toString();
            final Path directory = head.resolve(GROUP_PATH).resolve(artifactId).resolve(version);
            Files.createDirectories(directory);
            Files.copy(jar, directory.resolve(artifactId + "-" + version + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
            Files.copy(module.resolve("pom.xml"), directory.resolve(artifactId + "-" + version + ".pom"),
                    StandardCopyOption.REPLACE_EXISTING);
            artifactIds.add(artifactId);
            parentPom = module.getParent().resolve("pom.xml");
        }
        final TreeSet<String> missing = new TreeSet<>(REQUIRED_ARTIFACTS);
        missing.removeAll(artifactIds);
        if (!missing.isEmpty() || parentPom == null) {
            throw new AssertionError("the test class path lacks the reactor jars " + missing
                    + "; run the verify phase of the reactor");
        }
        final Path parentDirectory = head.resolve(GROUP_PATH).resolve(PARENT_ARTIFACT).resolve(version);
        Files.createDirectories(parentDirectory);
        Files.copy(parentPom, parentDirectory.resolve(PARENT_ARTIFACT + "-" + version + ".pom"),
                StandardCopyOption.REPLACE_EXISTING);
        return List.copyOf(artifactIds);
    }

    /**
     * Collects the XINI reactor jars of a version from the test class path.
     *
     * @param version the version of this reactor
     * @return the jars, each at {@code <module>/target/<module>-<version>.jar}
     * @throws AssertionError if a XINI module appears as a class directory or a jar lies outside a reactor module
     */
    @NotNull
    private static List<Path> reactorJars(@NotNull final String version) {
        final String classPath = System.getProperty("java.class.path");
        if (classPath == null) {
            throw new AssertionError("java.class.path is not set");
        }
        final String suffix = "-" + version + ".jar";
        final List<Path> jars = new ArrayList<>();
        for (final String entry : classPath.split(Pattern.quote(File.pathSeparator), -1)) {
            if (entry.isEmpty()) {
                continue;
            }
            final Path path;
            try {
                path = Path.of(entry).toAbsolutePath().normalize();
            } catch (final InvalidPathException exception) {
                throw new AssertionError("invalid class path entry " + entry, exception);
            }
            final String module = moduleName(path);
            final String fileName = path.getFileName().toString();
            if (Files.isDirectory(path) && fileName.equals("classes") && module != null
                    && module.startsWith("xini") && !module.equals(OWN_MODULE)) {
                throw new AssertionError("run the verify phase: " + path + " is a class directory, not a jar");
            }
            if (fileName.startsWith("xini") && fileName.endsWith(suffix)) {
                final String artifactId = fileName.substring(0, fileName.length() - suffix.length());
                if (!artifactId.equals(module)
                        || !Files.isRegularFile(path.getParent().getParent().resolve("pom.xml"))) {
                    throw new AssertionError(path + " is not a jar of this reactor; build with verify, never install");
                }
                jars.add(path);
            }
        }
        return jars;
    }

    /**
     * Returns the module directory name of an entry below {@code <module>/target/}.
     *
     * @param path the class path entry
     * @return the module name, or {@code null} when the entry does not lie directly in a {@code target} directory
     */
    @Nullable
    private static String moduleName(@NotNull final Path path) {
        final Path target = path.getParent();
        if (target == null || target.getFileName() == null || !target.getFileName().toString().equals("target")) {
            return null;
        }
        final Path module = target.getParent();
        return module == null || module.getFileName() == null ? null : module.getFileName().toString();
    }
}
