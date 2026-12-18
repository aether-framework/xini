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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies total typed access to entries of a unit declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitEntryViewTest {

    @Test
    @DisplayName("a complete unit entry exposes its exact name and uncut factor")
    void exposesCompleteEntry() {
        final UnitEntryView entry = declaration("unit Ticks: long { t = 1, sec = 20t }").entries().getFirst();

        assertThat(entry.nameToken().text()).isEqualTo("t");
        assertThat(entry.name()).isEqualTo("t");
        assertThat(entry.factorToken().text()).isEqualTo("1");
        assertThat(entry.factor()).isEqualTo("1");
        assertThat(entry.isWellFormed()).isTrue();
        assertThat(entry.toString()).isEqualTo("UnitEntryView[UNIT_ENTRY@19..24]");
    }

    @Test
    @DisplayName("factor tokens retain punctuation and suffix text as one spelling")
    void factorsRemainUncut() {
        final UnitDeclarationView unit = declaration(
                "unit T { a = 0.5sec, b = 1_000eur, c = -1, d = 1:2 }");

        assertThat(unit.entries()).extracting(UnitEntryView::factor)
                .containsExactly("0.5sec", "1_000eur", "-1", "1:2");
        assertThat(unit.entries()).allMatch(UnitEntryView::isWellFormed);
    }

    @Test
    @DisplayName("recovered unit entries expose absent name and factor without throwing")
    void recoveredEntriesAreTotal() {
        final UnitEntryView badName = declaration("unit T { t2 = 1 }").entries().getFirst();
        final UnitEntryView missingFactor = declaration("unit T { t = }").entries().getFirst();

        assertThat(badName.nameToken()).isNull();
        assertThat(badName.name()).isNull();
        assertThat(badName.factor()).isEqualTo("1");
        assertThat(badName.isWellFormed()).isFalse();
        assertThat(missingFactor.name()).isEqualTo("t");
        assertThat(missingFactor.factorToken()).isNull();
        assertThat(missingFactor.factor()).isNull();
        assertThat(missingFactor.isWellFormed()).isFalse();
    }

    @Test
    @DisplayName("the constructor rejects null and another node kind without source text")
    void constructorValidatesKindWithoutSourceText() {
        final XiniParse parse = parse("unit T { secret = marker }");

        assertThatThrownBy(() -> new UnitEntryView(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new UnitEntryView(parse.tree().root()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNIT_ENTRY")
                .hasMessageContaining("FILE")
                .hasMessageNotContaining("secret")
                .hasMessageNotContaining("marker");
    }

    /**
     * Parses one declaration and returns its typed view.
     *
     * @param text complete declaration text
     * @return parsed declaration view
     */
    @NotNull
    private static UnitDeclarationView declaration(@NotNull final String text) {
        return new FileView(parse(text).tree().root()).rootSection().unitDeclarations().getFirst();
    }

    /**
     * Parses one XINI-level source string.
     *
     * @param text complete source text
     * @return completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("test.xini", text)));
    }
}
