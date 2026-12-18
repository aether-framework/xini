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
 * Verifies accessors of {@link AttributeView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AttributeViewTest {

    /**
     * Reads the name and plain-string arguments from representative syntax.
     */
    @Test
    @DisplayName("AttributeView exposes direct name and string argument tokens")
    void exposesComponents() {
        final AttributeView view = ScriptViewTest.documentView(
                "script { @allow(\"A\", \"B\") fn f() = 1; }\n", AttributeView.TYPE);

        assertThat(view.nameToken()).isNotNull().satisfies(token -> {
            assertThat(token.text()).isEqualTo("allow");
            assertThat(token.range().start()).isEqualTo(10);
            assertThat(token.range().end()).isEqualTo(15);
        });
        assertThat(view.arguments()).extracting(token -> token.text()).containsExactly("\"A\"", "\"B\"");
        assertThat(view.arguments()).extracting(token -> token.range().start()).containsExactly(16, 21);
        assertThat(view.arguments()).isUnmodifiable();
    }

    /**
     * Returns a shorter argument list when recovery wraps a non-plain string.
     */
    @Test
    @DisplayName("AttributeView skips malformed argument recovery nodes")
    void recoversMissingComponents() {
        final AttributeView view = ScriptViewTest.documentView(
                "script { @allow('A') fn f() = 1; }\n", AttributeView.TYPE);

        assertThat(view.nameToken()).isNotNull().extracting(token -> token.text()).isEqualTo("allow");
        assertThat(view.arguments()).isEmpty();
    }
}
