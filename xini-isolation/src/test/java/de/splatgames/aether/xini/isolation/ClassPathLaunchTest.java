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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts workers from a class path of one directory and from one jar, both assembled from the test's class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ClassPathLaunchTest {

    /**
     * A computed key.
     */
    private static final String APP = "#xini 1\n#scripts allow\n[s]\na: int = 1\nb: int = ${ self.a + 41 }\n";

    /**
     * A worker started from one directory evaluates a key.
     *
     * @param directory the directory the class path is merged into
     * @throws IOException if the class path cannot be copied
     */
    @Test
    void launchesFromADirectory(@NotNull @TempDir final Path directory) throws IOException {
        final Set<String> seen = new HashSet<>();
        for (final Path entry : entries()) {
            if (Files.isDirectory(entry)) {
                try (Stream<Path> files = Files.walk(entry)) {
                    for (final Path file : files.filter(Files::isRegularFile).toList()) {
                        final String name = entry.relativize(file).toString().replace('\\', '/');
                        if (seen.add(name)) {
                            final Path target = directory.resolve(name);
                            Files.createDirectories(target.getParent());
                            Files.copy(file, target);
                        }
                    }
                }
            } else {
                try (JarFile jar = new JarFile(entry.toFile())) {
                    for (final JarEntry item : jar.stream().filter(item -> !item.isDirectory()).toList()) {
                        final Path target = directory.resolve(item.getName()).normalize();
                        if (target.startsWith(directory) && seen.add(item.getName())) {
                            Files.createDirectories(target.getParent());
                            try (InputStream in = jar.getInputStream(item)) {
                                Files.copy(in, target);
                            }
                        }
                    }
                }
            }
        }

        assertThat(evaluate(ClassPath.of(List.of(directory)))).isEqualTo(42);
    }

    /**
     * A worker started from one jar evaluates a key.
     *
     * @param directory the directory the jar is written to
     * @throws IOException if the class path cannot be copied
     */
    @Test
    void launchesFromAJar(@NotNull @TempDir final Path directory) throws IOException {
        final Path jarPath = directory.resolve("merged.jar");
        final Set<String> seen = new HashSet<>();
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        seen.add(JarFile.MANIFEST_NAME);
        try (OutputStream file = Files.newOutputStream(jarPath); JarOutputStream out = new JarOutputStream(file,
                manifest)) {
            for (final Path entry : entries()) {
                if (Files.isDirectory(entry)) {
                    try (Stream<Path> files = Files.walk(entry)) {
                        for (final Path item : files.filter(Files::isRegularFile).toList()) {
                            final String name = entry.relativize(item).toString().replace('\\', '/');
                            if (seen.add(name)) {
                                out.putNextEntry(new JarEntry(name));
                                Files.copy(item, out);
                                out.closeEntry();
                            }
                        }
                    }
                } else {
                    try (JarFile jar = new JarFile(entry.toFile())) {
                        for (final JarEntry item : jar.stream().filter(item -> !item.isDirectory()).toList()) {
                            if (seen.add(item.getName())) {
                                out.putNextEntry(new JarEntry(item.getName()));
                                try (InputStream in = jar.getInputStream(item)) {
                                    in.transferTo(out);
                                }
                                out.closeEntry();
                            }
                        }
                    }
                }
            }
        }

        assertThat(evaluate(ClassPath.of(List.of(jarPath)))).isEqualTo(42);
    }

    /**
     * Evaluates the computed key with workers started from a class path.
     *
     * @param classPath the worker class path
     * @return the value
     */
    private static int evaluate(@NotNull final ClassPath classPath) {
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkers(1).withWorkerSpec(spec -> spec.classPath(classPath)))
                .build()) {
            return XiniIsolationTest.load(isolation, APP).getInt("s.b");
        }
    }

    /**
     * Lists the entries of this test's class path that the worker needs: the XINI and Aether Nodes classes and the
     * annotations. A manifest-only jar is replaced by the entries it names.
     *
     * @return the entries
     * @throws IOException if a manifest cannot be read
     */
    @NotNull
    private static List<Path> entries() throws IOException {
        final List<Path> all = new ArrayList<>();
        for (final Path entry : ClassPath.current().entries()) {
            if (Files.isRegularFile(entry)) {
                try (JarFile jar = new JarFile(entry.toFile())) {
                    final Manifest manifest = jar.getManifest();
                    final String named = manifest == null ? null
                            : manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
                    if (named != null && entry.getFileName().toString().startsWith("surefire")) {
                        for (final String part : named.trim().split("\\s+")) {
                            all.add(Path.of(URI.create(part)));
                        }
                        continue;
                    }
                }
            }
            all.add(entry);
        }
        final List<Path> needed = new ArrayList<>();
        for (final Path entry : all) {
            final String text = entry.toString();
            final boolean main = !text.contains("test-classes");
            if (main && (text.contains("xini") || text.contains("aether-nodes")
                    || entry.getFileName().toString().startsWith("annotations"))) {
                needed.add(entry);
            }
        }
        assertThat(needed).isNotEmpty();
        return needed;
    }
}
