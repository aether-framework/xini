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

package de.splatgames.aether.xini.syntax.view.script.declaration;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ExternCapabilityDeclView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExternCapabilityDeclViewTest {

    /**
     * Reads the capability name and its plain-string arguments.
     */
    @Test
    @DisplayName("ExternCapabilityDeclView exposes a named environment capability")
    void exposesComponents() {
        final ExternCapabilityDeclView view = ScriptViewTest.documentView(
                "script { @allow extern env(\"HOME\", \"PATH\"); }\n", ExternCapabilityDeclView.TYPE);

        assertThat(view.attributes()).hasSize(1);
        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("env");
            assertThat(token.range().start()).isEqualTo(23);
            assertThat(token.range().end()).isEqualTo(26);
        });
        assertThat(view.arguments()).extracting(token -> token.text()).containsExactly("\"HOME\"", "\"PATH\"");
        assertThat(view.arguments()).extracting(token -> token.range().start()).containsExactly(27, 35);
        assertThat(view.arguments()).isUnmodifiable();
    }

    /**
     * Returns an empty argument list for an argument-free capability.
     */
    @Test
    @DisplayName("ExternCapabilityDeclView exposes an argument-free capability")
    void exposesArgumentFreeCapability() {
        final ExternCapabilityDeclView view = ScriptViewTest.documentView(
                "script { extern clock; }\n", ExternCapabilityDeclView.TYPE);

        assertThat(view.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("clock");
        assertThat(view.arguments()).isEmpty();
    }
}
