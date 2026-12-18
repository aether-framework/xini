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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies section-path segment and recovery access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionPathViewTest {

    @Test
    @DisplayName("section paths retain segment spelling and reject malformed shapes")
    void exposesPathForms() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(
                "test.xini", "[a.\"b\".'c']\n[a..b]\n[.a]\n[a.]\n[\"\"]\n[]\n[[a]]\n"))).tree().root());
        final SectionPathView path = file.sections().getFirst().path();

        assertThat(path.segments()).extracting(token -> token.text()).containsExactly("a", "\"b\"", "'c'");
        assertThat(path.isWellFormed()).isTrue();
        assertThat(file.sections().subList(1, 5)).extracting(SectionView::path)
                .extracting(SectionPathView::isWellFormed).containsOnly(false);
        assertThat(file.sections().get(5).path()).isNull();
        assertThat(file.sections().get(6).path()).isNull();
        assertThat(path.toString()).doesNotContain("\"b\"");
    }

    @Test
    @DisplayName("section-path descriptors reject section nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "[private]\n"))).tree().root());
        final SectionView section = file.sections().getFirst();

        assertThat(SectionPathView.TYPE.cast(section.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new SectionPathView(section.syntax()))
                .withMessageNotContaining("private");
    }
}
