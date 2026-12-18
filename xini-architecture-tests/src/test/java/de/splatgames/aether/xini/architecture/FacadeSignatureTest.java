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
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures.Signature;
import de.splatgames.aether.xini.architecture.support.PublishedSignatures.TypeName;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Keeps framework types out of the public configuration API signatures of the facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FacadeSignatureTest {

    /**
     * Experimental facade package allowed to expose framework host types.
     */
    private static final String HOST = ModuleMap.ROOT_PACKAGE + ".host";

    /**
     * Facade package that declares framework-backed diagnostic codes.
     */
    private static final String DIAGNOSTIC = ModuleMap.ROOT_PACKAGE + ".diagnostic";

    @Test
    @DisplayName("the configuration packages of the facade name no Aether Nodes type in a public "
            + "or protected signature")
    void facadeSignaturesNameNoFrameworkType() {
        assertThat(scan(Repository.current()).exposures()).as("framework types exposed by the facade").isEmpty();
    }

    /**
     * Scans applicable facade production packages.
     *
     * @param repository repository to inspect
     * @return immutable exposure report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        JavaSources.forEach(repository,
                file -> file.set() == SourceSet.MAIN && ModuleMap.FACADE.equals(file.module()),
                source -> scanSource(source, findings));
        return new Report(findings.list());
    }

    /**
     * Checks one source when its package belongs to the configuration surface.
     *
     * @param source parsed source
     * @param findings destination findings
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings findings) {
        final String packageName = source.packageName();
        if (!ModuleMap.FACADE.equals(ModuleMap.ownerOf(packageName)) || JavaNames.isInternal(packageName)
                || JavaNames.isWithin(packageName, HOST) || JavaNames.isWithin(packageName, DIAGNOSTIC)) {
            return;
        }
        for (final Signature signature : PublishedSignatures.of(source)) {
            for (final TypeName type : signature.types()) {
                final String qualified = type.qualified();
                if (qualified == null) {
                    continue;
                }
                final String artifact = NodesArtifacts.artifactOf(JavaNames.packageOf(qualified));
                if (artifact != null) {
                    findings.add(source, signature.declaration(), signature.description() + " exposes " + qualified
                            + " of " + artifact + "; the configuration API names no Aether Nodes type");
                }
            }
        }
        for (final Reference reference : References.collect(source)) {
            if (reference.origin() == Origin.IMPORT && reference.qualifiedName().endsWith(".*")) {
                final String importedPackage = reference.qualifiedName().substring(
                        0, reference.qualifiedName().length() - 2);
                if (NodesArtifacts.artifactOf(importedPackage) != null) {
                    findings.add(source, reference.tree(), "star import of " + importedPackage
                            + " hides the framework types a signature may name");
                }
            }
        }
    }

    /**
     * Groups facade signature exposures.
     *
     * @param exposures framework types exposed by checked packages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> exposures) {
    }

    /**
     * Verifies the checker on isolated facade layouts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for each synthetic repository.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("rejects a framework return type in the facade root")
        void rejectsFrameworkReturnType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Api.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.nodes.diagnostic.Diagnostic;
                            public class Api { public Diagnostic d() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).exposures()).containsExactly(
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:3: method d exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type");
        }

        @Test
        @DisplayName("checks framework types in every public signature position")
        void checksAllSignaturePositions() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Api.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.nodes.diagnostic.Diagnostic;
                            import java.util.List;
                            public class Bound<T extends Diagnostic> { }
                            public class Implemented implements Comparable<Diagnostic> { }
                            public class Api {
                                public Diagnostic field;
                                public Diagnostic[] array() { return null; }
                                public List<Diagnostic> argument() { return null; }
                                public void failure() throws Diagnostic { }
                                public int compareTo(Diagnostic other) { return 0; }
                            }
                            public record Result(Diagnostic value) { }
                            """)
                    .build();

            assertThat(scan(repository).exposures()).containsExactly(
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:4: type Bound exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:5: type Implemented exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:7: field field exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:8: method array exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:9: method argument exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:10: method failure exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:11: method compareTo exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:13: record component value exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type");
        }

        @Test
        @DisplayName("checks unplanned facade packages but exempts host, diagnostics and internals")
        void appliesPackageExemptions() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/foo/Api.java", source("foo"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/host/Api.java", source("host"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/host/spi/Api.java", source("host.spi"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/hosting/Api.java", source("hosting"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/diagnostic/Api.java", source("diagnostic"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/internal/Api.java", source("internal"))
                    .file("xini/src/main/java/de/splatgames/aether/xini/bind/internal/Api.java",
                            source("bind.internal"))
                    .build();

            assertThat(scan(repository).exposures()).containsExactly(
                    "xini/src/main/java/de/splatgames/aether/xini/foo/Api.java:3: method d exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/hosting/Api.java:3: method d exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type");
        }

        @Test
        @DisplayName("resolves qualified, nested and non-core framework signature types")
        void resolvesFrameworkSignatureShapes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Api.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.nodes.source.SourceText;
                            public class Api {
                                public SourceText.Builder nested() { return null; }
                                public de.splatgames.aether.nodes.diagnostic.Diagnostic qualified() { return null; }
                                public de.splatgames.aether.nodes.runtime.Fresh runtime() { return null; }
                            }
                            """)
                    .build();

            assertThat(scan(repository).exposures()).containsExactly(
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:4: method nested exposes "
                            + "de.splatgames.aether.nodes.source.SourceText.Builder of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:5: method qualified exposes "
                            + "de.splatgames.aether.nodes.diagnostic.Diagnostic of aether-nodes-core; "
                            + "the configuration API names no Aether Nodes type",
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:6: method runtime exposes "
                            + "de.splatgames.aether.nodes.runtime.Fresh of aether-nodes-runtime; "
                            + "the configuration API names no Aether Nodes type");
        }

        @Test
        @DisplayName("non-signature and non-facade source types are ignored")
        void ignoresNonSignatureAndNonFacadeTypes() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .module("xini-model")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Api.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.nodes.diagnostic.Diagnostic;
                            class Hidden { public Diagnostic exposed() { return null; } }
                            public class Api {
                                private Diagnostic privateType() { return null; }
                                public void body() { Diagnostic local = null; }
                            }
                            """)
                    .file("xini/src/main/java/de/splatgames/aether/xini/package-info.java", """
                            package de.splatgames.aether.xini;
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.diagnostic.Diagnostic;
                            public class Api { public Diagnostic exposed() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).exposures()).isEmpty();
        }

        @Test
        @DisplayName("rejects a framework star import that obscures signature names")
        void rejectsFrameworkStarImport() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/Api.java", """
                            package de.splatgames.aether.xini;
                            import de.splatgames.aether.nodes.source.*;
                            public class Api { }
                            """)
                    .build();

            assertThat(scan(repository).exposures()).containsExactly(
                    "xini/src/main/java/de/splatgames/aether/xini/Api.java:2: star import of "
                            + "de.splatgames.aether.nodes.source hides the framework types a signature may name");
        }

        @Test
        @DisplayName("an absent or package-only facade yields no exposure")
        void acceptsAbsentOrPackageOnlyFacade() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .module("xini")
                    .file("xini/src/main/java/de/splatgames/aether/xini/package-info.java", """
                            package de.splatgames.aether.xini;
                            """)
                    .build();

            assertThat(scan(repository).exposures()).isEmpty();
        }

        @Test
        @DisplayName("the repository is required")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> scan(null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
        }

        /**
         * Creates one framework-exposing class in a facade sub-package.
         *
         * @param suffix package suffix
         * @return fixture source
         */
        @NotNull
        private static String source(@NotNull final String suffix) {
            return "package de.splatgames.aether.xini." + suffix + ";\n"
                    + "import de.splatgames.aether.nodes.diagnostic.Diagnostic;\n"
                    + "public class Api { public Diagnostic d() { return null; } }\n";
        }
    }
}
