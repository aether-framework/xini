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
 * Verifies accessors of {@link TupleTypeView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TupleTypeViewTest {

    /**
     * Reads tuple elements and optional markers.
     */
    @Test
    @DisplayName("TupleTypeView exposes element types and optional markers")
    void exposesComponents() {
        final TupleTypeView view = ScriptViewTest.documentView(
                "fn f(x: (int, string)? ?) = x\n", TupleTypeView.TYPE);

        assertThat(view.elements()).hasSize(2).allSatisfy(element ->
                assertThat(element).isInstanceOf(NamedTypeView.class));
        assertThat(view.elements()).isUnmodifiable();
        assertThat(view.isUnit()).isFalse();
        assertThat(view.optionalMarks()).isEqualTo(2);
        assertThat(view.syntax().range().start()).isEqualTo(8);
        assertThat(view.syntax().range().end()).isEqualTo(24);
    }

    /**
     * Identifies the error-free empty tuple as the unit type.
     */
    @Test
    @DisplayName("TupleTypeView identifies the unit type")
    void identifiesUnit() {
        final TupleTypeView view = ScriptViewTest.documentView("fn f(x: ()) = x\n", TupleTypeView.TYPE);

        assertThat(view.elements()).isEmpty();
        assertThat(view.isUnit()).isTrue();
        assertThat(view.optionalMarks()).isZero();
    }
}
