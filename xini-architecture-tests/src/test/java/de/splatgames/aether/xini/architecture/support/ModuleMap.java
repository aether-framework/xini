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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Defines reactor module ownership and allowed dependency arrows.
 *
 * <p>Grant queries return the module itself and its direct grants. Closure queries return every reachable reactor
 * module. Package ownership uses the longest matching module root, allowing every other module to sit below the
 * namespace of the facade. Static data and returned collections are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleMap {

    /**
     * Root namespace shared by all project packages, and the root package of the facade.
     */
    public static final String ROOT_PACKAGE = "de.splatgames.aether.xini";

    /**
     * Artifact id of the facade, the one module whose artifact id carries no suffix.
     */
    public static final String FACADE = "xini";

    /**
     * Framework artifacts granted to test sources in every module.
     */
    public static final @Unmodifiable Set<String> NODES_TEST_SUPPORT = Set.of(
            "aether-nodes-testkit", "aether-nodes-testkit-junit");

    /**
     * Runtime-library modules whose production sources are confined to the permitted JDK surface.
     */
    public static final @Unmodifiable List<String> RUNTIME_LIBRARY = List.of(
            "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini");

    /**
     * Artifact-id prefix used by all reactor modules other than the facade.
     */
    private static final String ARTIFACT_PREFIX = "xini-";

    /**
     * Module specifications in stable project order.
     */
    private static final List<ModuleSpec> MODULES = createModules();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private ModuleMap() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns all known modules in stable project order.
     *
     * @return immutable list of the complete module map
     */
    @NotNull
    public static @Unmodifiable List<ModuleSpec> modules() {
        return MODULES;
    }

    /**
     * Finds a module specification by full artifact id.
     *
     * @param artifactId artifact id to locate
     * @return matching specification, or {@code null} when unknown
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ModuleSpec find(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        for (final ModuleSpec module : MODULES) {
            if (module.artifactId().equals(artifactId)) {
                return module;
            }
        }
        return null;
    }

    /**
     * Returns the source module and its directly granted reactor dependencies.
     *
     * @param artifactId source module artifact id
     * @return immutable set containing the module and its direct dependencies
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> grantedModules(@NotNull final String artifactId) {
        final ModuleSpec module = requireModule(artifactId);
        final Set<String> result = new LinkedHashSet<>();
        result.add(module.artifactId());
        result.addAll(module.dependencies());
        return Set.copyOf(result);
    }

    /**
     * Returns the framework artifacts directly granted to one source set.
     *
     * <p>Test sources receive the production grants and the two framework test-support artifacts.
     *
     * @param artifactId source module artifact id
     * @param set source set receiving the grants
     * @return immutable set of full framework artifact ids
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> grantedNodes(@NotNull final String artifactId,
                                                         @NotNull final SourceSet set) {
        Objects.requireNonNull(set, "set");
        final ModuleSpec module = requireModule(artifactId);
        if (set == SourceSet.MAIN) {
            return module.nodes();
        }
        final Set<String> result = new LinkedHashSet<>(module.nodes());
        result.addAll(NODES_TEST_SUPPORT);
        return Set.copyOf(result);
    }

    /**
     * Returns the reflexive transitive closure allowed from production sources.
     *
     * @param artifactId source module artifact id
     * @return immutable set containing the module and every reachable direct dependency
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> allowedMain(@NotNull final String artifactId) {
        final ModuleSpec start = requireModule(artifactId);
        final Set<String> result = new LinkedHashSet<>();
        final Deque<String> pending = new ArrayDeque<>();
        pending.push(start.artifactId());
        while (!pending.isEmpty()) {
            final String current = pending.pop();
            if (!result.add(current)) {
                continue;
            }
            final ModuleSpec module = requireModule(current);
            for (final String dependency : module.dependencies()) {
                pending.push(dependency);
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Returns the closure of reactor modules allowed from test sources.
     *
     * <p>Test sources follow the same arrows between reactor modules as production sources. Test support comes from
     * outside the reactor and therefore adds no module to the closure.
     *
     * @param artifactId source module artifact id
     * @return immutable allowed module set
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> allowedTest(@NotNull final String artifactId) {
        return allowedMain(artifactId);
    }

    /**
     * Finds the module owning a package by longest root-package match.
     *
     * @param packageName package name to classify
     * @return owning module, or {@code null} outside the project namespace
     * @throws NullPointerException if {@code packageName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String ownerOf(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        if (!JavaNames.isWithin(packageName, ROOT_PACKAGE)) {
            return null;
        }
        ModuleSpec best = null;
        for (final ModuleSpec module : MODULES) {
            final String rootPackage = module.rootPackage();
            if (rootPackage != null && JavaNames.isWithin(packageName, rootPackage)
                    && (best == null || rootPackage.length() > Objects.requireNonNull(best.rootPackage()).length())) {
                best = module;
            }
        }
        return best == null ? null : best.artifactId();
    }

    /**
     * Reports whether a known module owns a Java package root.
     *
     * @param artifactId module artifact id
     * @return {@code true} when the module has source packages; {@code false} for unknown modules and the BOM
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Contract(pure = true)
    public static boolean hasSources(@NotNull final String artifactId) {
        final ModuleSpec module = find(artifactId);
        return module != null && module.rootPackage() != null;
    }

    /**
     * Returns a known module or throws the stable unknown-module error.
     *
     * @param artifactId module artifact id
     * @return matching module specification
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the artifact id is unknown
     */
    @NotNull
    private static ModuleSpec requireModule(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        final ModuleSpec module = find(artifactId);
        if (module == null) {
            throw new IllegalArgumentException("unknown module " + artifactId);
        }
        return module;
    }

    /**
     * Builds the immutable module table in stable project order.
     *
     * @return complete module list
     */
    @NotNull
    private static List<ModuleSpec> createModules() {
        final List<ModuleSpec> modules = new ArrayList<>();
        modules.add(spec("bom", null, true, Set.of(), Set.of()));
        modules.add(spec("syntax", ".syntax", true, Set.of(), nodes("core")));
        modules.add(spec("model", ".model", true, artifacts("syntax"), nodes("core", "preprocess")));
        modules.add(spec("script", ".script", true, artifacts("syntax", "model"),
                nodes("core", "analysis")));
        modules.add(spec("runtime", ".runtime", true, artifacts("model", "script"),
                nodes("core", "runtime")));
        modules.add(spec("store", ".store", true, artifacts("syntax", "model"), nodes("core", "json")));
        modules.add(new ModuleSpec(FACADE, ROOT_PACKAGE, true,
                artifacts("syntax", "model", "script", "runtime", "store"),
                nodes("core", "preprocess", "runtime")));
        modules.add(spec("format", ".format", true, artifacts("syntax"), nodes("core", "format")));
        modules.add(spec("isolation", ".isolation", true,
                direct(FACADE, "model", "script", "runtime"), nodes("core", "runtime", "json", "process")));
        modules.add(spec("cli", ".cli", true,
                direct(FACADE, "syntax", "model", "script", "store", "format"),
                nodes("core", "json", "driver")));
        modules.add(spec("lsp", ".lsp", true,
                direct(FACADE, "syntax", "model", "script", "format"),
                nodes("core", "query", "format", "ide", "json", "lsp")));

        final List<String> publishedSources = modules.stream()
                .filter(ModuleSpec::published)
                .filter(module -> module.rootPackage() != null)
                .map(ModuleSpec::artifactId)
                .toList();
        final Set<String> publishedNodes = new LinkedHashSet<>();
        for (final ModuleSpec module : modules) {
            if (module.published()) {
                publishedNodes.addAll(module.nodes());
            }
        }
        final Set<String> unpublishedNodes = Set.copyOf(publishedNodes);
        modules.add(new ModuleSpec(ARTIFACT_PREFIX + "examples", ROOT_PACKAGE + ".examples", false,
                Set.copyOf(publishedSources), unpublishedNodes));
        modules.add(new ModuleSpec(ARTIFACT_PREFIX + "conformance", ROOT_PACKAGE + ".conformance", false,
                Set.copyOf(publishedSources), unpublishedNodes));
        modules.add(new ModuleSpec(ARTIFACT_PREFIX + "architecture-tests", ROOT_PACKAGE + ".architecture", false,
                Set.copyOf(publishedSources), unpublishedNodes));
        modules.add(new ModuleSpec(ARTIFACT_PREFIX + "benchmarks", ROOT_PACKAGE + ".benchmarks", false,
                Set.copyOf(publishedSources), unpublishedNodes));
        return List.copyOf(modules);
    }

    /**
     * Creates a module specification from full direct dependency and framework-artifact sets.
     *
     * @param shortArtifact artifact id without the common prefix
     * @param rootSuffix package suffix below the root namespace, or {@code null} for no sources
     * @param published whether the module is published
     * @param dependencies direct XINI dependencies using full artifact ids
     * @param nodes direct Aether Nodes grants using full artifact ids
     * @return immutable module specification
     */
    @NotNull
    private static ModuleSpec spec(@NotNull final String shortArtifact, @Nullable final String rootSuffix,
                                   final boolean published, @NotNull final Set<String> dependencies,
                                   @NotNull final Set<String> nodes) {
        final String rootPackage = rootSuffix == null ? null : ROOT_PACKAGE + rootSuffix;
        return new ModuleSpec(ARTIFACT_PREFIX + shortArtifact, rootPackage, published, dependencies, nodes);
    }

    /**
     * Qualifies XINI artifact suffixes.
     *
     * @param suffixes artifact suffixes
     * @return immutable set of full artifact ids
     */
    @NotNull
    private static Set<String> artifacts(@NotNull final String... suffixes) {
        final Set<String> result = new LinkedHashSet<>();
        for (final String suffix : suffixes) {
            result.add(ARTIFACT_PREFIX + suffix);
        }
        return Set.copyOf(result);
    }

    /**
     * Qualifies dependencies containing the facade and suffixed artifacts.
     *
     * @param first full artifact id of the facade
     * @param suffixes remaining artifact suffixes
     * @return immutable set of full artifact ids
     */
    @NotNull
    private static Set<String> direct(@NotNull final String first, @NotNull final String... suffixes) {
        final Set<String> result = new LinkedHashSet<>();
        result.add(first);
        result.addAll(artifacts(suffixes));
        return Set.copyOf(result);
    }

    /**
     * Qualifies Aether Nodes artifact suffixes.
     *
     * @param suffixes artifact suffixes
     * @return immutable set of full artifact ids
     */
    @NotNull
    private static Set<String> nodes(@NotNull final String... suffixes) {
        final Set<String> result = new LinkedHashSet<>();
        for (final String suffix : suffixes) {
            result.add("aether-nodes-" + suffix);
        }
        return Set.copyOf(result);
    }

    /**
     * Describes package ownership, publication and direct dependency arrows for one module.
     *
     * @param artifactId full Maven artifact id
     * @param rootPackage root package, or {@code null} for a source-free module
     * @param published whether the artifact is part of the published API
     * @param dependencies immutable direct reactor dependencies using full artifact ids
     * @param nodes immutable direct framework-artifact grants using full artifact ids
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ModuleSpec(@NotNull String artifactId, @Nullable String rootPackage, boolean published,
                             @NotNull @Unmodifiable Set<String> dependencies,
                             @NotNull @Unmodifiable Set<String> nodes) {

        /**
         * Validates components and defensively copies direct grants.
         *
         * @param artifactId full Maven artifact id
         * @param rootPackage root package, or {@code null}
         * @param published whether the artifact is published
         * @param dependencies direct reactor dependencies
         * @param nodes direct framework-artifact grants
         * @throws NullPointerException if {@code artifactId}, {@code dependencies}, or {@code nodes} is {@code null}
         */
        public ModuleSpec {
            Objects.requireNonNull(artifactId, "artifactId");
            dependencies = Set.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
            nodes = Set.copyOf(Objects.requireNonNull(nodes, "nodes"));
        }
    }
}
