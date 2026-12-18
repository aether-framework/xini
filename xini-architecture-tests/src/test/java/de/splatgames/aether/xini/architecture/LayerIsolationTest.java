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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.Pom;
import de.splatgames.aether.xini.architecture.support.Pom.Dependency;
import de.splatgames.aether.xini.architecture.support.Pom.Section;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Keeps the five layer modules independent from the facade and its exception hierarchy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LayerIsolationTest {

    /**
     * Layer modules in architectural order.
     */
    private static final List<String> LAYERS = List.of(
            "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store");

    /**
     * Naming convention reserved for configuration API exceptions.
     */
    private static final Pattern EXCEPTION_NAME = Pattern.compile("Xini[A-Za-z0-9]*Exception");

    /**
     * Report for the real repository.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Scans the real repository once.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("no layer module has the facade on its class path")
    void layersBuildWithoutTheFacade() {
        assertThat(this.report.classPath()).as("facade class-path reachability").isEmpty();
    }

    @Test
    @DisplayName("no layer module references a package of the facade")
    void layersReferenceNoFacadePackage() {
        assertThat(this.report.references()).as("facade package references").isEmpty();
    }

    @Test
    @DisplayName("no layer module declares or names an exception of the configuration API")
    void layersHaveNoConfigurationException() {
        assertThat(this.report.exceptions()).as("configuration API exceptions in layers").isEmpty();
    }

    /**
     * Scans dependency paths and sources of every existing layer.
     *
     * @param repository repository to inspect
     * @return immutable isolation report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings classPath = Findings.create();
        final Findings references = Findings.create();
        final Findings exceptions = Findings.create();
        for (final String layer : LAYERS) {
            if (repository.existingModules().contains(layer)) {
                checkReachability(repository, layer, classPath);
            }
        }
        JavaSources.forEach(repository, file -> LAYERS.contains(file.module()), source -> {
            checkReferences(source, references);
            if (source.file().set() == SourceSet.MAIN) {
                checkExceptions(source, exceptions);
            }
        });
        return new Report(classPath.list(), references.list(), exceptions.list());
    }

    /**
     * Finds the first breadth-first dependency path from a layer to the facade.
     *
     * @param repository repository to inspect
     * @param layer starting layer
     * @param findings destination findings
     */
    private static void checkReachability(@NotNull final Repository repository, @NotNull final String layer,
                                          @NotNull final Findings findings) {
        final List<Dependency> managedDependencies = Pom.read(repository.root().resolve("pom.xml"))
                .dependencies().stream()
                .filter((final Dependency dependency) -> dependency.section() == Section.DEPENDENCY_MANAGEMENT)
                .toList();
        final Deque<PathStep> pending = new ArrayDeque<>();
        pending.addLast(new PathStep(layer, List.of(layer), true));
        final Set<String> visited = new LinkedHashSet<>();
        while (!pending.isEmpty()) {
            final PathStep step = pending.removeFirst();
            if (!visited.add(step.module())) {
                continue;
            }
            if (ModuleMap.FACADE.equals(step.module())) {
                findings.add(layer + "/pom.xml", 0, layer + " reaches the facade through "
                        + String.join(" -> ", step.path()) + "; a layer module builds and tests without it");
                return;
            }
            final Path pomPath = repository.moduleDirectory(step.module()).resolve("pom.xml");
            if (!Files.isRegularFile(pomPath)) {
                continue;
            }
            for (final Dependency dependency : Pom.read(pomPath).dependencies()) {
                if (dependency.section() != Section.DEPENDENCIES
                        || !"de.splatgames.aether.xini".equals(dependency.groupId())
                        || !followScope(step.first(), Pom.effectiveScope(dependency, managedDependencies))) {
                    continue;
                }
                final List<String> path = new ArrayList<>(step.path());
                path.add(dependency.artifactId());
                pending.addLast(new PathStep(dependency.artifactId(), List.copyOf(path), false));
            }
        }
    }

    /**
     * Applies Maven's non-transitive test-scope rule after the first hop.
     *
     * @param first whether the dependency belongs to the starting layer
     * @param scope dependency scope
     * @return whether the dependency contributes to the layer class path
     */
    private static boolean followScope(final boolean first, @NotNull final String scope) {
        return first || "compile".equals(scope) || "runtime".equals(scope);
    }

    /**
     * Reports references from a layer source to a facade-owned package.
     *
     * @param source parsed layer source
     * @param findings destination findings
     */
    private static void checkReferences(@NotNull final ParsedSource source, @NotNull final Findings findings) {
        for (final Reference reference : References.collect(source)) {
            if (ModuleMap.FACADE.equals(ModuleMap.ownerOf(reference.packageName()))) {
                final String set = source.file().set() == SourceSet.MAIN ? "main" : "test";
                findings.add(source, reference.tree(), source.file().module() + " " + set
                        + " source references " + reference.packageName() + " of the facade");
            }
        }
    }

    /**
     * Reports declarations and code names reserved for facade exceptions.
     *
     * @param source parsed layer production source
     * @param findings destination findings
     */
    private static void checkExceptions(@NotNull final ParsedSource source, @NotNull final Findings findings) {
        new TreePathScanner<Void, Void>() {
            /*
             * Checks a class declaration name.
             *
             * @param node class declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                final String name = node.getSimpleName().toString();
                if (EXCEPTION_NAME.matcher(name).matches()) {
                    findings.add(source, node, source.file().module() + " declares " + name
                            + "; the exceptions of the configuration API belong to the facade");
                }
                return super.visitClass(node, null);
            }

            /*
             * Checks a simple code name outside imports.
             *
             * @param node identifier tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitIdentifier(@NotNull final IdentifierTree node, @Nullable final Void unused) {
                addName(node.getName().toString(), node);
                return super.visitIdentifier(node, null);
            }

            /*
             * Checks a selected code name outside imports.
             *
             * @param node member-select tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMemberSelect(@NotNull final MemberSelectTree node, @Nullable final Void unused) {
                addName(node.getIdentifier().toString(), node);
                return super.visitMemberSelect(node, null);
            }

            /*
             * Adds a finding for one matching name outside an import.
             *
             * @param name simple name
             * @param tree source location
             */
            private void addName(@NotNull final String name, @NotNull final com.sun.source.tree.Tree tree) {
                if (EXCEPTION_NAME.matcher(name).matches() && !this.insideImport()) {
                    findings.add(source, tree, source.file().module() + " names " + name
                            + "; a layer module returns results and throws no exception of the configuration API");
                }
            }

            /*
             * Reports whether the current path lies below an import declaration.
             *
             * @return {@code true} inside an import
             */
            private boolean insideImport() {
                TreePath current = this.getCurrentPath();
                while (current != null) {
                    if (current.getLeaf() instanceof ImportTree) {
                        return true;
                    }
                    current = current.getParentPath();
                }
                return false;
            }
        }.scan(source.unit(), null);
    }

    /**
     * Stores one breadth-first dependency work item.
     *
     * @param module current module
     * @param path path from the starting layer
     * @param first whether this is the starting module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PathStep(@NotNull String module, @NotNull List<String> path, boolean first) {
    }

    /**
     * Groups the three layer-isolation finding categories.
     *
     * @param classPath facade reachability findings
     * @param references facade package references
     * @param exceptions facade exception names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> classPath, @NotNull List<String> references,
                  @NotNull List<String> exceptions) {

        /**
         * Returns an empty report for field initialization.
         *
         * @return immutable empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of());
        }
    }

    /**
     * Verifies dependency and source checks on synthetic repositories.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned synthetic repository directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("a direct facade dependency in any scope is rejected")
        void rejectsDirectFacadeDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store", dependencies(dependency("xini", "test")))
                    .module("xini")
                    .build();

            assertThat(scan(repository).classPath()).containsExactly(
                    "xini-store/pom.xml: xini-store reaches the facade through xini-store -> xini; "
                            + "a layer module builds and tests without it");
        }

        @Test
        @DisplayName("a transitive compile dependency reaches the facade through declaration order")
        void rejectsTransitiveFacadeDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime", dependencies(dependency("xini-isolation", "test")))
                    .module("xini-isolation", dependencies(dependency("xini", "compile")))
                    .module("xini")
                    .build();

            assertThat(scan(repository).classPath()).containsExactly(
                    "xini-runtime/pom.xml: xini-runtime reaches the facade through xini-runtime -> "
                            + "xini-isolation -> xini; a layer module builds and tests without it");
        }

        @Test
        @DisplayName("test scope is not passed through a dependency")
        void doesNotPassTestScopeTransitively() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-store", dependencies(dependency("xini-model", "compile")))
                    .module("xini-model", dependencies(dependency("xini", "test")))
                    .module("xini")
                    .build();

            assertThat(scan(repository).classPath()).containsExactly(
                    "xini-model/pom.xml: xini-model reaches the facade through xini-model -> xini; "
                            + "a layer module builds and tests without it");
        }

        @Test
        @DisplayName("a managed transitive test scope does not reach the facade")
        void doesNotPassManagedTestScopeTransitively() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .rootPomExtra("""
                            <dependencyManagement><dependencies><dependency>
                            <groupId>de.splatgames.aether.xini</groupId><artifactId>xini</artifactId>
                            <scope>test</scope></dependency></dependencies></dependencyManagement>
                            """)
                    .module("xini-store", dependencies(dependency("xini-format", "compile")))
                    .module("xini-format", dependencies(dependencyWithoutScope("xini")))
                    .module("xini")
                    .build();

            assertThat(scan(repository).classPath()).isEmpty();
        }

        @Test
        @DisplayName("main and test references to facade packages are rejected")
        void rejectsFacadeReferences() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.XiniConfig;
                            public class M { XiniConfig c; }
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/T.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.bind.XiniMapper;
                            public class T { XiniMapper m; }
                            """)
                    .build();

            assertThat(scan(repository).references()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:2: xini-model main source "
                            + "references de.splatgames.aether.xini of the facade",
                    "xini-model/src/test/java/de/splatgames/aether/xini/model/T.java:2: xini-model test source "
                            + "references de.splatgames.aether.xini.bind of the facade");
        }

        @Test
        @DisplayName("layer production sources neither declare nor name facade exceptions")
        void rejectsConfigurationExceptions() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/XiniLoadException.java", """
                            package de.splatgames.aether.xini.model;
                            public class XiniLoadException extends RuntimeException { }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Use.java", """
                            package de.splatgames.aether.xini.model;
                            public class Use { void f() { throw new XiniException(); } }
                            """)
                    .build();

            assertThat(scan(repository).exceptions()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Use.java:2: xini-model names "
                            + "XiniException; a layer module returns results and throws no exception of the "
                            + "configuration API",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/XiniLoadException.java:2: xini-model "
                            + "declares XiniLoadException; the exceptions of the configuration API belong to the "
                            + "facade");
        }

        @Test
        @DisplayName("exception-like names outside the exact API pattern and test sources are accepted")
        void acceptsNonApiExceptionNamesAndTestSources() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .module("xini")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Names.java", """
                            package de.splatgames.aether.xini.model;
                            public class XiniExceptions {
                                IllegalStateException state;
                                void f() { int xiniException = 0; }
                            }
                            """)
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/XiniTestException.java", """
                            package de.splatgames.aether.xini.model;
                            public class XiniTestException { }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/XiniFacadeException.java", """
                            package de.splatgames.aether.xini;
                            public class XiniFacadeException { }
                            """)
                    .build();

            assertThat(scan(repository).exceptions()).isEmpty();
        }

        @Test
        @DisplayName("a catch clause naming a configuration exception reports its type once")
        void reportsConfigurationExceptionInCatchClauseOnce() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/M.java", """
                            package de.splatgames.aether.xini.model;
                            public class M { void f() { try { } catch (final x.y.XiniFooException error) { } } }
                            """)
                    .build();

            assertThat(scan(repository).exceptions()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/M.java:2: xini-model names "
                            + "XiniFooException; a layer module returns results and throws no exception of the "
                            + "configuration API");
        }

        @Test
        @DisplayName("dependency cycles terminate without a finding")
        void acceptsDependencyCycleWithoutFacade() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model", dependencies(dependency("xini-store", "compile")))
                    .module("xini-store", dependencies(dependency("xini-model", "compile")))
                    .build();

            assertThat(scan(repository).classPath()).isEmpty();
        }

        @Test
        @DisplayName("the repository is required")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> scan(null)).isInstanceOf(NullPointerException.class).hasMessage("repository");
        }

        /**
         * Wraps direct dependency XML.
         *
         * @param dependency dependency element
         * @return dependencies section
         */
        @NotNull
        private static String dependencies(@NotNull final String dependency) {
            return "<dependencies>" + dependency + "</dependencies>";
        }

        /**
         * Creates one project dependency XML element with Maven's defaulted scope.
         *
         * @param artifact artifact id
         * @return dependency element without a scope element
         */
        @NotNull
        private static String dependencyWithoutScope(@NotNull final String artifact) {
            return "<dependency><groupId>de.splatgames.aether.xini</groupId><artifactId>" + artifact
                    + "</artifactId></dependency>";
        }

        /**
         * Creates one project dependency XML element.
         *
         * @param artifact artifact id
         * @param scope Maven scope
         * @return dependency element
         */
        @NotNull
        private static String dependency(@NotNull final String artifact, @NotNull final String scope) {
            return "<dependency><groupId>de.splatgames.aether.xini</groupId><artifactId>" + artifact
                    + "</artifactId><scope>" + scope + "</scope></dependency>";
        }
    }
}
