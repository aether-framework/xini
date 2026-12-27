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

import de.splatgames.aether.xini.architecture.support.ApiListing;
import de.splatgames.aether.xini.architecture.support.ApiSurface;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.Pom;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks that experimental and internal annotations match compatibility-check configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExperimentalApiTest {

    /**
     * Expected generated inventory header used by the checker self-test.
     */
    private static final String INVENTORY_HEADER =
            "# Direct experimental API markers outside already experimental scopes: package, type and member lines. "
                    + "Generated.\n"
                    + "# A difference is a changed stability mark. Review it, then run: "
                    + ApiListing.regenerationCommand() + "\n";

    /**
     * Repository-relative experimental API inventory.
     */
    private static final String EXPERIMENTAL_RESOURCE =
            "xini-architecture-tests/src/test/resources/api/experimental.txt";

    /**
     * Module POM property that names the version that releases the module for the first time.
     */
    private static final String FIRST_RELEASE_PROPERTY = "aether.api.firstRelease";

    /**
     * Repository-relative directory of the listings of the baseline release.
     */
    private static final String BASELINE_DIRECTORY = "xini-architecture-tests/src/test/resources/api/baseline";

    /**
     * Annotation exclusion expected in japicmp configuration.
     */
    private static final String EXPERIMENTAL_EXCLUDE =
            "@org.jetbrains.annotations.ApiStatus$Experimental";

    /**
     * Annotation exclusion expected in japicmp configuration.
     */
    private static final String INTERNAL_EXCLUDE = "@org.jetbrains.annotations.ApiStatus$Internal";

    @Test
    @DisplayName("the experimental API inventory equals direct annotations in compiled classes")
    void experimentalListEqualsTheAnnotations() {
        final Repository repository = Repository.current();
        assertInventoryModulesCompiled(repository);
        final ApiSurface surface = ApiSurface.scan(repository);

        ApiSurfaceGoldenTest.assertGeneratedPinMatches(repository.root().resolve(EXPERIMENTAL_RESOURCE),
                inventoryText(surface.experimentalElements()));
    }

    @Test
    @DisplayName("accessible nested types of marked types repeat a compatibility marker")
    void nestedTypesOfMarkedTypesAreMarked() {
        assertThat(ApiSurface.scan(Repository.current()).unannotatedNestedTypes())
                .withFailMessage("annotate each listed nested type in its source with @ApiStatus.Experimental or "
                        + "@ApiStatus.Internal, or annotate its package; public nested types remain visible to japicmp")
                .isEmpty();
    }

    @Test
    @DisplayName("every package with an internal segment carries the internal package annotation")
    void everyInternalPackageIsAnnotated() {
        assertThat(ApiSurface.scan(Repository.current()).unannotatedInternalPackages())
                .as("internal packages without @ApiStatus.Internal")
                .isEmpty();
    }

    @Test
    @DisplayName("japicmp excludes annotations and skips exactly unstable or unpublished modules")
    void compatibilityCheckExcludesWhatIsNotStable() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);
        final String rootText = read(repository.rootPom().file());
        final Set<String> expectedSkipped = new LinkedHashSet<>(surface.modulesWithoutStableApi());
        for (final String module : repository.declaredModules()) {
            final ModuleMap.ModuleSpec specification = ModuleMap.find(module);
            if (specification != null && !specification.published()) {
                expectedSkipped.add(module);
            }
        }
        final NewModules newModules = newModules(repository);
        expectedSkipped.addAll(newModules.modules());
        final Set<String> actualSkipped = new LinkedHashSet<>();
        for (final String module : repository.existingModules()) {
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            if ("true".equals(pom.property("japicmp.skip"))) {
                actualSkipped.add(module);
            }
        }

        assertThat(newModules.findings()).isEmpty();
        assertThat(exclusionViolations(rootText)).isEmpty();
        assertThat(rootSkipViolations(repository.rootPom())).isEmpty();
        assertThat(skipViolations(expectedSkipped, actualSkipped)).isEmpty();
    }

    /**
     * Returns the modules that are first released in the version being built.
     *
     * @param repository repository to inspect
     * @return the modules and what is wrong with their marks
     */
    @NotNull
    static NewModules newModules(@NotNull final Repository repository) {
        final String version = Objects.requireNonNullElse(repository.rootPom().version(), "")
                .replace("-SNAPSHOT", "");
        final Set<String> modules = new LinkedHashSet<>();
        final List<String> findings = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            final String first = pom.property(FIRST_RELEASE_PROPERTY);
            if (first == null) {
                continue;
            }
            if (Files.isRegularFile(repository.root().resolve(BASELINE_DIRECTORY).resolve(module + ".txt"))) {
                findings.add(module + ": was released already, it has a baseline listing; remove "
                        + FIRST_RELEASE_PROPERTY + " and japicmp.skip");
            } else if (!first.equals(version)
                    || first.equals(repository.rootPom().property("aether.api.baseline.version"))) {
                findings.add(module + ": " + FIRST_RELEASE_PROPERTY + " is " + first
                        + ", not the version being built, " + version + "; remove it and japicmp.skip");
            } else if (!"true".equals(pom.property("japicmp.skip"))) {
                findings.add(module + ": a module new in this version must set <japicmp.skip>true</japicmp.skip>");
            } else {
                modules.add(module);
            }
        }
        return new NewModules(modules, findings);
    }

    /**
     * Modules that have no release to compare with.
     *
     * @param modules modules rightly marked as new
     * @param findings marks that must be removed or completed
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record NewModules(@NotNull Set<String> modules, @NotNull List<String> findings) {
    }

    /**
     * Fails before an incomplete compiled surface could overwrite the experimental inventory.
     *
     * @param repository repository whose published modules must be compiled
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    static void assertInventoryModulesCompiled(@NotNull final Repository repository) {
        final List<String> uncompiled = ApiSurfaceGoldenTest.uncompiledModules(repository);
        assertThat(uncompiled)
                .withFailMessage("cannot compare or update the experimental API inventory because these modules "
                        + "have no compiled classes: " + String.join(", ", uncompiled))
                .isEmpty();
    }

    /**
     * Renders the deterministic experimental API inventory.
     *
     * @param elements canonical package, type and member lines
     * @return two explanatory header lines followed by sorted, duplicate-free elements
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    static String inventoryText(@NotNull final List<String> elements) {
        final List<String> sorted = List.copyOf(Objects.requireNonNull(elements, "elements")).stream()
                .distinct()
                .sorted(String::compareTo)
                .toList();
        final StringBuilder result = new StringBuilder(INVENTORY_HEADER);
        for (final String element : sorted) {
            result.append(element).append('\n');
        }
        return result.toString();
    }

    /**
     * Reports missing compatibility annotation exclusions.
     *
     * @param pomText comment-free root POM text
     * @return immutable findings
     * @throws NullPointerException if {@code pomText} is {@code null}
     */
    @NotNull
    static List<String> exclusionViolations(@NotNull final String pomText) {
        final Element project = document(Objects.requireNonNull(pomText, "pomText"));
        final Set<String> excludes = japicmpExcludes(project);
        final List<String> findings = new ArrayList<>();
        if (!excludes.contains(EXPERIMENTAL_EXCLUDE)) {
            findings.add("japicmp is missing the experimental annotation exclude");
        }
        if (!excludes.contains(INTERNAL_EXCLUDE)) {
            findings.add("japicmp is missing the internal annotation exclude");
        }
        return List.copyOf(findings);
    }

    /**
     * Rejects a root-level skip that would disable comparison for every module.
     *
     * @param root parsed root POM
     * @return immutable findings
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static List<String> rootSkipViolations(@NotNull final Pom root) {
        Objects.requireNonNull(root, "root");
        return "true".equals(root.property("japicmp.skip"))
                ? List.of("root POM must not set <japicmp.skip>true</japicmp.skip>")
                : List.of();
    }

    /**
     * Compares modules that must skip compatibility checking with configured skips.
     *
     * @param expected required skipped modules
     * @param actual configured skipped modules
     * @return sorted immutable findings
     * @throws NullPointerException if either set or one element is {@code null}
     */
    @NotNull
    static List<String> skipViolations(@NotNull final Set<String> expected,
                                       @NotNull final Set<String> actual) {
        final Set<String> copiedExpected = Set.copyOf(Objects.requireNonNull(expected, "expected"));
        final Set<String> copiedActual = Set.copyOf(Objects.requireNonNull(actual, "actual"));
        final List<String> findings = new ArrayList<>();
        for (final String module : copiedExpected) {
            if (!copiedActual.contains(module)) {
                findings.add(module + " must set <japicmp.skip>true</japicmp.skip>");
            }
        }
        for (final String module : copiedActual) {
            if (!copiedExpected.contains(module)) {
                findings.add(module + " sets japicmp.skip although it has stable published API");
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Returns annotation exclusions from japicmp plugin management.
     *
     * @param project parsed root POM project element
     * @return immutable configured exclusions
     */
    @NotNull
    private static Set<String> japicmpExcludes(@NotNull final Element project) {
        final Element build = child(project, "build");
        final Element management = build == null ? null : child(build, "pluginManagement");
        final Element plugins = management == null ? null : child(management, "plugins");
        if (plugins == null) {
            return Set.of();
        }
        for (final Element plugin : children(plugins, "plugin")) {
            if (!"japicmp-maven-plugin".equals(childText(plugin, "artifactId"))) {
                continue;
            }
            final Element configuration = child(plugin, "configuration");
            final Element parameter = configuration == null ? null : child(configuration, "parameter");
            final Element excludes = parameter == null ? null : child(parameter, "excludes");
            if (excludes == null) {
                return Set.of();
            }
            final Set<String> result = new LinkedHashSet<>();
            for (final Element exclude : children(excludes, "exclude")) {
                final String value = exclude.getTextContent().strip();
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
            return Set.copyOf(result);
        }
        return Set.of();
    }

    /**
     * Parses a test-owned POM without resolving external entities.
     *
     * @param xml complete POM XML
     * @return project element
     */
    @NotNull
    private static Element document(@NotNull final String xml) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            final Document document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            return document.getDocumentElement();
        } catch (final ParserConfigurationException | SAXException | IOException exception) {
            throw new IllegalArgumentException("cannot parse root POM", exception);
        }
    }

    /**
     * Finds a direct XML child by element name.
     *
     * @param parent containing element
     * @param name child element name
     * @return matching child, or {@code null} when absent
     */
    @Nullable
    private static Element child(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> matches = children(parent, name);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    /**
     * Returns direct XML children with a given element name.
     *
     * @param parent containing element
     * @param name child element name
     * @return mutable elements in declaration order
     */
    @NotNull
    private static List<Element> children(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> result = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof final Element element && name.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    /**
     * Returns stripped text from a direct XML child.
     *
     * @param parent containing element
     * @param name child element name
     * @return stripped text, or {@code null} when absent
     */
    @org.jetbrains.annotations.Nullable
    private static String childText(@NotNull final Element parent, @NotNull final String name) {
        final Element child = child(parent, name);
        return child == null ? null : child.getTextContent().strip();
    }

    /**
     * Reads one UTF-8 POM file.
     *
     * @param file POM path
     * @return complete XML text
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Verifies inventory and POM comparison logic without live project classes.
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
        @DisplayName("renders a sorted duplicate-free inventory")
        void rendersSortedInventory() {
            assertThat(inventoryText(List.of("type p.B", "package p", "member p.A#f()V", "package p")))
                    .isEqualTo(INVENTORY_HEADER + """
                            member p.A#f()V
                            package p
                            type p.B
                            """);
        }

        @Test
        @DisplayName("an unlisted experimental type fails golden comparison")
        void anUnlistedExperimentalTypeFailsTheComparison() throws IOException {
            Assumptions.assumeFalse(ExpectMode.current().rewritesMismatches(),
                    "update mode intentionally accepts changed expectations");
            final Path file = this.directory.resolve("experimental.txt");
            final String original = inventoryText(List.of("type p.Old"));
            Files.writeString(file, original, StandardCharsets.UTF_8);

            assertThatThrownBy(() -> Golden.assertMatches(
                    file, inventoryText(List.of("type p.New", "type p.Old"))))
                    .isInstanceOf(SnapshotMismatchError.class);
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(original);
        }

        @Test
        @DisplayName("refuses an inventory comparison when a scanned module has no compiled classes")
        void refusesAnInventoryComparisonForAnUncompiledModule() {
            final Repository repository = SyntheticRepository.in(this.directory.resolve("uncompiled"))
                    .module("xini-syntax")
                    .build();

            assertThatThrownBy(() -> assertInventoryModulesCompiled(repository))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("cannot compare or update the experimental API inventory because these modules "
                            + "have no compiled classes: xini-syntax");
        }

        @Test
        @DisplayName("reports either missing japicmp annotation exclusion")
        void reportsMissingExcludes() {
            assertThat(exclusionViolations(japicmpPom(EXPERIMENTAL_EXCLUDE)))
                    .containsExactly("japicmp is missing the internal annotation exclude");
            assertThat(exclusionViolations(japicmpPom(INTERNAL_EXCLUDE)))
                    .containsExactly("japicmp is missing the experimental annotation exclude");
            assertThat(exclusionViolations("<project><build><includes>" + EXPERIMENTAL_EXCLUDE + INTERNAL_EXCLUDE
                    + "</includes></build></project>"))
                    .containsExactly("japicmp is missing the experimental annotation exclude",
                            "japicmp is missing the internal annotation exclude");
        }

        /**
         * Creates a root POM whose japicmp plugin declares one annotation exclusion.
         *
         * @param exclusion annotation exclusion to declare
         * @return complete test POM XML
         */
        @NotNull
        private static String japicmpPom(@NotNull final String exclusion) {
            return "<project><build><pluginManagement><plugins><plugin><artifactId>japicmp-maven-plugin</artifactId>"
                    + "<configuration><parameter><excludes><exclude>" + exclusion
                    + "</exclude></excludes></parameter></configuration></plugin></plugins></pluginManagement>"
                    + "</build></project>";
        }

        @Test
        @DisplayName("rejects a root property that disables every compatibility check")
        void rejectsRootCompatibilitySkip() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .rootPomExtra("<properties><japicmp.skip>true</japicmp.skip></properties>")
                    .build();

            assertThat(rootSkipViolations(repository.rootPom()))
                    .containsExactly("root POM must not set <japicmp.skip>true</japicmp.skip>");
        }

        @Test
        @DisplayName("accepts a module first released in the current version")
        void acceptsANewModule() {
            final Repository repository = this.releasing("new", "0.2.0", "<japicmp.skip>true</japicmp.skip>");

            assertThat(newModules(repository)).isEqualTo(new NewModules(Set.of("xini-store"), List.of()));
        }

        @Test
        @DisplayName("reports a new-module mark on a released, outdated or compared module")
        void reportsAWrongNewModuleMark() {
            assertThat(newModules(this.releasing("old", "0.1.0", "<japicmp.skip>true</japicmp.skip>")).findings())
                    .containsExactly("xini-store: aether.api.firstRelease is 0.1.0, not the version being built, "
                            + "0.2.0; remove it and japicmp.skip");
            assertThat(newModules(this.releasing("compared", "0.2.0", "")).findings())
                    .containsExactly("xini-store: a module new in this version must set "
                            + "<japicmp.skip>true</japicmp.skip>");
            final Repository released = SyntheticRepository.in(this.directory.resolve("released"))
                    .rootPomExtra(VERSIONS)
                    .module("xini-store")
                    .file("xini-store/pom.xml", storePom("<japicmp.skip>true</japicmp.skip>", "0.2.0"))
                    .file("xini-architecture-tests/src/test/resources/api/baseline/xini-store.txt", "# listing\n")
                    .build();
            assertThat(newModules(released).findings())
                    .containsExactly("xini-store: was released already, it has a baseline listing; remove "
                            + "aether.api.firstRelease and japicmp.skip");
        }

        /**
         * Builds a synthetic repository with one module that carries a new-module mark.
         *
         * @param name unique test directory name
         * @param firstRelease value of the mark
         * @param skip further properties of the module
         * @return repository of version {@code 0.2.0-SNAPSHOT} compared with {@code 0.1.1}
         */
        @NotNull
        private Repository releasing(@NotNull final String name, @NotNull final String firstRelease,
                                     @NotNull final String skip) {
            return SyntheticRepository.in(this.directory.resolve(name))
                    .rootPomExtra(VERSIONS)
                    .module("xini-store")
                    .file("xini-store/pom.xml", storePom(skip, firstRelease))
                    .build();
        }

        /**
         * Creates a module POM with a new-module mark.
         *
         * @param skip further properties of the module
         * @param firstRelease value of the mark
         * @return complete module POM XML
         */
        @NotNull
        private static String storePom(@NotNull final String skip, @NotNull final String firstRelease) {
            return "<project><artifactId>xini-store</artifactId><properties>" + skip + "<aether.api.firstRelease>"
                    + firstRelease + "</aether.api.firstRelease></properties></project>";
        }

        /**
         * Version and baseline of the synthetic repositories.
         */
        private static final String VERSIONS = "<version>0.2.0-SNAPSHOT</version>"
                + "<properties><aether.api.baseline.version>0.1.1</aether.api.baseline.version></properties>";

        @Test
        @DisplayName("reports missing and surplus module skips")
        void reportsWrongSkips() {
            assertThat(skipViolations(Set.of("a", "b"), Set.of("b", "c")))
                    .containsExactly(
                            "a must set <japicmp.skip>true</japicmp.skip>",
                            "c sets japicmp.skip although it has stable published API");
        }
    }
}
