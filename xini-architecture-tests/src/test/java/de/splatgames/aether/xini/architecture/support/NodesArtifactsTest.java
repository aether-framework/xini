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
 * Verifies longest-root framework artifact classification and publication data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodesArtifactsTest {

    @Test
    @DisplayName("framework packages are classified by their longest artifact root")
    void classifiesLongestRoots() {
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes")).isEqualTo("aether-nodes-core");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.diagnostic.code.internal"))
                .isEqualTo("aether-nodes-core");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.pipeline.query"))
                .isEqualTo("aether-nodes-core");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.query"))
                .isEqualTo("aether-nodes-query");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.ide.format"))
                .isEqualTo("aether-nodes-ide");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.preprocess.ide"))
                .isEqualTo("aether-nodes-preprocess");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.testkit.junit"))
                .isEqualTo("aether-nodes-testkit-junit");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.testkit.fuzz"))
                .isEqualTo("aether-nodes-testkit");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.maven.plugin"))
                .isEqualTo("aether-nodes-maven-plugin");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.maven.plugin.it"))
                .isEqualTo("aether-nodes-maven-plugin-it");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.maven"))
                .isEqualTo("aether-nodes-core");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.kit"))
                .isEqualTo("aether-nodes-core");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.kit.config.value"))
                .isEqualTo("aether-nodes-kit-config");
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodes.examples.x"))
                .isEqualTo("aether-nodes-examples");
    }

    @Test
    @DisplayName("packages outside the framework namespace have no artifact")
    void rejectsOutsidePackages() {
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether")).isNull();
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.nodesx")).isNull();
        assertThat(NodesArtifacts.artifactOf("de.splatgames.aether.xini")).isNull();
        assertThat(NodesArtifacts.artifactOf("java.util")).isNull();
    }

    @Test
    @DisplayName("the published artifact list is complete, unique and excludes unpublished artifacts")
    void listsPublishedArtifacts() {
        assertThat(NodesArtifacts.published())
                .hasSize(22)
                .doesNotHaveDuplicates()
                .doesNotContain("aether-nodes-bom", "aether-nodes-examples", "aether-nodes-maven-plugin-it");
        assertThat(NodesArtifacts.isPublished("aether-nodes-core")).isTrue();
        assertThat(NodesArtifacts.isPublished("aether-nodes-examples")).isFalse();
    }

    @Test
    @DisplayName("null artifact classifier inputs are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> NodesArtifacts.artifactOf(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("packageName");
        assertThatThrownBy(() -> NodesArtifacts.isPublished(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("artifactId");
    }
}
