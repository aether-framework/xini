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

package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.NodesArtifacts;
import de.splatgames.aether.xini.architecture.support.PackageGraphs;
import de.splatgames.aether.xini.architecture.support.PackageGraphs.PackageGraph;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.Pom;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.lang.module.ModuleDescriptor;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Enforces direct module grants, package encapsulation, framework grants and package graphs.
 *
 * <p>The scanner also verifies that every used XINI or framework artifact is declared directly in the source module's
 * POM with a scope that reaches the source set. Source files are parsed once and findings are deterministic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DependencyRulesTest {

    /**
     * Maven group of XINI reactor artifacts.
     */
    private static final String XINI_GROUP = "de.splatgames.aether.xini";

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Scans the real repository once for all component assertions.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("source references follow the direct XINI module grants")
    void moduleArrowsFollowTheMap() {
        assertThat(this.report.moduleArrows()).as("module-arrow violations").isEmpty();
    }

    @Test
    @DisplayName("modules do not reference another XINI module's internal packages")
    void xiniInternalsStayInsideTheirModule() {
        assertThat(this.report.foreignInternals()).as("foreign internal-package references").isEmpty();
    }

    @Test
    @DisplayName("source references follow the direct Aether Nodes artifact grants")
    void nodesArrowsFollowTheMap() {
        assertThat(this.report.nodesArrows()).as("framework-arrow violations").isEmpty();
    }

    @Test
    @DisplayName("no source references an internal Aether Nodes package")
    void frameworkInternalsStayHidden() {
        assertThat(this.report.frameworkInternals()).as("framework internal-package references").isEmpty();
    }

    @Test
    @DisplayName("runtime-library production sources use only java.base and JetBrains annotations")
    void runtimeLibrariesUseTheirAllowedJdkSurface() {
        assertThat(this.report.jdkSurface()).as("runtime-library JDK-surface violations").isEmpty();
    }

    @Test
    @DisplayName("production package references follow the direct package graphs")
    void packagesFollowTheirGraphs() {
        assertThat(this.report.packageGraph()).as("package-graph violations").isEmpty();
    }

    @Test
    @DisplayName("declared XINI and Aether Nodes dependencies follow direct grants")
    void pomsFollowTheModuleMap() {
        assertThat(this.report.declaredDependencies()).as("declared dependency violations").isEmpty();
    }

    @Test
    @DisplayName("every used XINI and Aether Nodes artifact is declared directly")
    void usedArtifactsAreDeclared() {
        assertThat(this.report.undeclaredDependencies()).as("undeclared dependency uses").isEmpty();
    }

    /**
     * Scans dependency rules over one repository with a single Java parser pass.
     *
     * @param repository repository to inspect
     * @return immutable component report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final MutableReport findings = new MutableReport();
        final Set<String> unknownModules = new LinkedHashSet<>();
        final Set<String> baseExports = javaBaseExports();
        final Map<UseKey, Use> uses = new LinkedHashMap<>();
        JavaSources.forEach(repository, (final var file) -> true, (final ParsedSource source) -> {
            final String module = source.file().module();
            if (ModuleMap.find(module) == null) {
                if (unknownModules.add(module)) {
                    findings.moduleArrows.add(module + "/pom.xml", 0,
                            "module " + module + " is not in the module map");
                }
                return;
            }
            final List<Reference> references = References.collect(source);
            checkReferences(source, references, findings, uses);
            if (source.file().set() == SourceSet.MAIN && ModuleMap.RUNTIME_LIBRARY.contains(module)) {
                checkJdkSurface(source, references, baseExports, findings.jdkSurface);
            }
            if (source.file().set() == SourceSet.MAIN) {
                checkPackageGraph(source, references, findings.packageGraph);
            }
        });
        checkPoms(repository, uses, findings.declaredDependencies, findings.undeclaredDependencies);
        return findings.freeze();
    }

    /**
     * Checks project and framework references for one source and records first cross-artifact uses.
     *
     * @param source parsed source
     * @param references collected references
     * @param findings mutable finding categories
     * @param uses first direct dependency uses
     */
    private static void checkReferences(@NotNull final ParsedSource source,
                                        @NotNull final List<Reference> references,
                                        @NotNull final MutableReport findings,
                                        @NotNull final Map<UseKey, Use> uses) {
        final String module = source.file().module();
        final SourceSet set = source.file().set();
        final String kind = set == SourceSet.MAIN ? "main" : "test";
        for (final Reference reference : references) {
            final String packageName = reference.packageName();
            final String owner = ModuleMap.ownerOf(packageName);
            if (owner != null) {
                if (!ModuleMap.grantedModules(module).contains(owner)) {
                    findings.moduleArrows.add(source, reference.tree(), module + " " + kind + " source references "
                            + packageName + " of " + owner + ", which the module table does not grant to " + module);
                }
                if (!module.equals(owner) && JavaNames.isInternal(packageName)) {
                    findings.foreignInternals.add(source, reference.tree(), module + " references internal package "
                            + packageName + " of " + owner);
                }
                if (!module.equals(owner)) {
                    rememberUse(source, reference, owner, XINI_GROUP, uses);
                }
            }
            final String artifact = NodesArtifacts.artifactOf(packageName);
            if (artifact != null) {
                if (!ModuleMap.grantedNodes(module, set).contains(artifact)) {
                    findings.nodesArrows.add(source, reference.tree(), module + " " + kind + " source references "
                            + packageName + " of " + artifact + ", which the module table does not grant to " + module);
                }
                if (JavaNames.isInternal(packageName)) {
                    findings.frameworkInternals.add(source, reference.tree(), module + " references internal package "
                            + packageName + " of " + artifact);
                }
                rememberUse(source, reference, artifact, NodesArtifacts.GROUP, uses);
            }
        }
    }

    /**
     * Records the first reference for one module, source set and used artifact.
     *
     * @param source parsed source containing the use
     * @param reference used package reference
     * @param artifact artifact providing the package
     * @param group Maven group of the artifact
     * @param uses insertion-ordered first-use map
     */
    private static void rememberUse(@NotNull final ParsedSource source, @NotNull final Reference reference,
                                    @NotNull final String artifact, @NotNull final String group,
                                    @NotNull final Map<UseKey, Use> uses) {
        final UseKey key = new UseKey(source.file().module(), source.file().set(), artifact);
        uses.putIfAbsent(key, new Use(group, reference.packageName(), source.file().relativePath(),
                source.line(reference.tree())));
    }

    /**
     * Checks the permitted JDK and third-party surface of a runtime-library production source.
     *
     * @param source parsed source
     * @param references collected references
     * @param baseExports unqualified exports of {@code java.base}
     * @param findings destination findings
     */
    private static void checkJdkSurface(@NotNull final ParsedSource source,
                                        @NotNull final List<Reference> references,
                                        @NotNull final Set<String> baseExports,
                                        @NotNull final Findings findings) {
        for (final Reference reference : references) {
            final String packageName = reference.packageName();
            if (ModuleMap.ownerOf(packageName) == null && NodesArtifacts.artifactOf(packageName) == null
                    && !baseExports.contains(packageName)
                    && !JavaNames.isWithin(packageName, "org.jetbrains.annotations")) {
                findings.add(source, reference.tree(), source.file().module() + " references " + packageName
                        + ", which is neither an exported package of java.base nor org.jetbrains.annotations");
            }
        }
    }

    /**
     * Checks one production source against its module's direct package graph.
     *
     * @param source parsed production source
     * @param references collected references
     * @param findings destination findings
     */
    private static void checkPackageGraph(@NotNull final ParsedSource source,
                                          @NotNull final List<Reference> references,
                                          @NotNull final Findings findings) {
        final String module = source.file().module();
        final PackageGraph graph = PackageGraphs.find(module);
        if (graph == null || !graph.edgesEnforced()) {
            return;
        }
        final String sourceNode = graph.nodeOf(source.packageName());
        if (sourceNode == null) {
            if (source.unit().getPackage() == null) {
                findings.add(source.file().relativePath(), 0,
                        "the unnamed package is not a package of the package map of " + module);
            } else {
                findings.add(source, source.unit().getPackage(),
                        source.packageName() + " is not a package of the package map of " + module);
            }
            return;
        }
        for (final Reference reference : references) {
            if (!module.equals(ModuleMap.ownerOf(reference.packageName()))) {
                continue;
            }
            final String targetNode = graph.nodeOf(reference.packageName());
            if (targetNode == null) {
                findings.add(source, reference.tree(), "references " + reference.packageName()
                        + ", which is not a package of the package map of " + module);
            } else if (!sourceNode.equals(targetNode) && !graph.allowedTargets(sourceNode).contains(targetNode)) {
                findings.add(source, reference.tree(), sourceNode + " may not depend on " + targetNode);
            }
        }
    }

    /**
     * Checks declared grants and compares remembered source uses with direct POM declarations.
     *
     * @param repository repository to inspect
     * @param uses first cross-artifact source uses
     * @param declaredFindings invalid declaration findings
     * @param undeclaredFindings missing declaration findings
     */
    private static void checkPoms(@NotNull final Repository repository,
                                  @NotNull final Map<UseKey, Use> uses,
                                  @NotNull final Findings declaredFindings,
                                  @NotNull final Findings undeclaredFindings) {
        final List<Pom.Dependency> managedDependencies = repository.rootPom().dependencies().stream()
                .filter((final Pom.Dependency dependency) -> dependency.section() == Pom.Section.DEPENDENCY_MANAGEMENT)
                .toList();
        for (final String module : repository.existingModules()) {
            if (ModuleMap.find(module) == null) {
                continue;
            }
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            final List<Pom.Dependency> dependencies = pom.dependencies().stream()
                    .filter((final Pom.Dependency dependency) -> dependency.section() == Pom.Section.DEPENDENCIES)
                    .toList();
            checkDeclarations(module, dependencies, managedDependencies, declaredFindings);
            for (final Map.Entry<UseKey, Use> entry : uses.entrySet()) {
                if (entry.getKey().module().equals(module)) {
                    checkUse(entry.getKey(), entry.getValue(), dependencies, managedDependencies, undeclaredFindings);
                }
            }
        }
    }

    /**
     * Checks one module's direct project and framework dependency declarations.
     *
     * @param module declaring module
     * @param dependencies direct and profile dependency declarations
     * @param managedDependencies root dependency-management declarations
     * @param findings destination findings
     */
    private static void checkDeclarations(@NotNull final String module,
                                          @NotNull final List<Pom.Dependency> dependencies,
                                          @NotNull final List<Pom.Dependency> managedDependencies,
                                          @NotNull final Findings findings) {
        for (final Pom.Dependency dependency : dependencies) {
            final String artifact = dependency.artifactId();
            final String scope = Pom.effectiveScope(dependency, managedDependencies);
            if (XINI_GROUP.equals(dependency.groupId())) {
                if (ModuleMap.find(artifact) == null) {
                    findings.add(module + "/pom.xml", 0,
                            module + " declares a dependency on unknown module " + artifact);
                } else if (!"jar".equals(dependency.type())) {
                    findings.add(module + "/pom.xml", 0, module + " declares " + artifact + " with type "
                            + dependency.type() + "; only the jar of a XINI module is a dependency");
                } else if (module.equals(artifact) || !ModuleMap.grantedModules(module).contains(artifact)) {
                    findings.add(module + "/pom.xml", 0, module + " declares a " + scope
                            + " dependency on " + artifact + ", which the module table does not grant to " + module);
                }
            } else if (NodesArtifacts.GROUP.equals(dependency.groupId())) {
                if (!NodesArtifacts.isPublished(artifact)) {
                    findings.add(module + "/pom.xml", 0, module + " declares a dependency on " + artifact
                            + ", which is not a published Aether Nodes artifact");
                } else if (!"jar".equals(dependency.type())) {
                    findings.add(module + "/pom.xml", 0, module + " declares " + artifact + " with type "
                            + dependency.type() + "; only the jar of an Aether Nodes artifact is a dependency");
                } else {
                    final SourceSet set = "test".equals(scope) ? SourceSet.TEST : SourceSet.MAIN;
                    if (!ModuleMap.grantedNodes(module, set).contains(artifact)) {
                        findings.add(module + "/pom.xml", 0, module + " declares a " + scope
                                + " dependency on " + artifact + ", which the module table does not grant to "
                                + module);
                    }
                }
            }
        }
    }

    /**
     * Checks whether a remembered source use has a declaration in a reaching scope.
     *
     * @param key module, source set and used artifact
     * @param use first source location and package
     * @param dependencies direct and profile dependency declarations
     * @param managedDependencies root dependency-management declarations
     * @param findings destination findings
     */
    private static void checkUse(@NotNull final UseKey key, @NotNull final Use use,
                                 @NotNull final List<Pom.Dependency> dependencies,
                                 @NotNull final List<Pom.Dependency> managedDependencies,
                                 @NotNull final Findings findings) {
        final List<Pom.Dependency> declarations = dependencies.stream()
                .filter((final Pom.Dependency dependency) -> use.group().equals(dependency.groupId()))
                .filter((final Pom.Dependency dependency) -> key.artifact().equals(dependency.artifactId()))
                .toList();
        final boolean reaches = key.set() == SourceSet.TEST
                ? !declarations.isEmpty()
                : declarations.stream().anyMatch((final Pom.Dependency dependency) -> {
                    final String scope = Pom.effectiveScope(dependency, managedDependencies);
                    return "compile".equals(scope) || "provided".equals(scope);
                });
        if (reaches) {
            return;
        }
        final String kind = key.set() == SourceSet.MAIN ? "main" : "test";
        final boolean testOnly = key.set() == SourceSet.MAIN && declarations.stream()
                .anyMatch((final Pom.Dependency dependency) -> "test".equals(Pom.effectiveScope(dependency,
                        managedDependencies)));
        findings.add(key.module() + "/pom.xml", 0, key.module() + " " + kind + " sources reference "
                + use.packageName() + " of " + key.artifact() + " (first at " + use.path() + ":" + use.line()
                + "), but the POM does not declare " + key.artifact() + (testOnly ? " outside test scope" : ""));
    }

    /**
     * Computes the unqualified exported package surface of {@code java.base}.
     *
     * @return immutable package set
     */
    @NotNull
    private static Set<String> javaBaseExports() {
        final Module base = ModuleLayer.boot().findModule("java.base")
                .orElseThrow(() -> new IllegalStateException("java.base is not in the boot layer"));
        return base.getDescriptor().exports().stream()
                .filter((final ModuleDescriptor.Exports export) -> !export.isQualified())
                .map(ModuleDescriptor.Exports::source)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Holds mutable finding categories during one scan.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableReport {
        /**
         * Module arrow findings.
         */
        private final Findings moduleArrows = Findings.create();

        /**
         * Foreign XINI internal findings.
         */
        private final Findings foreignInternals = Findings.create();

        /**
         * Framework arrow findings.
         */
        private final Findings nodesArrows = Findings.create();

        /**
         * Framework internal findings.
         */
        private final Findings frameworkInternals = Findings.create();

        /**
         * JDK surface findings.
         */
        private final Findings jdkSurface = Findings.create();

        /**
         * Package graph findings.
         */
        private final Findings packageGraph = Findings.create();

        /**
         * Invalid dependency declaration findings.
         */
        private final Findings declaredDependencies = Findings.create();

        /**
         * Missing direct dependency declaration findings.
         */
        private final Findings undeclaredDependencies = Findings.create();

        /**
         * Freezes all categories into one immutable report.
         *
         * @return immutable report
         */
        @NotNull
        private Report freeze() {
            return new Report(this.moduleArrows.list(), this.foreignInternals.list(), this.nodesArrows.list(),
                    this.frameworkInternals.list(), this.jdkSurface.list(), this.packageGraph.list(),
                    this.declaredDependencies.list(), this.undeclaredDependencies.list());
        }
    }

    /**
     * Keys one first-use record by source module, source set and used artifact.
     *
     * @param module source module
     * @param set source set
     * @param artifact used artifact
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UseKey(@NotNull String module, @NotNull SourceSet set, @NotNull String artifact) {
    }

    /**
     * Retains the first package and source location that requires one dependency.
     *
     * @param group Maven group of the used artifact
     * @param packageName referenced package
     * @param path repository-relative source path
     * @param line one-based source line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Use(@NotNull String group, @NotNull String packageName, @NotNull String path, long line) {
    }

    /**
     * Groups independently asserted dependency-rule findings.
     *
     * @param moduleArrows forbidden cross-module references
     * @param foreignInternals references to another XINI module's internal package
     * @param nodesArrows forbidden framework artifact references
     * @param frameworkInternals references to framework internal packages
     * @param jdkSurface references outside a runtime library's permitted JDK surface
     * @param packageGraph forbidden direct package edges or unmapped package references
     * @param declaredDependencies forbidden direct dependency declarations
     * @param undeclaredDependencies used artifacts without reaching direct declarations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> moduleArrows, @NotNull List<String> foreignInternals,
                  @NotNull List<String> nodesArrows, @NotNull List<String> frameworkInternals,
                  @NotNull List<String> jdkSurface, @NotNull List<String> packageGraph,
                  @NotNull List<String> declaredDependencies, @NotNull List<String> undeclaredDependencies) {

        /**
         * Returns an empty initialization value for the test lifecycle field.
         *
         * @return empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }

    /**
     * Verifies representative violations against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("rejects a dependency inherited only through another granted module")
        void rejectsTransitiveModuleReference() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/R.java", """
                            package de.splatgames.aether.xini.runtime;
                            import de.splatgames.aether.xini.syntax.view.FileView;
                            final class R { FileView view; }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/R.java:2: xini-runtime main source "
                            + "references de.splatgames.aether.xini.syntax.view of xini-syntax, which the module table "
                            + "does not grant to xini-runtime");
        }

        @Test
        @DisplayName("framework package roots and internal packages are classified independently")
        void checksFrameworkRules() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.query.X;
                            import de.splatgames.aether.nodes.preprocess.internal.State;
                            final class M { X query; State state; }
                            """)
                    .build();

            final Report result = scan(repository);
            assertThat(result.nodesArrows()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:2: xini-model main source "
                            + "references "
                            + "de.splatgames.aether.nodes.query of aether-nodes-query, which the module table does not "
                            + "grant to xini-model");
            assertThat(result.frameworkInternals()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:3: xini-model references internal "
                            + "package de.splatgames.aether.nodes.preprocess.internal of aether-nodes-preprocess");
        }

        @Test
        @DisplayName("ungranted framework internals report both the grant and internal violations")
        void reportsUngrantedFrameworkInternalsTwice() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/S.java", """
                            package de.splatgames.aether.xini.syntax;
                            import de.splatgames.aether.nodes.runtime.internal.State;
                            final class S { State state; }
                            """)
                    .build();

            final Report result = scan(repository);
            assertThat(result.nodesArrows()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/S.java:2: xini-syntax main "
                            + "source references de.splatgames.aether.nodes.runtime.internal of aether-nodes-runtime, "
                            + "which the module table does not grant to xini-syntax");
            assertThat(result.frameworkInternals()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/S.java:2: xini-syntax references "
                            + "internal package de.splatgames.aether.nodes.runtime.internal of aether-nodes-runtime");
        }

        @Test
        @DisplayName("package graph and JDK surface violations are reported separately")
        void checksPackageAndJdkRules() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/L.java", """
                            package de.splatgames.aether.xini.syntax.lex;
                            import de.splatgames.aether.xini.syntax.parse.Parser;
                            import java.awt.Point;
                            final class L { Parser parser; Point point; }
                            """)
                    .build();

            final Report result = scan(repository);
            assertThat(result.packageGraph()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/L.java:2: "
                            + "de.splatgames.aether.xini.syntax.lex may not depend on "
                            + "de.splatgames.aether.xini.syntax.parse");
            assertThat(result.jdkSurface()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/lex/L.java:3: xini-syntax references "
                            + "java.awt, which is neither an exported package of java.base nor "
                            + "org.jetbrains.annotations");
        }

        @Test
        @DisplayName("main uses require a direct declaration outside test scope")
        void checksDeclarationAndUseScopes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store", """
                            <dependencies><dependency><groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-json</artifactId><scope>test</scope>
                            </dependency></dependencies>
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/S.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.nodes.json.JsonWriter;
                            final class S { JsonWriter writer; }
                            """)
                    .build();

            assertThat(scan(repository).undeclaredDependencies()).containsExactly(
                    "xini-store/pom.xml: xini-store main sources reference de.splatgames.aether.nodes.json of "
                            + "aether-nodes-json (first at "
                            + "xini-store/src/main/java/de/splatgames/aether/xini/store/S.java:2), but the POM does "
                            + "not "
                            + "declare aether-nodes-json outside test scope");
        }

        @Test
        @DisplayName("direct module references pass while fully qualified transitive references fail")
        void checksModuleOwnershipAndUnknownModules() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.syntax.Syntax;
                            import de.splatgames.aether.xini.model.internal.Own;
                            final class M { Syntax syntax; Own own; }
                            """)
                    .module("xini-format")
                    .file("xini-format/src/main/java/de/splatgames/aether/xini/format/F.java", """
                            package de.splatgames.aether.xini.format;
                            final class F { de.splatgames.aether.xini.model.path.XiniPath path; }
                            """)
                    .module("xini-foo")
                    .file("xini-foo/src/main/java/de/splatgames/aether/xini/foo/A.java", """
                            package de.splatgames.aether.xini.foo;
                            final class A { }
                            """)
                    .file("xini-foo/src/main/java/de/splatgames/aether/xini/foo/B.java", """
                            package de.splatgames.aether.xini.foo;
                            final class B { }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "xini-foo/pom.xml: module xini-foo is not in the module map",
                    "xini-format/src/main/java/de/splatgames/aether/xini/format/F.java:2: xini-format main source "
                            + "references de.splatgames.aether.xini.model.path of xini-model, which the module table "
                            + "does not grant to xini-format");
        }

        @Test
        @DisplayName("foreign internal packages are rejected while a module's own internals pass")
        void checksForeignInternals() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-lsp")
                    .file("xini-lsp/src/main/java/de/splatgames/aether/xini/lsp/L.java", """
                            package de.splatgames.aether.xini.lsp;
                            import de.splatgames.aether.xini.syntax.internal.Chars;
                            import de.splatgames.aether.xini.lsp.internal.Own;
                            final class L { Chars chars; Own own; }
                            """)
                    .build();

            assertThat(scan(repository).foreignInternals()).containsExactly(
                    "xini-lsp/src/main/java/de/splatgames/aether/xini/lsp/L.java:2: xini-lsp references internal "
                            + "package de.splatgames.aether.xini.syntax.internal of xini-syntax");
        }

        @Test
        @DisplayName("framework grants use longest package roots and distinguish source sets")
        void checksFrameworkGrantClassification() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-cli")
                    .file("xini-cli/src/main/java/de/splatgames/aether/xini/cli/C.java", """
                            package de.splatgames.aether.xini.cli;
                            import de.splatgames.aether.nodes.process.exec.Command;
                            final class C { Command command; }
                            """)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            import de.splatgames.aether.nodes.ide.format.Format;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class M { QueryDef query; Format format; Snapshots snapshots; }
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/MT.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class MT { Snapshots snapshots; }
                            """)
                    .build();

            assertThat(scan(repository).nodesArrows()).containsExactly(
                    "xini-cli/src/main/java/de/splatgames/aether/xini/cli/C.java:2: xini-cli main source references "
                            + "de.splatgames.aether.nodes.process.exec of aether-nodes-process, which the module table "
                            + "does not grant to xini-cli",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:3: xini-model main source "
                            + "references de.splatgames.aether.nodes.ide.format of aether-nodes-ide, which the module "
                            + "table does not grant to xini-model",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:4: xini-model main source "
                            + "references de.splatgames.aether.nodes.testkit of aether-nodes-testkit, which the module "
                            + "table does not grant to xini-model");
        }

        @Test
        @DisplayName("framework internals are rejected in tests of unpublished modules")
        void checksFrameworkInternalsInUnpublishedTests() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-conformance")
                    .file("xini-conformance/src/test/java/de/splatgames/aether/xini/conformance/C.java", """
                            package de.splatgames.aether.xini.conformance;
                            import de.splatgames.aether.nodes.syntax.green.internal.Green;
                            import de.splatgames.aether.nodes.jvm.define.internal.anchor.Anchor;
                            final class C { Green green; Anchor anchor; }
                            """)
                    .build();

            assertThat(scan(repository).frameworkInternals()).containsExactly(
                    "xini-conformance/src/test/java/de/splatgames/aether/xini/conformance/C.java:2: "
                            + "xini-conformance references internal package "
                            + "de.splatgames.aether.nodes.syntax.green.internal of aether-nodes-core",
                    "xini-conformance/src/test/java/de/splatgames/aether/xini/conformance/C.java:3: "
                            + "xini-conformance references internal package "
                            + "de.splatgames.aether.nodes.jvm.define.internal.anchor of aether-nodes-jvm");
        }

        @Test
        @DisplayName("JDK surface exemptions include java.base, framework, annotations, tests and tools")
        void acceptsPermittedJdkSurfaces() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/S.java", """
                            package de.splatgames.aether.xini.syntax;
                            import java.time.Duration;
                            import java.io.IOException;
                            import de.splatgames.aether.nodes.source.SourceText;
                            import org.jetbrains.annotations.NotNull;
                            final class S {
                                Duration duration; IOException failure; SourceText text; @NotNull String textValue;
                            }
                            """)
                    .file("xini-syntax/src/test/java/de/splatgames/aether/xini/syntax/ST.java", """
                            package de.splatgames.aether.xini.syntax;
                            import javax.tools.ToolProvider;
                            final class ST { Object compiler = ToolProvider.getSystemJavaCompiler(); }
                            """)
                    .module("xini-cli")
                    .file("xini-cli/src/main/java/de/splatgames/aether/xini/cli/C.java", """
                            package de.splatgames.aether.xini.cli;
                            import java.awt.Point;
                            final class C { Point point; }
                            """)
                    .build();

            assertThat(scan(repository).jdkSurface()).isEmpty();
        }

        @Test
        @DisplayName("package graphs enforce root, facade and source-set boundaries")
        void checksPackageGraphBoundaries() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java", """
                            package de.splatgames.aether.xini.runtime.eval;
                            import de.splatgames.aether.xini.runtime.compile.State;
                            final class E { State state; }
                            """)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/foo/U.java", """
                            package de.splatgames.aether.xini.syntax.foo;
                            final class U { }
                            """)
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/view/script/V.java", """
                            package de.splatgames.aether.xini.syntax.view.script;
                            import de.splatgames.aether.xini.syntax.lex.XiniLexer;
                            final class V { XiniLexer lexer; }
                            """)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/bind/B.java", """
                            package de.splatgames.aether.xini.bind;
                            import de.splatgames.aether.xini.schema.Schema;
                            final class B { Schema schema; }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/internal/I.java", """
                            package de.splatgames.aether.xini.internal;
                            import de.splatgames.aether.xini.Xini;
                            final class I { Xini xini; }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/diagnostic/D.java", """
                            package de.splatgames.aether.xini.diagnostic;
                            import de.splatgames.aether.xini.internal.I;
                            final class D { I internal; }
                            """)
                    .build();

            assertThat(scan(repository).packageGraph()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java:2: "
                            + "de.splatgames.aether.xini.runtime.eval may not depend on "
                            + "de.splatgames.aether.xini.runtime.compile",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/foo/U.java:1: "
                            + "de.splatgames.aether.xini.syntax.foo is not a package of the package map of "
                            + "xini-syntax",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/view/script/V.java:2: "
                            + "de.splatgames.aether.xini.syntax.view.script may not depend on "
                            + "de.splatgames.aether.xini.syntax.lex",
                    "xini/src/main/java/de/splatgames/aether/xini/bind/B.java:2: "
                            + "de.splatgames.aether.xini.bind may not depend on de.splatgames.aether.xini.schema",
                    "xini/src/main/java/de/splatgames/aether/xini/diagnostic/D.java:2: "
                            + "de.splatgames.aether.xini.diagnostic may not depend on "
                            + "de.splatgames.aether.xini.internal",
                    "xini/src/main/java/de/splatgames/aether/xini/internal/I.java:2: "
                            + "de.splatgames.aether.xini.internal may not depend on de.splatgames.aether.xini");
        }

        @Test
        @DisplayName("same-node, permitted reverse, tooling and test package references pass")
        void acceptsPermittedPackageReferences() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/parse/P.java", """
                            package de.splatgames.aether.xini.syntax.parse;
                            import de.splatgames.aether.xini.syntax.lex.Lexer;
                            final class P { Lexer lexer; }
                            """)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/load/L.java", """
                            package de.splatgames.aether.xini.model.load;
                            import de.splatgames.aether.xini.model.load.internal.Helper;
                            final class L { Helper helper; }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/load/internal/Helper.java", """
                            package de.splatgames.aether.xini.model.load.internal;
                            import de.splatgames.aether.xini.model.load.L;
                            final class Helper { L loader; }
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/value/V.java", """
                            package de.splatgames.aether.xini.model.value;
                            import de.splatgames.aether.xini.model.load.Loader;
                            final class V { Loader loader; }
                            """)
                    .module("xini-cli")
                    .file("xini-cli/src/main/java/de/splatgames/aether/xini/cli/C.java", """
                            package de.splatgames.aether.xini.cli;
                            import de.splatgames.aether.xini.cli.internal.Helper;
                            final class C { Helper helper; }
                            """)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/X.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.xini.bind.Binder;
                            final class X { Binder binder; }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/bind/B.java", """
                            package de.splatgames.aether.xini.bind;
                            import de.splatgames.aether.xini.Xini;
                            final class B { Xini xini; }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/schema/S.java", """
                            package de.splatgames.aether.xini.schema;
                            import de.splatgames.aether.xini.bind.Binder;
                            final class S { Binder binder; }
                            """)
                    .build();

            assertThat(scan(repository).packageGraph()).isEmpty();
        }

        @Test
        @DisplayName("dependency declarations are checked as direct grants and published jars")
        void checksDeclaredDependencies() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-format", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini-model</artifactId>
                            </dependency><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini-unknown</artifactId>
                            </dependency></dependencies>
                            """)
                    .module("xini-runtime", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini-syntax</artifactId>
                            </dependency><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini-model</artifactId>
                            <type>test-jar</type></dependency></dependencies>
                            """)
                    .module("xini-cli", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-process</artifactId>
                            </dependency></dependencies>
                            """)
                    .module("xini-store", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-examples</artifactId>
                            </dependency></dependencies>
                            """)
                    .module("xini-syntax", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-core</artifactId>
                            <type>test-jar</type></dependency></dependencies>
                            """)
                    .module("xini-lsp", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini-lsp</artifactId>
                            </dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).containsExactly(
                    "xini-cli/pom.xml: xini-cli declares a compile dependency on aether-nodes-process, which the "
                            + "module table does not grant to xini-cli",
                    "xini-format/pom.xml: xini-format declares a compile dependency on xini-model, which the module "
                            + "table does not grant to xini-format",
                    "xini-format/pom.xml: xini-format declares a dependency on unknown module xini-unknown",
                    "xini-lsp/pom.xml: xini-lsp declares a compile dependency on xini-lsp, which the module table "
                            + "does not grant to xini-lsp",
                    "xini-runtime/pom.xml: xini-runtime declares a compile dependency on xini-syntax, which the "
                            + "module table does not grant to xini-runtime",
                    "xini-runtime/pom.xml: xini-runtime declares xini-model with type test-jar; only the jar of a "
                            + "XINI module is a dependency",
                    "xini-store/pom.xml: xini-store declares a dependency on aether-nodes-examples, which is not a "
                            + "published Aether Nodes artifact",
                    "xini-syntax/pom.xml: xini-syntax declares aether-nodes-core with type test-jar; only the jar of "
                            + "an Aether Nodes artifact is a dependency");
        }

        @Test
        @DisplayName("a scope inherited from parent dependency management reaches only its effective source set")
        void resolvesScopeFromParentDependencyManagement() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .rootPomExtra("""
                            <dependencyManagement><dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-testkit</artifactId>
                            <scope>test</scope></dependency></dependencies></dependencyManagement>
                            """)
                    .module("xini-model", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-testkit</artifactId>
                            </dependency></dependencies>
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class M { Snapshots snapshots; }
                            """)
                    .build();

            final Report result = scan(repository);
            assertThat(result.declaredDependencies()).isEmpty();
            assertThat(result.undeclaredDependencies()).containsExactly(
                    "xini-model/pom.xml: xini-model main sources reference de.splatgames.aether.nodes.testkit of "
                            + "aether-nodes-testkit (first at "
                            + "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:2), but the POM does "
                            + "not declare aether-nodes-testkit outside test scope");
        }

        @Test
        @DisplayName("testkit declarations and dependency-management entries use their distinct rules")
        void checksSpecialDeclarationScopes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-testkit</artifactId>
                            </dependency></dependencies>
                            """)
                    .module("xini-syntax", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-testkit</artifactId>
                            <scope>test</scope></dependency></dependencies>
                            """)
                    .module("xini-store", """
                            <dependencyManagement><dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-process</artifactId>
                            </dependency></dependencies></dependencyManagement>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).containsExactly(
                    "xini-model/pom.xml: xini-model declares a compile dependency on aether-nodes-testkit, which the "
                            + "module table does not grant to xini-model");
        }

        @Test
        @DisplayName("missing declarations are reported once at the first sorted source use")
        void checksMissingDeclarationsAndFirstUse() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.syntax.Syntax;
                            final class A { Syntax syntax; }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Z.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.syntax.Syntax;
                            final class Z { Syntax syntax; }
                            """)
                    .module("xini-script")
                    .file("xini-script/src/test/java/de/splatgames/aether/xini/script/T.java", """
                            package de.splatgames.aether.xini.script;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class T { Snapshots snapshots; }
                            """)
                    .build();

            assertThat(scan(repository).undeclaredDependencies()).containsExactly(
                    "xini-model/pom.xml: xini-model main sources reference de.splatgames.aether.xini.syntax of "
                            + "xini-syntax (first at "
                            + "xini-model/src/main/java/de/splatgames/aether/xini/model/A.java:2), but the POM does "
                            + "not declare xini-syntax",
                    "xini-script/pom.xml: xini-script test sources reference de.splatgames.aether.nodes.testkit of "
                            + "aether-nodes-testkit (first at "
                            + "xini-script/src/test/java/de/splatgames/aether/xini/script/T.java:2), but the POM does "
                            + "not declare aether-nodes-testkit");
        }

        @Test
        @DisplayName("declared compile and test uses reach their matching source sets")
        void acceptsReachingDeclarations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-json</artifactId>
                            </dependency></dependencies>
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/S.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.nodes.json.JsonWriter;
                            final class S { JsonWriter writer; }
                            """)
                    .module("xini-model", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-testkit</artifactId>
                            <scope>test</scope></dependency></dependencies>
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/T.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class T { Snapshots snapshots; }
                            """)
                    .build();

            assertThat(scan(repository).undeclaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("package graph reports unmapped targets and the unnamed source package")
        void reportsUnmappedPackageGraphEndpoints() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/parse/P.java", """
                            package de.splatgames.aether.xini.syntax.parse;
                            import de.splatgames.aether.xini.syntax.foo.T;
                            final class P { T value; }
                            """)
                    .file("xini-syntax/src/main/java/NoPackage.java", """
                            final class NoPackage { }
                            """)
                    .build();

            assertThat(scan(repository).packageGraph()).containsExactly(
                    "xini-syntax/src/main/java/NoPackage.java: the unnamed package is not a package of the package map "
                            + "of xini-syntax",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/parse/P.java:2: "
                            + "references de.splatgames.aether.xini.syntax.foo, which is not a package of the "
                            + "package map of xini-syntax");
        }

        @Test
        @DisplayName("longest framework grants and provided main declarations reach their sources")
        void acceptsLongestFrameworkGrantsAndProvidedDeclarations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-lsp", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-ide</artifactId>
                            <scope>provided</scope></dependency></dependencies>
                            """)
                    .file("xini-lsp/src/main/java/de/splatgames/aether/xini/lsp/L.java", """
                            package de.splatgames.aether.xini.lsp;
                            import de.splatgames.aether.nodes.ide.format.Formatter;
                            final class L { Formatter formatter; }
                            """)
                    .module("xini-model", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-preprocess</artifactId><scope>provided</scope>
                            </dependency></dependencies>
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.preprocess.ide.Document;
                            final class M { Document document; }
                            """)
                    .build();

            final Report report = scan(repository);
            assertThat(report.nodesArrows()).isEmpty();
            assertThat(report.undeclaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("runtime declarations do not reach production sources")
        void rejectsRuntimeScopedMainDeclarations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId><artifactId>aether-nodes-json</artifactId>
                            <scope>runtime</scope></dependency></dependencies>
                            """)
                    .file("xini-store/src/main/java/de/splatgames/aether/xini/store/S.java", """
                            package de.splatgames.aether.xini.store;
                            import de.splatgames.aether.nodes.json.JsonWriter;
                            final class S { JsonWriter writer; }
                            """)
                    .build();

            assertThat(scan(repository).undeclaredDependencies()).containsExactly(
                    "xini-store/pom.xml: xini-store main sources reference de.splatgames.aether.nodes.json of "
                            + "aether-nodes-json (first at "
                            + "xini-store/src/main/java/de/splatgames/aether/xini/store/S.java:2), but the POM does "
                            + "not declare aether-nodes-json");
        }

        @Test
        @DisplayName("profile declarations satisfy direct dependency declarations")
        void acceptsProfileDeclarationsForSourceUses() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model", """
                            <profiles><profile><dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-preprocess</artifactId>
                            </dependency></dependencies></profile></profiles>
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.preprocess.P;
                            final class M { P value; }
                            """)
                    .build();

            assertThat(scan(repository).undeclaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("test declarations of granted production artifacts reach test sources")
        void acceptsGrantedProductionArtifactsInTestScope() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-preprocess</artifactId><scope>test</scope>
                            </dependency></dependencies>
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/T.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.preprocess.P;
                            final class T { P value; }
                            """)
                    .build();

            final Report report = scan(repository);
            assertThat(report.declaredDependencies()).isEmpty();
            assertThat(report.undeclaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("null repositories are rejected")
        void rejectsNull() {
            assertThatThrownBy(() -> scan(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
        }
    }
}
