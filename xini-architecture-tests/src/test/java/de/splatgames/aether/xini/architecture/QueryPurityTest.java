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

import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Keeps file, stream and network operations out of packages that declare query providers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QueryPurityTest {

    /**
     * Framework query package.
     */
    private static final String QUERY_PACKAGE = "de.splatgames.aether.nodes.pipeline.query";

    /**
     * API package prefixes that perform input or output.
     */
    private static final List<String> IO_PACKAGES = List.of("java.io", "java.nio.file", "java.net");

    /**
     * File descriptor value type permitted beside providers.
     */
    private static final String VALUE_TYPE = "java.nio.file.Path";

    /**
     * Resolver package where query providers may perform input or output.
     */
    private static final List<String> EXEMPT = List.of(ModuleMap.ROOT_PACKAGE + ".model.load.internal");

    @Test
    @DisplayName("packages that declare query providers reference no file, stream or network API")
    void providerPackagesDoNoInputOrOutput() {
        assertThat(scan(Repository.current()).impurities()).as("query provider input and output").isEmpty();
    }

    /**
     * Scans runtime-library production packages for provider declarations and input/output references.
     *
     * @param repository repository to inspect
     * @return immutable impurity report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Map<String, PackageState> packages = new LinkedHashMap<>();
        JavaSources.forEach(repository,
                (@NotNull final SourceFile file) -> file.set() == SourceSet.MAIN
                        && ModuleMap.RUNTIME_LIBRARY.contains(file.module()),
                source -> scanSource(source, packages.computeIfAbsent(source.packageName(),
                        (@NotNull final String _) -> new PackageState())));
        final Findings findings = Findings.create();
        for (final Map.Entry<String, PackageState> entry : packages.entrySet()) {
            if (!entry.getValue().provider || isExempt(entry.getKey())) {
                continue;
            }
            for (final Use use : entry.getValue().uses) {
                findings.add(use.path(), use.line(), entry.getKey()
                        + " declares query providers and may not reference " + use.packageName());
            }
        }
        return new Report(findings.list());
    }

    /**
     * Collects provider triggers and input/output references from one source.
     *
     * @param source parsed source
     * @param state exact-package state
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final PackageState state) {
        boolean importsQueryDef = false;
        for (final Reference reference : References.collect(source)) {
            if (reference.origin() == Origin.IMPORT
                    && (QUERY_PACKAGE + ".QueryDef").equals(reference.qualifiedName())) {
                importsQueryDef = true;
            }
            if (JavaNames.isWithin(reference.qualifiedName(), QUERY_PACKAGE + ".QueryFunction")
                    || JavaNames.isWithin(reference.qualifiedName(), QUERY_PACKAGE + ".QueryContext")
                    || (reference.origin() == Origin.STATIC_IMPORT
                    && ((QUERY_PACKAGE + ".QueryDef.of").equals(reference.qualifiedName())
                    || (QUERY_PACKAGE + ".QueryDef.builder").equals(reference.qualifiedName())))) {
                state.provider = true;
            }
            if (!JavaNames.isWithin(reference.qualifiedName(), VALUE_TYPE)) {
                for (final String ioPackage : IO_PACKAGES) {
                    if (JavaNames.isWithin(reference.packageName(), ioPackage)) {
                        state.uses.add(new Use(source.file().relativePath(), source.line(reference.tree()),
                                reference.packageName()));
                        break;
                    }
                }
            }
        }
        final boolean imported = importsQueryDef;
        new TreePathScanner<Void, Void>() {
            /*
             * Recognizes calls that install a query provider.
             *
             * @param node method invocation
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMethodInvocation(@NotNull final MethodInvocationTree node,
                                              @Nullable final Void unused) {
                if (node.getMethodSelect() instanceof final MemberSelectTree select
                        && (select.getIdentifier().contentEquals("of")
                        || select.getIdentifier().contentEquals("builder"))) {
                    final String expression = JavaNames.qualifiedName(select.getExpression());
                    if ((QUERY_PACKAGE + ".QueryDef").equals(expression)
                            || (imported && "QueryDef".equals(expression))) {
                        state.provider = true;
                    }
                }
                return super.visitMethodInvocation(node, null);
            }
        }.scan(source.unit(), null);
    }

    /**
     * Reports whether a provider package lies in the resolver exception subtree.
     *
     * @param packageName exact provider package
     * @return {@code true} when exempt
     */
    private static boolean isExempt(@NotNull final String packageName) {
        for (final String exempt : EXEMPT) {
            if (JavaNames.isWithin(packageName, exempt)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds mutable facts for one exact package during a scan.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PackageState {

        /**
         * Whether any source in the package declares a provider.
         */
        private boolean provider;

        /**
         * Input/output references in source order.
         */
        private final List<Use> uses = new ArrayList<>();
    }

    /**
     * Stores one source-located input/output package reference.
     *
     * @param path repository-relative source path
     * @param line source line
     * @param packageName referenced package
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Use(@NotNull String path, long line, @NotNull String packageName) {
    }

    /**
     * Groups query-provider impurity findings.
     *
     * @param impurities input/output references from provider packages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> impurities) {
    }

    /**
     * Verifies provider detection and package-wide checks on synthetic sources.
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
        @DisplayName("a lambda provider makes input and output references in its package findings")
        void detectsLambdaProviderAcrossFiles() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            public class Q { Object q = QueryDef.of("x", (cx, key) -> key); }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Other.java", """
                            package de.splatgames.aether.xini.model;
                            import java.net.URI;
                            public class Other { URI uri; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Other.java:2: "
                            + "de.splatgames.aether.xini.model declares query providers and may not reference "
                            + "java.net");
        }

        @Test
        @DisplayName("query definition call variants all declare a provider")
        void detectsQueryDefinitionCallVariants() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/generic/Q.java", """
                            package de.splatgames.aether.xini.model.generic;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            import java.nio.file.Files;
                            public class Q {
                                Object q = QueryDef.<String, String>of("x", (cx, key) -> key);
                                Files files;
                            }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/builder/Q.java", """
                            package de.splatgames.aether.xini.model.builder;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            import java.nio.file.Files;
                            public class Q {
                                Object q = QueryDef.builder("x", (cx, key) -> key).build();
                                Files files;
                            }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/qualified/Q.java", """
                            package de.splatgames.aether.xini.model.qualified;
                            import java.nio.file.Files;
                            public class Q {
                                Object q = de.splatgames.aether.nodes.pipeline.query.QueryDef.of("x", (cx, key) -> key);
                                Files files;
                            }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/staticcall/Q.java", """
                            package de.splatgames.aether.xini.model.staticcall;
                            import static de.splatgames.aether.nodes.pipeline.query.QueryDef.of;
                            import java.nio.file.Files;
                            public class Q {
                                Object q = of("x", (cx, key) -> key);
                                Files files;
                            }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/builder/Q.java:3: "
                            + "de.splatgames.aether.xini.model.builder declares query providers and may not reference "
                            + "java.nio.file",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/generic/Q.java:3: "
                            + "de.splatgames.aether.xini.model.generic declares query providers and may not reference "
                            + "java.nio.file",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/qualified/Q.java:2: "
                            + "de.splatgames.aether.xini.model.qualified declares query providers and may not "
                            + "reference java.nio.file",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/staticcall/Q.java:3: "
                            + "de.splatgames.aether.xini.model.staticcall declares query providers and may not "
                            + "reference java.nio.file");
        }

        @Test
        @DisplayName("a QueryContext use declares a provider")
        void detectsQueryContextProvider() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryContext;
                            import java.io.File;
                            public class Q { QueryContext context; File file; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java:3: "
                            + "de.splatgames.aether.xini.model declares query providers and may not reference java.io");
        }

        @Test
        @DisplayName("the load package is checked while only its internal resolver subtree is exempt")
        void checksLoadPackageOutsideResolverSubtree() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/load/Q.java", """
                            package de.splatgames.aether.xini.model.load;
                            import de.splatgames.aether.nodes.pipeline.query.QueryFunction;
                            import java.io.File;
                            public class Q { QueryFunction<String, String> query; File file; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/load/Q.java:3: "
                            + "de.splatgames.aether.xini.model.load declares query providers and may not reference "
                            + "java.io");
        }

        @Test
        @DisplayName("input and output in another package does not taint an internal provider package")
        void doesNotCombineDifferentProviderPackages() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/internal/Q.java", """
                            package de.splatgames.aether.xini.model.internal;
                            import de.splatgames.aether.nodes.pipeline.query.QueryFunction;
                            public class Q { QueryFunction<String, String> query; }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import java.io.File;
                            public class Api { File file; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("facade and runtime provider packages are checked")
        void checksFacadeAndRuntimeProviders() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .module("xini-runtime")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Q.java", providerSource("", "java.io.File"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/internal/Q.java",
                            providerSource("internal", "java.io.File"))
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/Q.java",
                            providerSource("runtime", "java.net.URI"))
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/Q.java:3: "
                            + "de.splatgames.aether.xini.runtime declares query providers and may not reference "
                            + "java.net",
                    "xini/src/main/java/de/splatgames/aether/xini/Q.java:3: de.splatgames.aether.xini declares query "
                            + "providers and may not reference java.io",
                    "xini/src/main/java/de/splatgames/aether/xini/internal/Q.java:3: "
                            + "de.splatgames.aether.xini.internal declares query providers and may not reference "
                            + "java.io");
        }

        @Test
        @DisplayName("Path is a permitted value type while Files remains input and output")
        void distinguishesPathFromFiles() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryFunction;
                            import java.nio.file.Path;
                            import java.nio.file.Files;
                            public class Q { QueryFunction<String, String> q; Path p; Files f; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java:4: "
                            + "de.splatgames.aether.xini.model declares query providers and may not reference "
                            + "java.nio.file");
        }

        @Test
        @DisplayName("fully qualified Path uses remain permitted value references")
        void permitsFullyQualifiedPathUses() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryFunction;
                            import java.nio.file.Path;
                            import java.util.List;
                            public class Q {
                                QueryFunction<String, String> q;
                                Path p = Path.of("x");
                                java.nio.file.Path r;
                                List<java.nio.file.Path> t;
                                Object s = java.nio.file.Path.of("y");
                            }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("a QueryDef value without a provider call does not trigger the rule")
        void ignoresQueryDefinitionValue() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            import java.io.File;
                            public class Q { QueryDef<String, String> q; File f; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("unrelated factories and unimported query definition names do not declare providers")
        void ignoresUnrelatedFactoryCalls() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Q.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.InputDef;
                            import java.io.File;
                            import java.util.List;
                            public class Q {
                                Object a = InputDef.of("a");
                                Object b = List.of();
                                Object c = QueryDef.of("c", null);
                                File file;
                            }
                            class QueryDef { static Object of(String key, Object value) { return value; } }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("resolver implementation packages are exempt including sub-packages")
        void exemptsResolverPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/load/internal/sub/Q.java", """
                            package de.splatgames.aether.xini.model.load.internal.sub;
                            import de.splatgames.aether.nodes.pipeline.query.QueryContext;
                            import java.io.File;
                            public class Q { QueryContext q; File f; }
                            """)
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("test sources and tooling modules do not trigger the runtime-library rule")
        void ignoresExcludedSources() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .module("xini-lsp")
                    .file("xini-model/src/test/java/de/splatgames/aether/xini/model/Q.java", providerSource("model"))
                    .file("xini-lsp/src/main/java/de/splatgames/aether/xini/lsp/Q.java", providerSource("lsp"))
                    .build();

            assertThat(scan(repository).impurities()).isEmpty();
        }

        @Test
        @DisplayName("the repository is required")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> scan(null)).isInstanceOf(NullPointerException.class).hasMessage("repository");
        }

        /**
         * Creates one provider fixture that also imports file API.
         *
         * @param suffix package suffix below the project root
         * @return fixture source
         */
        @NotNull
        private static String providerSource(@NotNull final String suffix) {
            return providerSource(suffix, "java.io.File");
        }

        /**
         * Creates one provider fixture with a selected input or output type.
         *
         * @param suffix package suffix below the project root, or empty for the root
         * @param inputOutputType fully qualified input or output type
         * @return fixture source
         */
        @NotNull
        private static String providerSource(@NotNull final String suffix, @NotNull final String inputOutputType) {
            final String packageName = suffix.isEmpty() ? "de.splatgames.aether.xini"
                    : "de.splatgames.aether.xini." + suffix;
            return "package " + packageName + ";\n"
                    + "import de.splatgames.aether.nodes.pipeline.query.QueryContext;\n"
                    + "import " + inputOutputType + ";\npublic class Q { QueryContext q; "
                    + inputOutputType.substring(inputOutputType.lastIndexOf('.') + 1) + " value; }\n";
        }
    }
}
