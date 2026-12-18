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
 * Verifies qualified, generic and optional type-reference access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeReferenceViewTest {

    @Test
    @DisplayName("qualifiers, arguments and optional markers retain structure")
    void exposesReferenceStructure() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(
                "test.xini", "p: app.base::Map<string, List<u16>>?? = 1\n"))).tree().root());
        final TypeReferenceView type = file.rootSection().entries().getFirst().type().type();

        assertThat(type.qualifier()).extracting(token -> token.text()).containsExactly("app", "base");
        assertThat(type.nameToken().text()).isEqualTo("Map");
        assertThat(type.name()).isEqualTo("Map");
        assertThat(type.hasArguments()).isTrue();
        assertThat(type.arguments()).extracting(TypeReferenceView::name).containsExactly("string", "List");
        assertThat(type.arguments().get(1).arguments()).extracting(TypeReferenceView::name).containsExactly("u16");
        assertThat(type.optionalMarks()).isEqualTo(2);
        assertThat(type.toString()).doesNotContain("Map");
    }

    @Test
    @DisplayName("absent qualifiers and arguments return fresh empty lists")
    void absentComponentsAreFresh() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "p: int = 1\n"))).tree().root());
        final TypeReferenceView type = file.rootSection().entries().getFirst().type().type();

        assertThat(type.qualifier()).isEmpty();
        assertThat(type.qualifier()).isNotSameAs(type.qualifier());
        assertThat(type.arguments()).isEmpty();
        assertThat(type.arguments()).isNotSameAs(type.arguments());
    }

    @Test
    @DisplayName("type-reference descriptors reject annotation nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "private: int\n"))).tree().root());
        final TypeAnnotationView annotation = file.rootSection().entries().getFirst().type();

        assertThat(TypeReferenceView.TYPE.cast(annotation.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeReferenceView(annotation.syntax()))
                .withMessageNotContaining("private");
    }
}
