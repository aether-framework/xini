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
 * Verifies accessors of {@link ParenTypeView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParenTypeViewTest {

    /**
     * Reads the parenthesized inner type and optional markers.
     */
    @Test
    @DisplayName("ParenTypeView exposes its inner type and optional markers")
    void exposesComponents() {
        final ParenTypeView view = ScriptViewTest.documentView("fn f(x: (int)?) = x\n", ParenTypeView.TYPE);

        assertThat(view.inner()).isInstanceOf(NamedTypeView.class);
        assertThat(view.optionalMarks()).isEqualTo(1);
        assertThat(view.syntax().range().start()).isEqualTo(8);
        assertThat(view.syntax().range().end()).isEqualTo(14);
    }

    /**
     * Returns null when the inner type is represented by recovery.
     */
    @Test
    @DisplayName("ParenTypeView returns null for a recovered inner type")
    void recoversMissingInner() {
        final ParenTypeView view = ScriptViewTest.documentView("fn f(x: (!)) = x\n", ParenTypeView.TYPE);

        assertThat(view.inner()).isNull();
    }
}
