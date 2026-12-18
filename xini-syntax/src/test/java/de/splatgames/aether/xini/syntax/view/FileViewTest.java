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
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies typed access to file nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileViewTest {

    @Test
    @DisplayName("root and ordinary sections are returned separately in file order")
    void separatesSections() {
        final FileView file = file("a=1\n[x]\nb=2\n[y]\nc=3\n");

        assertThat(file.rootSection().entries()).hasSize(1);
        assertThat(file.sections()).extracting(SectionView::name).containsExactly("x", "y");
        assertThat(file.toString()).startsWith("FileView[FILE@0..").doesNotContain("a=1");
    }

    @Test
    @DisplayName("XINI files expose an optional leading directive header")
    void exposesOptionalHeader() {
        final FileView withHeader = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "#define A\nvalue = 1\n"))).tree().root());
        final FileView withoutHeader = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "value = 1\n"))).tree().root());

        assertThat(withHeader.header()).isNotNull();
        assertThat(withHeader.header().directives()).hasSize(1);
        assertThat(withoutHeader.header()).isNull();
    }

    @Test
    @DisplayName("recovered view forms remain total and descriptions contain no source text")
    void exposesRecoveredFormsWithoutSourceText() {
        final FileView file = file("a=secret\n[s\n[");
        final SectionView root = file.rootSection();
        final EntryView entry = root.entries().getFirst();
        final SectionView named = file.sections().getFirst();
        final SectionView empty = file.sections().get(1);

        assertThat(named.name()).isEqualTo("s");
        assertThat(empty.name()).isNull();
        assertThat(entry.value()).isInstanceOf(PlainValueView.class);
        assertThat(file).hasToString("FileView[FILE@0..13]");
        assertThat(root).hasToString("SectionView[ROOT_SECTION@0..8]");
        assertThat(entry).hasToString("EntryView[ENTRY@0..8]");
        assertThat(entry.value()).hasToString("PlainValueView[PLAIN_VALUE@2..8]");
        assertThat(named).hasToString("SectionView[SECTION@9..11]");
        assertThat(file.toString()).doesNotContain("secret");
    }

    @Test
    @DisplayName("foreign node rejection and descriptor casting reveal no source text")
    void rejectsForeignKindWithoutText() {
        final FileView file = file("secret-value=marker\n[s]\n");
        final SectionView section = file.sections().get(0);

        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(FileView.TYPE.cast(section.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new FileView(section.syntax()))
                .withMessage("expected FILE, got SECTION at 20..23")
                .withMessageNotContaining("marker");
        assertThatIllegalArgumentException().isThrownBy(() -> new SectionView(file.syntax()))
                .withMessageContaining("expected ROOT_SECTION or SECTION")
                .withMessageNotContaining("marker");
        assertThatIllegalArgumentException().isThrownBy(() -> new EntryView(file.syntax()))
                .withMessageContaining("expected ENTRY")
                .withMessageNotContaining("marker");
        assertThatIllegalArgumentException().isThrownBy(() -> new PlainValueView(entry.syntax()))
                .withMessageContaining("expected PLAIN_VALUE")
                .withMessageNotContaining("marker");
    }

    /**
     * Parses text and wraps its file root.
     *
     * @param text complete source text
     * @return the file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.ini().parse(
                SourceUnit.standalone(SourceText.of("test.ini", text))).tree().root());
    }
}
