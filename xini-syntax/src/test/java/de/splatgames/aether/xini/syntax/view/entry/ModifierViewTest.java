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
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies contextual modifier access and recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierViewTest {

    @Test
    @DisplayName("known, repeated and recovered modifiers remain distinguishable")
    void exposesModifierForms() {
        final FileView file = file("secret secret x = 1\nraed-only y = 2\ndeprecated z = 3\n");
        final ModifierView first = file.rootSection().entries().get(0).modifiers().get(0);
        final ModifierView repeated = file.rootSection().entries().get(0).modifiers().get(1);
        final ModifierView unknown = file.rootSection().entries().get(1).modifiers().getFirst();
        final ModifierView malformed = file.rootSection().entries().get(2).modifiers().getFirst();

        assertThat(first.name()).isEqualTo("secret");
        assertThat(first.nameToken()).isNotNull();
        assertThat(first.keyword()).isEqualTo(XiniKind.SECRET);
        assertThat(first.hasArguments()).isFalse();
        assertThat(first.arguments()).isEmpty();
        assertThat(first.isWellFormed()).isTrue();
        assertThat(repeated.isWellFormed()).isTrue();
        assertThat(unknown.keyword()).isNull();
        assertThat(unknown.isWellFormed()).isFalse();
        assertThat(malformed.isWellFormed()).isFalse();
        assertThat(first.toString()).isEqualTo("ModifierView[MODIFIER@0..6]");
    }

    @Test
    @DisplayName("foreign nodes are rejected without revealing their source text")
    void rejectsForeignNodes() {
        final EntryView entry = file("private-value = 1\n").rootSection().entries().getFirst();

        assertThat(ModifierView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new ModifierView(entry.syntax()))
                .withMessageNotContaining("private-value");
    }

    /**
     * Parses XINI text into its typed file view.
     *
     * @param text source text
     * @return parsed file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", text))).tree().root());
    }
}
