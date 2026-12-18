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
 * Verifies accessors of {@link StructPatternView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructPatternViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("StructPatternView exposes its direct syntax components")
    void exposesComponents() {
        final StructPatternView view = ScriptViewTest.view(
                "match x { Point { x, .. } => 1 }", StructPatternView.TYPE);
        assertThat(view.name()).isNotNull();
        assertThat(view.fields()).hasSize(1);
        assertThat(view.hasRest()).isTrue();
    }
}
