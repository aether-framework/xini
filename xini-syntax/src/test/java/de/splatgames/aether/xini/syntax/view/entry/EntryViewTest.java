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
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies typed access to entry node shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryViewTest {

    @Test
    @DisplayName("key, delimiter and value remain independently observable")
    void exposesEntryShapes() {
        final FileView file = new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(
                SourceText.of("test.ini", "flag\nempty=\n=value\nfull=text\n"))).tree().root());
        final EntryView flag = file.rootSection().entries().get(0);
        final EntryView empty = file.rootSection().entries().get(1);
        final EntryView keyless = file.rootSection().entries().get(2);
        final EntryView full = file.rootSection().entries().get(3);

        assertThat(flag.key()).isEqualTo("flag");
        assertThat(flag.hasDelimiter()).isFalse();
        assertThat(empty.hasDelimiter()).isTrue();
        assertThat(empty.value()).isNull();
        assertThat(keyless.keyToken()).isNull();
        assertThat(keyless.delimiter().text()).isEqualTo("=");
        assertThat(full.value()).isInstanceOf(PlainValueView.class);
        assertThat(full.toString()).doesNotContain("text");
    }

    @Test
    @DisplayName("XINI entries expose modifiers, path and type through nested views")
    void exposesXiniEntryShape() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "secret port: int = 8080\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(entry.key()).isNull();
        assertThat(entry.modifiers()).extracting(modifier -> modifier.name()).containsExactly("secret");
        assertThat(entry.keyPath().segments()).extracting(token -> token.text()).containsExactly("port");
        assertThat(entry.type().type().name()).isEqualTo("int");
        assertThat(entry.delimiter().text()).isEqualTo("=");
    }

    @Test
    @DisplayName("absent modifier lists are fresh and unmodifiable")
    void absentModifiersAreFresh() {
        final FileView file = new FileView(XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("test.xini", "port = 8080\n"))).tree().root());
        final EntryView entry = file.rootSection().entries().getFirst();

        assertThat(entry.modifiers()).isEmpty();
        assertThat(entry.modifiers()).isNotSameAs(entry.modifiers());
    }

    @Test
    @DisplayName("equal entry spellings at different positions remain distinct map keys")
    void positionedEntriesHashApart() {
        final FileView file = new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(
                SourceText.of("test.ini", "a=1\na=1\n"))).tree().root());
        final EntryView first = file.rootSection().entries().get(0);
        final EntryView second = file.rootSection().entries().get(1);

        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }
}
