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

package de.splatgames.aether.xini.syntax.view;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies typed access to directive header nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeaderViewTest {

    @Test
    @DisplayName("header directives preserve file order and recovered forms")
    void exposesDirectivesInFileOrder() {
        final FileView file = file("#define A\n#include 'a'\n#pragma once\nvalue = 1\n");
        final HeaderView header = file.header();

        assertThat(header).isNotNull();
        assertThat(header.directives()).extracting(directive -> directive.keyword().text())
                .containsExactly("#define", "#include", "#pragma");
        assertThat(header.directives()).isNotSameAs(header.directives());
        assertThat(header).hasToString("HeaderView[HEADER@0..35]");
        assertThat(HeaderView.TYPE.cast(header.syntax())).isEqualTo(header);
    }

    @Test
    @DisplayName("header groups are direct children and do not leak their directives")
    void exposesConditionalGroups() {
        final HeaderView header = file("#if A\n#endif\n").header();

        assertThat(header).isNotNull();
        assertThat(header.conditionalGroups()).hasSize(1).isNotSameAs(header.conditionalGroups());
        assertThat(header.directives()).isEmpty();
    }

    @Test
    @DisplayName("files without leading directives have no header")
    void omitsEmptyHeader() {
        final FileView file = file("; comment\nvalue = 1\n");

        assertThat(file.header()).isNull();
        assertThat(HeaderView.TYPE.cast(file.syntax())).isNull();
    }

    @Test
    @DisplayName("header construction validates null and foreign nodes")
    void validatesConstruction() {
        final FileView file = file("private-value = marker\n");

        assertThatNullPointerException().isThrownBy(() -> new HeaderView(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new HeaderView(file.syntax()))
                .withMessage("expected HEADER, got FILE at 0..23")
                .withMessageNotContaining("private-value")
                .withMessageNotContaining("marker");
    }

    /**
     * Parses XINI text and wraps its file root.
     *
     * @param text complete source text
     * @return the file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", text))).tree().root());
    }
}
