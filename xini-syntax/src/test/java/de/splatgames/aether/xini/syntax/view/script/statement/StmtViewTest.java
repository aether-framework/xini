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

package de.splatgames.aether.xini.syntax.view.script.statement;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the closed statement-view descriptor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StmtViewTest {

    /**
     * Verifies that the union accepts exactly the script statement kind set.
     */
    @Test
    @DisplayName("the statement union accepts exactly the declared script statement kinds")
    void unionMatchesKindSet() {
        for (final XiniKind kind : XiniKind.values()) {
            assertThat(StmtView.TYPE.accepts(kind.kind()))
                    .as(kind.name())
                    .isEqualTo(XiniKindSets.SCRIPT_STATEMENTS.contains(kind.kind()));
        }
    }

    /**
     * Reports recovery from the wrapped statement subtree.
     */
    @Test
    @DisplayName("statement views report recovery without exposing source text")
    void reportsRecovery() {
        final StmtView valid = ScriptViewTest.view("let private_name = 1; private_name", LetStmtView.TYPE);
        final StmtView invalid = ScriptViewTest.view("let private_name =; private_name", LetStmtView.TYPE);

        assertThat(valid.isWellFormed()).isTrue();
        assertThat(invalid.isWellFormed()).isFalse();
        assertThat(valid.toString()).doesNotContain("private_name");
    }
}
