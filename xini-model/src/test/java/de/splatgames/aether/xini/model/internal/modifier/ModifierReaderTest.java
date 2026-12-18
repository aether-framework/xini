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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies translation of syntax modifier lists into model facts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierReaderTest {

    @Test
    @DisplayName("quoted arguments decode while duplicate keywords retain their first site")
    void decodesArgumentsAndRetainsTheFirstKeyword() {
        final ModifierReader.Reading reading = read(
                "deprecated(\"use replacement\") open(app.prod) secret secret k = 1");

        assertAll(
                () -> assertThat(reading.set().contains(XiniModifier.DEPRECATED)).isTrue(),
                () -> assertThat(reading.set().deprecation()).isEqualTo("use replacement"),
                () -> assertThat(reading.set().openTargets()).singleElement()
                        .extracting(target -> target.text()).isEqualTo("app.prod"),
                () -> assertThat(reading.set().contains(XiniModifier.SECRET)).isTrue(),
                () -> assertThat(reading.problems()).isEmpty());
    }

    @Test
    @DisplayName("malformed argument lists retain known flags without a decoding problem")
    void retainsTheKeywordWhenTheSyntaxArgumentListIsMalformed() {
        final ModifierReader.Reading reading = read("deprecated k = 1");

        assertAll(
                () -> assertThat(reading.set().contains(XiniModifier.DEPRECATED)).isTrue(),
                () -> assertThat(reading.set().deprecation()).isNull(),
                () -> assertThat(reading.problems()).isEmpty());
    }

    /**
     * Parses and reads the modifier list of one root entry.
     *
     * @param line XINI entry text
     * @return translated model facts
     */
    @NotNull
    private static ModifierReader.Reading read(@NotNull final String line) {
        final FileView file = new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", line + "\n"))).tree().root());
        final List<ModifierView> modifiers = file.rootSection().entries().getFirst().modifiers();
        return ModifierReader.read(modifiers);
    }
}
