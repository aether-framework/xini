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

package de.splatgames.aether.xini.syntax.view.unit;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies total typed access to unit declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitDeclarationViewTest {

    @Test
    @DisplayName("a complete declaration exposes its name, base type and ordered entries")
    void exposesACompleteDeclaration() {
        final UnitDeclarationView unit = unit("unit Ticks: long { t = 1, sec = 20t }");

        assertThat(unit.nameToken().text()).isEqualTo("Ticks");
        assertThat(unit.name()).isEqualTo("Ticks");
        assertThat(unit.isPublic()).isFalse();
        assertThat(unit.baseType().type().name()).isEqualTo("long");
        assertThat(unit.entries()).extracting(UnitEntryView::name).containsExactly("t", "sec");
        assertThat(unit.entries()).extracting(UnitEntryView::factor).containsExactly("1", "20t");
        assertThat(unit.isClosed()).isTrue();
        assertThat(unit.isWellFormed()).isTrue();
        assertThat(unit.toString()).isEqualTo("UnitDeclarationView[UNIT_DECLARATION@0..37]");
    }

    @Test
    @DisplayName("public and modified declarations expose their retained prefix")
    void exposesPublicAndModifiedForms() {
        final UnitDeclarationView published = unit("pub unit Health { hp = 1 }");
        final UnitDeclarationView modified = unit("secret unit T { t = 1 }");

        assertThat(published.isPublic()).isTrue();
        assertThat(published.baseType()).isNull();
        assertThat(modified.modifiers()).extracting(ModifierView::name).containsExactly("secret");
        assertThat(modified.isWellFormed()).isTrue();
    }

    @Test
    @DisplayName("recovered declarations expose available parts without throwing")
    void recoveredFormsAreTotal() {
        final List<UnitDeclarationView> units = List.of(
                unit("unit T:"), unit("unit 2x { }"), unit("unit T {"), unit("unit T { t = 1 ]"),
                unit("unit T { t2 = 1 }"), unit("unit T { t = }"), unit("unit T { t = 1 } x"));

        assertThat(units.get(0).baseType()).isNotNull();
        assertThat(units.get(0).baseType().isWellFormed()).isFalse();
        assertThat(units.get(0).entries()).isEmpty();
        assertThat(units.get(0).isClosed()).isFalse();
        assertThat(units.get(1).name()).isNull();
        assertThat(units.get(2).isClosed()).isFalse();
        assertThat(units.get(3).isClosed()).isFalse();
        assertThat(units.get(4).entries().getFirst().name()).isNull();
        assertThat(units.get(4).entries().getFirst().factor()).isEqualTo("1");
        assertThat(units.get(5).entries().getFirst().factor()).isNull();
        assertThat(units).noneMatch(UnitDeclarationView::isWellFormed);
    }

    @Test
    @DisplayName("placement diagnostics do not make declaration syntax malformed")
    void placementDoesNotChangeWellFormedness() {
        final XiniParse parse = XiniLanguage.xini().parse(unitSource("[a]\nunit T { t = 1 }"));
        final UnitDeclarationView unit = new FileView(parse.tree().root()).sections().getFirst()
                .unitDeclarations().getFirst();

        assertThat(parse.diagnostics()).hasSize(1);
        assertThat(unit.isWellFormed()).isTrue();
    }

    @Test
    @DisplayName("declaration lists are fresh and unmodifiable")
    void returnedListsAreFreshAndUnmodifiable() {
        final UnitDeclarationView unit = unit("secret unit T { t = 1 }");

        assertThat(unit.modifiers()).isNotSameAs(unit.modifiers());
        assertThat(unit.entries()).isNotSameAs(unit.entries());
        assertThatThrownBy(() -> unit.modifiers().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> unit.entries().clear()).isInstanceOf(UnsupportedOperationException.class);
        final UnitDeclarationView absent = unit("unit T:");
        assertThat(absent.entries()).isNotSameAs(absent.entries());
    }

    @Test
    @DisplayName("the constructor rejects null and another node kind without source text")
    void constructorValidatesKindWithoutSourceText() {
        final XiniParse parse = XiniLanguage.xini().parse(unitSource("secret marker = value"));

        assertThatThrownBy(() -> new UnitDeclarationView(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new UnitDeclarationView(parse.tree().root()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNIT_DECLARATION")
                .hasMessageContaining("FILE")
                .hasMessageNotContaining("secret")
                .hasMessageNotContaining("marker")
                .hasMessageNotContaining("value");
    }

    /**
     * Parses one declaration and returns its root-section view.
     *
     * @param text complete declaration text
     * @return parsed declaration view
     */
    @NotNull
    private static UnitDeclarationView unit(@NotNull final String text) {
        final XiniParse parse = XiniLanguage.xini().parse(unitSource(text));
        return new FileView(parse.tree().root()).rootSection().unitDeclarations().getFirst();
    }

    /**
     * Creates one named standalone source unit.
     *
     * @param text complete source text
     * @return source unit
     */
    @NotNull
    private static SourceUnit unitSource(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.xini", text));
    }
}
