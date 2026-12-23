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

package de.splatgames.aether.xini.syntax.diagnostic;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which words count as a misspelled modifier.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ModifierHelpTest {

    @ParameterizedTest(name = "{0} is {1}")
    @DisplayName("a word one mistake away from a modifier means it, and a long modifier forgives two")
    @CsvSource({
            "overide, override", "overrride, override", "ovreride, override", "overridee, override",
            "OVERRIDE, override", "finl, final", "fnal, final", "fianl, final", "finall, final", "opn, open",
            "opne, open", "openn, open", "locl, local", "loacl, local", "volatil, volatile", "volatlie, volatile",
            "requird, required", "requried, required", "require, required", "requires, required",
            "overrides, override", "overriden, override", "readonly, read-only", "read_only, read-only",
            "raed-only, read-only", "raedonly, read-only", "deprecatd, deprecated", "depricated, deprecated",
            "depricatd, deprecated"
    })
    void misspelled(@NotNull final String word, @NotNull final String modifier) {
        assertThat(ModifierHelp.nearest(word)).isEqualTo(modifier);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("any other word means no modifier")
    @ValueSource(strings = {
            "", "o", "op", "port", "pen", "pin", "oven", "omen", "opens", "openly", "opener", "opened", "vocal",
            "focal", "total", "locale", "locals", "locally", "loyal", "legal", "level", "label", "signal", "finally",
            "finals", "finale", "penal", "fical", "overwrite", "overrun", "overtime", "overline", "overripe",
            "overrode", "overriden-by-host", "retired", "repaired", "rewired", "read", "readable", "ready",
            "voltage", "violate", "decorated", "dedicated", "secret", "secrte", "sercet", "secre", "secrets", "Secret",
            "secure", "socket", "sacred", "security", "section", "finial", "opel", "oper", "opex", "oxen",
            "aaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void ordinary(@NotNull final String word) {
        assertThat(ModifierHelp.nearest(word)).isNull();
    }

    @Test
    @DisplayName("only the question for a modifier other than secret is recognized as one")
    void question() {
        assertThat(ModifierHelp.question("override")).isEqualTo("did you mean `override`?");
        assertThat(ModifierHelp.isQuestion("did you mean `override`?")).isTrue();
        assertThat(ModifierHelp.isQuestion("did you mean `secret`?")).isFalse();
        assertThat(ModifierHelp.isQuestion("did you mean `hunter2`?")).isFalse();
        assertThat(ModifierHelp.isQuestion(ModifierHelp.LINE_SHAPE)).isFalse();
    }
}
