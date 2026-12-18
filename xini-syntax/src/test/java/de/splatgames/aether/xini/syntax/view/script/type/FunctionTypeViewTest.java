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

package de.splatgames.aether.xini.syntax.view.script.type;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link FunctionTypeView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FunctionTypeViewTest {

    /**
     * Separates parameter types from an explicit return type.
     */
    @Test
    @DisplayName("FunctionTypeView exposes parameters and return type")
    void exposesComponents() {
        final FunctionTypeView view = ScriptViewTest.documentView(
                "fn f(callback: fn(int, string) -> bool?) = callback\n", FunctionTypeView.TYPE);

        assertThat(view.parameters()).hasSize(2).allSatisfy(parameter ->
                assertThat(parameter).isInstanceOf(NamedTypeView.class));
        assertThat(view.parameters()).isUnmodifiable();
        assertThat(view.returnType()).isInstanceOf(NamedTypeView.class).satisfies(type ->
                assertThat(type.optionalMarks()).isEqualTo(1));
        assertThat(view.optionalMarks()).isZero();
        assertThat(view.syntax().range().start()).isEqualTo(15);
        assertThat(view.syntax().range().end()).isEqualTo(39);
    }

    /**
     * Applies direct optional markers only to a function type without an arrow.
     */
    @Test
    @DisplayName("FunctionTypeView exposes direct optional markers without a return arrow")
    void exposesOptionalFunctionType() {
        final FunctionTypeView view = ScriptViewTest.documentView("fn f(callback: fn(int)? ?) = callback\n",
                FunctionTypeView.TYPE);

        assertThat(view.parameters()).hasSize(1);
        assertThat(view.returnType()).isNull();
        assertThat(view.optionalMarks()).isEqualTo(2);
    }
}
