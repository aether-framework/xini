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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies computed-value delimiter and body access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ComputedValueViewTest {

    /**
     * Covers closed, empty and unterminated computed values.
     */
    @Test
    @DisplayName("computed value views expose delimiters and opaque bodies")
    void exposesRecoveredForms() {
        final FileView file = file("a = ${ 1 + 2 }\nb = ${ }\nc = ${ 3");
        final ComputedValueView closed = value(file, 0);
        final ComputedValueView empty = value(file, 1);
        final ComputedValueView open = value(file, 2);

        assertThat(closed.open()).isNotNull();
        assertThat(closed.body().sourceText()).isEqualTo("1 + 2");
        assertThat(closed.close()).isNotNull();
        assertThat(closed.isClosed()).isTrue();
        assertThat(empty.body().isEmpty()).isTrue();
        assertThat(empty.body().sourceText()).isEmpty();
        assertThat(open.isClosed()).isFalse();
        assertThat(open.toString()).doesNotContain("1 + 2");
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ComputedValueView(file.rootSection().entries().getFirst().syntax()))
                .withMessageNotContaining("1 + 2");
    }

    /**
     * Extracts one computed value by entry index.
     *
     * @param file parsed file
     * @param index entry index
     * @return computed value view
     */
    @NotNull
    private static ComputedValueView value(@NotNull final FileView file, final int index) {
        return (ComputedValueView) file.rootSection().entries().get(index).value();
    }

    /**
     * Parses one XINI source into a file view.
     *
     * @param text source text
     * @return parsed file
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
    }
}
