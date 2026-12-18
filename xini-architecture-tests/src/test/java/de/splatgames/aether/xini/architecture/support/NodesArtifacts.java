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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Classifies framework packages by their owning artifact.
 *
 * <p>Artifact roots use longest-prefix matching because several framework artifacts live below packages that belong to
 * core. Published artifact order is stable. Static data and returned collections are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodesArtifacts {

    /**
     * Maven group of all framework artifacts.
     */
    public static final String GROUP = "de.splatgames.aether.nodes";

    /**
     * Root package of the framework namespace.
     */
    public static final String ROOT_PACKAGE = "de.splatgames.aether.nodes";

    /**
     * Artifact owning the framework root and every unmatched descendant.
     */
    public static final String CORE = "aether-nodes-core";

    /**
     * All package roots, including unpublished roots needed for truthful classification.
     */
    private static final List<Artifact> ARTIFACTS = createArtifacts();

    /**
     * Published artifact identifiers in stable framework order.
     */
    private static final List<String> PUBLISHED = ARTIFACTS.stream()
            .filter(Artifact::published)
            .map(Artifact::artifactId)
            .toList();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private NodesArtifacts() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the framework artifact owning a package by longest root match.
     *
     * @param packageName package name to classify
     * @return full artifact id, or {@code null} outside the framework namespace
     * @throws NullPointerException if {@code packageName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String artifactOf(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        if (!JavaNames.isWithin(packageName, ROOT_PACKAGE)) {
            return null;
        }
        Artifact best = null;
        for (final Artifact artifact : ARTIFACTS) {
            if (JavaNames.isWithin(packageName, artifact.rootPackage())
                    && (best == null || artifact.rootPackage().length() > best.rootPackage().length())) {
                best = artifact;
            }
        }
        return best == null ? CORE : best.artifactId();
    }

    /**
     * Reports whether an artifact is a published framework jar.
     *
     * @param artifactId full artifact id
     * @return {@code true} for one of the published jars
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isPublished(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        return PUBLISHED.contains(artifactId);
    }

    /**
     * Returns published framework jars in stable order.
     *
     * @return immutable artifact-id list
     */
    @NotNull
    public static @Unmodifiable List<String> published() {
        return PUBLISHED;
    }

    /**
     * Builds package roots in stable framework artifact order.
     *
     * @return immutable package-root table
     */
    @NotNull
    private static List<Artifact> createArtifacts() {
        final List<Artifact> artifacts = new ArrayList<>();
        artifacts.add(artifact("core", "", true));
        artifacts.add(artifact("analysis", ".analysis", true));
        artifacts.add(artifact("combinator", ".combinator", true));
        artifacts.add(artifact("driver", ".driver", true));
        artifacts.add(artifact("emit", ".emit", true));
        artifacts.add(artifact("format", ".format", true));
        artifacts.add(artifact("ide", ".ide", true));
        artifacts.add(artifact("ir", ".ir", true));
        artifacts.add(artifact("json", ".json", true));
        artifacts.add(artifact("jvm", ".jvm", true));
        artifacts.add(artifact("kit-config", ".kit.config", true));
        artifacts.add(artifact("kit-jvmsig", ".kit.jvmsig", true));
        artifacts.add(artifact("kit-lines", ".kit.lines", true));
        artifacts.add(artifact("lsp", ".lsp", true));
        artifacts.add(artifact("maven-plugin", ".maven.plugin", true));
        artifacts.add(artifact("preprocess", ".preprocess", true));
        artifacts.add(artifact("process", ".process", true));
        artifacts.add(artifact("query", ".query", true));
        artifacts.add(artifact("runtime", ".runtime", true));
        artifacts.add(artifact("testkit", ".testkit", true));
        artifacts.add(artifact("testkit-junit", ".testkit.junit", true));
        artifacts.add(artifact("wasm", ".wasm", true));
        artifacts.add(artifact("examples", ".examples", false));
        artifacts.add(artifact("benchmarks", ".benchmarks", false));
        artifacts.add(artifact("architecture-tests", ".architecture", false));
        artifacts.add(artifact("maven-plugin-it", ".maven.plugin.it", false));
        return List.copyOf(artifacts);
    }

    /**
     * Creates one package-root entry.
     *
     * @param suffix artifact suffix after {@code aether-nodes-}
     * @param packageSuffix package suffix after the framework root
     * @param published whether the artifact is published
     * @return package-root entry
     */
    @NotNull
    private static Artifact artifact(@NotNull final String suffix, @NotNull final String packageSuffix,
                                     final boolean published) {
        return new Artifact("aether-nodes-" + suffix, ROOT_PACKAGE + packageSuffix, published);
    }

    /**
     * Associates one artifact with its package root and publication status.
     *
     * @param artifactId full artifact id
     * @param rootPackage owned package root
     * @param published whether the artifact is published
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Artifact(@NotNull String artifactId, @NotNull String rootPackage, boolean published) {
    }
}
