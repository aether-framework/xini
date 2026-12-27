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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the enum spellings of the rule-reader corpus through the lenient accessor and through binding, which share one
 * rule.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EnumSpellingConformanceTest {

    /**
     * The constant the spellings of the corpus name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Spelling {
        /**
         * The constant.
         */
        VERY_FAST
    }

    /**
     * A record with one enum component.
     *
     * @param x the enum
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Bound(@NotNull Spelling x) {
    }

    /**
     * {@code very-fast} and {@code Very_Fast} name the constant.
     */
    @Test
    void relaxedSpellingsMatch() {
        for (final String name : List.of("value-23", "value-24")) {
            final XiniConfig config = load(name);

            assertThat(config.lenient().getEnum("x", Spelling.class)).isEqualTo(Spelling.VERY_FAST);
            assertThat(config.bind(Bound.class, BindOptions.defaults().relaxedEnums()).x())
                    .isEqualTo(Spelling.VERY_FAST);
        }
    }

    /**
     * {@code veryfast} does not name the constant.
     */
    @Test
    void spellingWithoutSeparatorDoesNotMatch() {
        final XiniConfig config = load("value-25");

        assertThatThrownBy(() -> config.lenient().getEnum("x", Spelling.class)).isInstanceOf(XiniException.class);
        assertThatThrownBy(() -> config.bind(Bound.class, BindOptions.defaults().relaxedEnums()))
                .isInstanceOf(XiniException.class);
    }

    /**
     * Loads one input of the rule-reader corpus.
     *
     * @param name name of the case
     * @return the loaded configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String name) {
        final CorpusInputs.Input input = CorpusInputs.every(ConformanceLayout.resolved()).stream()
                .filter(candidate -> candidate.label().endsWith("rules.access.corpus/" + name))
                .findFirst().orElseThrow();
        final String text = new String(input.files().get(input.rootName()), StandardCharsets.UTF_8);
        return Xini.loader().build().load(XiniSource.text(input.rootName(), text));
    }
}
