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
 * Verifies key-path segment and recovery access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyPathViewTest {

    @Test
    @DisplayName("segments retain spelling and malformed paths remain observable")
    void exposesPathForms() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(
                "test.xini", "a.\"b\".'c' = 1\na..b = 2\n.a = 3\na. = 4\n\"\" = 5\n"))).tree().root());
        final KeyPathView path = file.rootSection().entries().get(0).keyPath();

        assertThat(path.segments()).extracting(token -> token.text()).containsExactly("a", "\"b\"", "'c'");
        assertThat(path.isWellFormed()).isTrue();
        assertThat(file.rootSection().entries()).extracting(EntryView::keyPath)
                .extracting(KeyPathView::isWellFormed)
                .containsExactly(true, false, false, false, false);
        assertThat(path.toString()).doesNotContain("\"b\"");
    }

    @Test
    @DisplayName("key-path descriptors reject entry nodes")
    void rejectsForeignNodes() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "hidden = 1\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(KeyPathView.TYPE.cast(entry.syntax())).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyPathView(entry.syntax()))
                .withMessageNotContaining("hidden");
    }
}
