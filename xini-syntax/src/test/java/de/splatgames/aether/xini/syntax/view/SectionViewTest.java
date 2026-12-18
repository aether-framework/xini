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
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies typed access to root and ordinary sections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionViewTest {

    @Test
    @DisplayName("XINI sections expose modifiers and nested paths")
    void exposesXiniSectionForms() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "root = 0\nsecret [app.\"database\"]\nkey = 1\n"))).tree().root());
        final SectionView root = file.rootSection();
        final SectionView section = file.sections().getFirst();

        assertThat(root.modifiers()).isEmpty();
        assertThat(root.path()).isNull();
        assertThat(section.name()).isNull();
        assertThat(section.modifiers()).extracting(ModifierView::name).containsExactly("secret");
        assertThat(section.path().segments()).extracting(token -> token.text())
                .containsExactly("app", "\"database\"");
        assertThat(section.entries()).hasSize(1);
    }

    @Test
    @DisplayName("root and named sections expose body directives in file order")
    void exposesBodyDirectives() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "value = 1\n#region root\n[s]\n#region named\n"))).tree().root());
        final SectionView root = file.rootSection();
        final SectionView section = file.sections().getFirst();

        assertThat(root.directives()).extracting(directive -> directive.keyword().text()).containsExactly("#region");
        assertThat(section.directives()).extracting(directive -> directive.keyword().text())
                .containsExactly("#region");
        assertThat(root.directives()).isNotSameAs(root.directives());
        assertThat(section.directives()).isNotSameAs(section.directives());
    }

    @Test
    @DisplayName("section groups are direct children and do not leak their directives")
    void exposesConditionalGroups() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "[s]\n#if A\nvalue = 1\n#endif\n"))).tree().root());
        final SectionView section = file.sections().getFirst();

        assertThat(section.conditionalGroups()).hasSize(1).isNotSameAs(section.conditionalGroups());
        assertThat(section.directives()).isEmpty();
    }

    @Test
    @DisplayName("sections without directives return fresh empty lists")
    void absentDirectivesAreFresh() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "value = 1\n"))).tree().root());

        assertThat(file.rootSection().directives()).isEmpty();
        assertThat(file.rootSection().directives()).isNotSameAs(file.rootSection().directives());
    }

    @Test
    @DisplayName("root-section modifiers are fresh when no header is present")
    void absentRootModifiersAreFresh() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "root = 1\n"))).tree().root());
        final SectionView root = file.rootSection();

        assertThat(root.modifiers()).isEmpty();
        assertThat(root.modifiers()).isNotSameAs(root.modifiers());
    }

    @Test
    @DisplayName("sections expose direct script items in document order")
    void exposesScriptItems() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "fn first() = 1\ncheck valid = true\nscript { }\nfn second() = 2\n")))
                .tree().root());
        final SectionView root = file.rootSection();

        assertThat(root.functions()).extracting(FunctionItemView::name).containsExactly("first", "second");
        assertThat(root.checks()).extracting(CheckItemView::name).containsExactly("valid");
        assertThat(root.scriptBlocks()).hasSize(1);
        assertThat(root.functions()).isNotSameAs(root.functions());
    }

    @Test
    @DisplayName("root and named sections expose direct unit declarations in document order")
    void exposesUnitDeclarations() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "unit A { a = 1 }\nunit B { b = 1 }\n[s]\nunit C { c = 1 }\n")))
                .tree().root());
        final SectionView root = file.rootSection();
        final SectionView named = file.sections().getFirst();

        assertThat(root.unitDeclarations()).extracting(UnitDeclarationView::name).containsExactly("A", "B");
        assertThat(named.unitDeclarations()).extracting(UnitDeclarationView::name).containsExactly("C");
        assertThat(root.unitDeclarations()).isNotSameAs(root.unitDeclarations());
        assertThat(named.unitDeclarations()).isNotSameAs(named.unitDeclarations());
    }

    @Test
    @DisplayName("sections without unit declarations return fresh empty lists")
    void absentUnitDeclarationsAreFresh() {
        final SectionView root = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "value = 1\n"))).tree().root()).rootSection();

        assertThat(root.unitDeclarations()).isEmpty();
        assertThat(root.unitDeclarations()).isNotSameAs(root.unitDeclarations());
    }

    @Test
    @DisplayName("root and named sections expose names and valid entries totally")
    void exposesSectionForms() {
        final FileView file = new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(
                SourceText.of("test.ini", "root=1\n[]\n[s]\nk=2\n"))).tree().root());
        final SectionView root = file.rootSection();
        final SectionView empty = file.sections().get(0);
        final SectionView named = file.sections().get(1);

        assertThat(root.isRoot()).isTrue();
        assertThat(root.nameToken()).isNull();
        assertThat(root.entries()).hasSize(1);
        assertThat(empty.isRoot()).isFalse();
        assertThat(empty.name()).isNull();
        assertThat(named.name()).isEqualTo("s");
        assertThat(named.entries()).extracting(EntryView::key).containsExactly("k");
        assertThat(SectionView.TYPE.cast(named.syntax())).isEqualTo(named);
    }
}
