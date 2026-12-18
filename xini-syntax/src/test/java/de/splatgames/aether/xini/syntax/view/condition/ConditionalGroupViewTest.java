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

package de.splatgames.aether.xini.syntax.view.condition;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies conditional group access and recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalGroupViewTest {

    @Test
    @DisplayName("group accessors retain branches and a closing directive")
    void accessesClosedGroup() {
        final ConditionalGroupView group = group("#if SECRET\na = 1\n#else\na = 2\n#endif\n");

        assertThat(group.branches()).hasSize(2);
        assertThat(group.endif()).isNotNull();
        assertThat(group.isClosed()).isTrue();
        assertThat(group.isWellFormed()).isTrue();
        assertThat(group.toString()).doesNotContain("SECRET").contains("CONDITIONAL_GROUP");
        assertThatThrownBy(() -> group.branches().add(group.branches().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("an unclosed recovered group is inspectable but not well formed")
    void accessesRecoveredGroup() {
        final ConditionalGroupView group = group("#if A\na = 1\n");

        assertThat(group.branches()).hasSize(1);
        assertThat(group.endif()).isNull();
        assertThat(group.isClosed()).isFalse();
        assertThat(group.isWellFormed()).isFalse();
    }

    @Test
    @DisplayName("group construction rejects null and another node kind")
    void validatesKind() {
        assertThatThrownBy(() -> new ConditionalGroupView(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConditionalGroupView(file("a = 1\n").syntax()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("a = 1");
    }

    /**
     * Parses and returns the first root-level conditional group.
     *
     * @param source complete source text
     * @return first conditional group
     */
    @NotNull
    static ConditionalGroupView group(@NotNull final String source) {
        final FileView file = file(source);
        final HeaderView header = file.header();
        return header != null && !header.conditionalGroups().isEmpty()
                ? header.conditionalGroups().getFirst() : file.rootSection().conditionalGroups().getFirst();
    }

    /**
     * Parses XINI text and wraps its file root.
     *
     * @param source complete source text
     * @return file view
     */
    @NotNull
    static FileView file(@NotNull final String source) {
        return new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", source))).tree().root());
    }
}
