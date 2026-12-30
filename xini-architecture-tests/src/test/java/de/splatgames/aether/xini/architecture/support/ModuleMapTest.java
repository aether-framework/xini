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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies module closures and longest-prefix package ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleMapTest {

    @Test
    @DisplayName("the module table contains all module specifications in stable order")
    void containsCompleteTable() {
        assertThat(ModuleMap.modules()).hasSize(15);
        assertThat(ModuleMap.modules()).extracting(ModuleMap.ModuleSpec::artifactId).containsExactly(
                "xini-bom", "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini",
                "xini-format", "xini-isolation", "xini-cli", "xini-lsp", "xini-examples", "xini-conformance",
                "xini-architecture-tests", "xini-benchmarks");
    }

    @Test
    @DisplayName("the published modules are the BOM and the ten jars, each jar with a root package")
    void marksPublishedModules() {
        assertThat(ModuleMap.modules()).filteredOn(ModuleMap.ModuleSpec::published)
                .extracting(ModuleMap.ModuleSpec::artifactId).containsExactly(
                        "xini-bom", "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini",
                        "xini-format", "xini-isolation", "xini-cli", "xini-lsp");
        assertThat(ModuleMap.hasSources("xini-bom")).isFalse();
        assertThat(ModuleMap.hasSources("xini")).isTrue();
        assertThat(ModuleMap.hasSources("xini-architecture-tests")).isTrue();
        assertThat(ModuleMap.hasSources("xini-unknown")).isFalse();
    }

    @Test
    @DisplayName("production closures include reflexive transitive dependencies")
    void computesMainClosures() {
        assertThat(ModuleMap.allowedMain("xini-syntax")).containsExactly("xini-syntax");
        assertThat(ModuleMap.allowedMain("xini-runtime")).containsExactlyInAnyOrder(
                "xini-runtime", "xini-script", "xini-model", "xini-syntax");
        assertThat(ModuleMap.allowedMain("xini")).containsExactlyInAnyOrder(
                "xini", "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store");
        assertThat(ModuleMap.allowedMain("xini-format")).containsExactlyInAnyOrder("xini-format", "xini-syntax");
        assertThat(ModuleMap.allowedMain("xini-lsp"))
                .contains("xini", "xini-format", "xini-runtime", "xini-store")
                .doesNotContain("xini-cli", "xini-isolation");
        assertThat(ModuleMap.allowedMain("xini-examples"))
                .contains("xini", "xini-cli", "xini-lsp", "xini-isolation")
                .doesNotContain("xini-bom", "xini-conformance");
    }

    @Test
    @DisplayName("test closures follow the production arrows between reactor modules")
    void computesTestClosures() {
        assertThat(ModuleMap.allowedTest("xini-syntax")).containsExactly("xini-syntax");
        assertThat(ModuleMap.allowedTest("xini-store")).containsExactlyInAnyOrder(
                "xini-store", "xini-syntax", "xini-model");
    }

    @Test
    @DisplayName("package ownership chooses the longest matching module root")
    void findsPackageOwners() {
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.xini")).isEqualTo("xini");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.xini.bind")).isEqualTo("xini");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.xini.syntaxes")).isEqualTo("xini");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.xini.syntax.lex")).isEqualTo("xini-syntax");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.xini.architecture.support"))
                .isEqualTo("xini-architecture-tests");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether")).isNull();
        assertThat(ModuleMap.ownerOf("java.util")).isNull();
    }

    @Test
    @DisplayName("direct module grants do not expand transitive dependencies")
    void returnsDirectModuleGrants() {
        assertThat(ModuleMap.grantedModules("xini-runtime"))
                .containsExactlyInAnyOrder("xini-runtime", "xini-model", "xini-script")
                .doesNotContain("xini-syntax");
        assertThat(ModuleMap.grantedModules("xini-syntax")).containsExactly("xini-syntax");
        assertThat(ModuleMap.grantedModules("xini-isolation")).containsExactlyInAnyOrder(
                "xini-isolation", "xini", "xini-model", "xini-script", "xini-runtime");
        assertThat(ModuleMap.grantedModules("xini-lsp"))
                .doesNotContain("xini-runtime", "xini-store");
        assertThat(ModuleMap.grantedModules("xini-bom")).containsExactly("xini-bom");
    }

    @Test
    @DisplayName("published modules receive their literal framework artifact grants")
    void returnsPublishedFrameworkGrants() {
        assertThat(ModuleMap.grantedNodes("xini-bom", SourceSet.MAIN)).isEmpty();
        assertThat(ModuleMap.grantedNodes("xini-syntax", SourceSet.MAIN))
                .containsExactly("aether-nodes-core");
        assertThat(ModuleMap.grantedNodes("xini-model", SourceSet.MAIN))
                .containsExactlyInAnyOrder("aether-nodes-core", "aether-nodes-preprocess");
        assertThat(ModuleMap.grantedNodes("xini-script", SourceSet.MAIN))
                .containsExactlyInAnyOrder("aether-nodes-core", "aether-nodes-analysis");
        assertThat(ModuleMap.grantedNodes("xini-runtime", SourceSet.MAIN))
                .containsExactlyInAnyOrder("aether-nodes-core", "aether-nodes-runtime");
        assertThat(ModuleMap.grantedNodes("xini-store", SourceSet.MAIN))
                .containsExactlyInAnyOrder("aether-nodes-core", "aether-nodes-json");
        assertThat(ModuleMap.grantedNodes("xini", SourceSet.MAIN)).containsExactlyInAnyOrder(
                "aether-nodes-core", "aether-nodes-preprocess", "aether-nodes-runtime");
        assertThat(ModuleMap.grantedNodes("xini-format", SourceSet.MAIN))
                .containsExactlyInAnyOrder("aether-nodes-core", "aether-nodes-format");
        assertThat(ModuleMap.grantedNodes("xini-isolation", SourceSet.MAIN)).containsExactlyInAnyOrder(
                "aether-nodes-core", "aether-nodes-runtime", "aether-nodes-json", "aether-nodes-process");
        assertThat(ModuleMap.grantedNodes("xini-cli", SourceSet.MAIN)).containsExactlyInAnyOrder(
                "aether-nodes-core", "aether-nodes-json", "aether-nodes-driver");
        assertThat(ModuleMap.grantedNodes("xini-lsp", SourceSet.MAIN)).containsExactlyInAnyOrder(
                "aether-nodes-core", "aether-nodes-query", "aether-nodes-format", "aether-nodes-ide",
                "aether-nodes-json", "aether-nodes-lsp");
    }

    @Test
    @DisplayName("test sources additionally receive both framework test-support artifacts")
    void addsFrameworkTestSupport() {
        assertThat(ModuleMap.grantedNodes("xini-syntax", SourceSet.TEST)).containsExactlyInAnyOrder(
                "aether-nodes-core", "aether-nodes-testkit", "aether-nodes-testkit-junit");
        assertThat(ModuleMap.grantedNodes("xini-syntax", SourceSet.MAIN))
                .doesNotContain("aether-nodes-testkit", "aether-nodes-testkit-junit");
    }

    @Test
    @DisplayName("unpublished modules receive the union of published framework grants")
    void grantsUnpublishedModulesTheFrameworkUnion() {
        final String[] expected = {
                "aether-nodes-core", "aether-nodes-preprocess", "aether-nodes-analysis", "aether-nodes-runtime",
                "aether-nodes-json", "aether-nodes-process", "aether-nodes-format", "aether-nodes-driver",
                "aether-nodes-query", "aether-nodes-ide", "aether-nodes-lsp"
        };
        for (final String module : new String[]{
                "xini-examples", "xini-conformance", "xini-architecture-tests", "xini-benchmarks"
        }) {
            assertThat(ModuleMap.grantedNodes(module, SourceSet.MAIN)).containsExactlyInAnyOrder(expected);
        }
    }

    @Test
    @DisplayName("the runtime-library list is stable and complete")
    void listsRuntimeLibraries() {
        assertThat(ModuleMap.RUNTIME_LIBRARY).containsExactly(
                "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini");
    }

    @Test
    @DisplayName("unknown and null module grant queries are rejected")
    void rejectsUnknownModule() {
        assertThatThrownBy(() -> ModuleMap.allowedMain("xini-unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module xini-unknown");
        assertThatThrownBy(() -> ModuleMap.allowedTest("xini-unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module xini-unknown");
        assertThatThrownBy(() -> ModuleMap.grantedModules("xini-unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module xini-unknown");
        assertThatThrownBy(() -> ModuleMap.grantedNodes("xini-unknown", SourceSet.MAIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module xini-unknown");
        assertThatThrownBy(() -> ModuleMap.grantedModules(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("artifactId");
        assertThatThrownBy(() -> ModuleMap.grantedNodes(null, SourceSet.MAIN))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("artifactId");
        assertThatThrownBy(() -> ModuleMap.grantedNodes("xini-syntax", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("set");
    }
}
