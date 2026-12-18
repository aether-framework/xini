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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the closed expression-view descriptor and source-text-free descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExprViewTest {

    /**
     * Verifies that the union accepts exactly the script expression kind set.
     */
    @Test
    @DisplayName("the expression union accepts exactly the declared script expression kinds")
    void unionMatchesKindSet() {
        for (final XiniKind kind : XiniKind.values()) {
            assertThat(ExprView.TYPE.accepts(kind.kind()))
                    .as(kind.name())
                    .isEqualTo(XiniKindSets.SCRIPT_EXPRESSIONS.contains(kind.kind()));
        }
    }

    /**
     * Verifies recovery status and bounded descriptions on representative expressions.
     */
    @Test
    @DisplayName("expression views report recovery and never describe source text")
    void recoveryAndDescriptions() {
        final BinaryExprView valid = ScriptViewTest.view("secret_name + 1", BinaryExprView.TYPE);
        final BinaryExprView invalid = ScriptViewTest.view("secret_name +", BinaryExprView.TYPE);

        assertThat(valid.isWellFormed()).isTrue();
        assertThat(invalid.isWellFormed()).isFalse();
        assertThat(valid.toString()).startsWith("BinaryExprView[BINARY_EXPR@").doesNotContain("secret_name");
    }
}

