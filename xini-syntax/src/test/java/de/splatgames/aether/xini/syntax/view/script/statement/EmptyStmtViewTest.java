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

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the marker-only {@link EmptyStmtView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EmptyStmtViewTest {

    /**
     * Wraps the direct semicolon range of an empty statement.
     */
    @Test
    @DisplayName("EmptyStmtView wraps one direct semicolon")
    void exposesRange() {
        final EmptyStmtView view = ScriptViewTest.view("; tail", EmptyStmtView.TYPE);

        assertThat(view.syntax().range().start()).isEqualTo(7);
        assertThat(view.syntax().range().end()).isEqualTo(8);
    }
}
