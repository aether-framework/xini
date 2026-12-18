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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link ForExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("ForExprView exposes its direct syntax components")
    void exposesComponents() {
        final ForExprView view = ScriptViewTest.view("for x in 1 ..= 9 { x }", ForExprView.TYPE);
        assertThat(view.pattern()).isNotNull();
        assertThat(view.iterable()).isNull();
        assertThat(view.rangeExpression()).isNotNull();
        assertThat(view.range()).isEqualTo(view.syntax().range());
        assertThat(view.body()).isNotNull();
    }

    /**
     * Distinguishes a block-valued iterable from the final loop body.
     */
    @Test
    @DisplayName("ForExprView preserves both block-valued iterable and body slots")
    void distinguishesBlockIterableFromBody() {
        final ForExprView view = ScriptViewTest.view("for x in { values } { x }", ForExprView.TYPE);
        final ExprView iterable = view.iterable();
        final BlockExprView body = view.body();

        assertThat(iterable).isInstanceOf(BlockExprView.class);
        assertThat(body).isNotNull();
        assertThat(iterable.syntax().range().end()).isLessThan(body.syntax().range().start());
    }
}
