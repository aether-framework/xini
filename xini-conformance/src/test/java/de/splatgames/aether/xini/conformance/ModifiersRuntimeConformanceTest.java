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

package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves the contract of the modifier runtime cases, which the core directory runner executes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifiersRuntimeConformanceTest {

    /**
     * Cases the group must hold: a refused read-only edit, read-only inherited from a section, a volatile overlay
     * that is not saved, and the views of a secret.
     */
    private static final List<String> REQUIRED = List.of(
            "read-only-refused", "read-only-section", "volatile-overlay", "secret-views");

    @Test
    @DisplayName("the modifier runtime group holds every required case with a runtime snapshot")
    void requiredCasesExist() throws IOException {
        final Path root = ConformanceLayout.resolved().resolve("core/modifiers/runtime");
        try (Stream<Path> children = Files.list(root)) {
            assertThat(children.map(path -> path.getFileName().toString()).toList())
                    .containsAll(REQUIRED);
        }
        for (final String name : REQUIRED) {
            assertThat(root.resolve(name).resolve("expected." + RuntimeCaseSubject.RUNTIME)).isRegularFile();
        }
    }

    @Test
    @DisplayName("a masked secret view passes, and a revealed view or a leak elsewhere fails")
    void secretViewsStayMasked() {
        RuntimeCaseSubject.verify("ok", "set a ok\nsave changed\nview a toString=*** text=*** typed=HUSH\n");
        assertThatThrownBy(() -> RuntimeCaseSubject.verify("leak", "view a toString=HUSH text=*** typed=HUSH\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("masks both untyped views");
        assertThatThrownBy(() -> RuntimeCaseSubject.verify("hidden", "view a toString=*** text=*** typed=***\n"))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RuntimeCaseSubject.verify("elsewhere", "reload a=HUSH\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("outside the secret views");
    }
}
