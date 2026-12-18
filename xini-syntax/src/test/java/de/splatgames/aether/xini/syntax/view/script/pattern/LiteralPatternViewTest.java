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

package de.splatgames.aether.xini.syntax.view.script.pattern;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link LiteralPatternView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiteralPatternViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("LiteralPatternView exposes its direct syntax components")
    void exposesComponents() {
        final LiteralPatternView view = ScriptViewTest.view("match x { -1 => 1 }", LiteralPatternView.TYPE);
        assertThat(view.token()).isNotNull().extracting(token -> token.text()).isEqualTo("1");
        assertThat(view.isNegative()).isTrue();
    }
}
