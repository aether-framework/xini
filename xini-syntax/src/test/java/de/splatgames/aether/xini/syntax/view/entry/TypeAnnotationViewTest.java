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

package de.splatgames.aether.xini.syntax.view.entry;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies type-annotation access across accepted and recovered syntax.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeAnnotationViewTest {

    @Test
    @DisplayName("accepted and recovered annotations report structural well-formedness")
    void exposesAnnotationForms() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(
                "test.xini", "a: int??\nb:\nc: List<int\nd: int[]\ne: List<>\nf: Map<string,>\n"))).tree().root());
        final TypeAnnotationView accepted = file.rootSection().entries().get(0).type();

        assertThat(accepted.type()).isNotNull();
        assertThat(accepted.type().name()).isEqualTo("int");
        assertThat(accepted.isWellFormed()).isTrue();
        assertThat(file.rootSection().entries()).extracting(EntryView::type)
                .extracting(TypeAnnotationView::isWellFormed)
                .containsExactly(true, false, false, false, false, false);
        assertThat(accepted.toString()).doesNotContain("int");
    }

    @Test
    @DisplayName("annotation descriptors reject entry nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "hidden: int\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(TypeAnnotationView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeAnnotationView(entry.syntax()))
                .withMessageNotContaining("hidden");
    }
}
