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
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.EmptyStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.ExprStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link BlockExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BlockExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("BlockExprView exposes its direct syntax components")
    void exposesComponents() {
        final BlockExprView tail = ScriptViewTest.view("{ 1 }", BlockExprView.TYPE);
        final BlockExprView statement = ScriptViewTest.view(
                "{ let x = 1; x += 1; x; ; }", BlockExprView.TYPE);

        assertThat(tail.tail()).isInstanceOf(LiteralExprView.class);
        assertThat(tail.statements()).isEmpty();
        assertThat(statement.tail()).isNull();
        assertThat(statement.statements()).extracting(Object::getClass).containsExactly(
                LetStmtView.class, AssignStmtView.class, ExprStmtView.class, EmptyStmtView.class);
        assertThat(statement.statements()).isUnmodifiable();
    }
}
