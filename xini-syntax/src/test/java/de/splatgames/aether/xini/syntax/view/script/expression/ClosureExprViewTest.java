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

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ClosureExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ClosureExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("ClosureExprView exposes its direct syntax components")
    void exposesComponents() {
        final ClosureExprView view = ScriptViewTest.view("|x: T| -> (int, int) { x }", ClosureExprView.TYPE);
        final ClosureExprView named = ScriptViewTest.view("|x: T| -> R { x }", ClosureExprView.TYPE);

        assertThat(view.parameters()).hasSize(1);
        assertThat(view.returnType()).isInstanceOf(TupleTypeView.class);
        assertThat(named.returnType()).isInstanceOf(NamedTypeView.class).satisfies(type -> {
            final NamedTypeView namedType = (NamedTypeView) type;
            assertThat(namedType.reference().syntax()).isSameAs(namedType.syntax());
        });
        assertThat(view.body()).isInstanceOf(BlockExprView.class);
    }
}
