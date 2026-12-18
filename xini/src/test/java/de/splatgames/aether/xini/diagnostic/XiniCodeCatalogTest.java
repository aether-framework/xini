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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.Xini;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the catalog of every diagnostic code the facade knows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCodeCatalogTest {

    @Test
    @DisplayName("the catalog lists codes of every layer the facade loads through, runtime codes included")
    void catalogCoversEveryLayer() {
        final Set<String> ids = XiniCodeCatalog.codes().stream().map(DiagnosticCode::id).collect(Collectors.toSet());
        assertAll(
                () -> assertThat(ids).contains("XINI0001", "XINI1102", "XINI1404", "XINI2201", "XINI3001",
                        "XINI3002", "XINI3026", "XINI4060", "XINI5000"),
                () -> assertThat(ids).doesNotContain("XINI7100", "XINI7000"),
                () -> assertThat(XiniCodeCatalog.codes()).hasSize(ids.size()));
    }

    @Test
    @DisplayName("the registry finds exactly the listed codes")
    void registryMatchesTheList() {
        final List<DiagnosticCode> codes = XiniCodeCatalog.codes();
        assertAll(
                () -> assertThat(XiniCodeCatalog.registry().codes()).containsExactlyInAnyOrderElementsOf(codes),
                () -> assertThat(XiniCodeCatalog.registry().find("XINI3002")).isNotNull(),
                () -> assertThat(XiniCodeCatalog.registry().find("XINI7100")).isNull(),
                () -> assertThat(XiniCodeCatalog.registry()).isSameAs(XiniCodeCatalog.registry()));
    }

    @Test
    @DisplayName("the list cannot be changed")
    void listIsUnmodifiable() {
        assertThatThrownBy(() -> XiniCodeCatalog.codes().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("the facade explains script and runtime codes of the catalog")
    void facadeExplainsRuntimeCodes() {
        assertAll(
                () -> assertThat(Xini.explain("XINI2201")).startsWith("# XINI2201"),
                () -> assertThat(Xini.explain("XINI3002")).startsWith("# XINI3002"),
                () -> assertThat(Xini.explain("XINI3015")).startsWith("# XINI3015"));
    }
}
