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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniWritability;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests public live-write exception path and reason metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniWriteExceptionTest {

    @Test
    @DisplayName("read only failure uses its dedicated subtype and reason")
    void readOnlyFailureUsesItsDedicatedSubtypeAndReason() {
        final XiniConfig config = Xini.load(XiniSource.text("app.xini", "#xini 1\nread-only key = 1\n"));

        final XiniReadOnlyException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniReadOnlyException.class, () -> config.set("key", 2));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4000"),
                () -> assertThat(failure.path()).isEqualTo(XiniPath.parse("key")),
                () -> assertThat(failure.reason()).isEqualTo(XiniWritability.READ_ONLY),
                () -> assertThat(failure.summary()).contains("error[XINI4000]").contains("app.xini:2:1"));
    }

    @Test
    @DisplayName("resource and policy failures expose their writability reasons")
    void resourceAndPolicyFailuresExposeTheirWritabilityReasons() {
        final XiniConfig resource = Xini.load(XiniSource.resource(
                Xini.class, "resource-root.xini"));
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "base.xini", "#xini 1\nincluded = 1\n"));
        final XiniConfig policy = Xini.loader()
                .files(files)
                .writePolicy(de.splatgames.aether.xini.store.XiniWritePolicy.rootOnly())
                .load(XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\n"));

        final XiniWriteException resourceFailure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> resource.set("origin", "memory"));
        final XiniWriteException policyFailure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> policy.set("included", 2));

        assertAll(
                () -> assertThat(resourceFailure.code()).isEqualTo("XINI4003"),
                () -> assertThat(resourceFailure.reason()).isEqualTo(XiniWritability.SOURCE_IS_RESOURCE),
                () -> assertThat(policyFailure.code()).isEqualTo("XINI4004"),
                () -> assertThat(policyFailure.reason()).isEqualTo(XiniWritability.REFUSED_BY_POLICY));
    }

    @Test
    @DisplayName("a class-path refusal names the key, gives its reason as prose and keeps the secret masked")
    void classPathRefusalNamesTheKeyAndMasksTheSecret() {
        final String marker = "Q7vK9mR2pL4x";
        final XiniConfig config = Xini.load(XiniSource.resource(
                Xini.class, "secret-resource-root.xini"));

        final XiniWriteException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> config.set("token", "other"));
        final String rendered = failure.render();

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4003"),
                () -> assertThat(failure.summary()).startsWith(
                        "error[XINI4003]: `token` cannot be written: the file is a class-path or host resource"),
                () -> assertThat(rendered).contains("secret-resource-root.xini:2:")
                        .containsPattern("note: the change would be written to `[^`]*secret-resource-root\\.xini`"),
                () -> assertThat(List.of(rendered, failure.getMessage(), failure.summary(), failure.toString(),
                        failure.diagnostics().toString())).allSatisfy(view -> assertThat(view)
                        .doesNotContain(marker)));
    }

    @Test
    @DisplayName("computed and representation failures expose only applicable reasons")
    void computedAndRepresentationFailuresExposeOnlyApplicableReasons() {
        final XiniConfig xini = Xini.parse("#xini 1\ncomputed: int = ${ 1 + 2 }\n");
        final XiniConfig ini = Xini.load(XiniSource.text("app.ini", "key = 1\n"));

        final XiniWriteException computed = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> xini.set("computed", 3));
        final XiniWriteException representation = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> ini.set("key", List.of(1)));

        assertAll(
                () -> assertThat(computed.code()).isEqualTo("XINI4002"),
                () -> assertThat(computed.reason()).isEqualTo(XiniWritability.COMPUTED),
                () -> assertThat(representation.code()).isEqualTo("XINI4005"),
                () -> assertThat(representation.reason()).isNull(),
                () -> assertThat(representation.path()).isEqualTo(XiniPath.parse("key")));
    }
}
