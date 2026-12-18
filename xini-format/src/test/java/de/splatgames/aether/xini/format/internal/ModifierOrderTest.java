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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies canonical modifier sort groups and stable shared ranks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierOrderTest {

    @Test
    @DisplayName("modifier groups follow the language's canonical order")
    void ranksModifierGroups() {
        final String input = "deprecated(\"x\") required local override open secret read-only k = v\n";

        assertThat(ModifierOrder.rank(token(input, "deprecated"))).isZero();
        assertThat(ModifierOrder.rank(token(input, "required"))).isEqualTo(1);
        assertThat(ModifierOrder.rank(token(input, "local"))).isEqualTo(2);
        assertThat(ModifierOrder.rank(token(input, "override"))).isEqualTo(3);
        assertThat(ModifierOrder.rank(token(input, "open"))).isEqualTo(4);
        assertThat(ModifierOrder.rank(token(input, "secret"))).isEqualTo(5);
        assertThat(ModifierOrder.rank(token(input, "read-only"))).isEqualTo(6);
        assertThat(ModifierOrder.rank(token(input, "k"))).isEqualTo(7);
    }

    @Test
    @DisplayName("mutually exclusive alternatives share stable-sort groups")
    void sharesAlternativeRanks() {
        assertThat(ModifierOrder.rank(token("final k=v\n", "final")))
                .isEqualTo(ModifierOrder.rank(token("open k=v\n", "open")));
        assertThat(ModifierOrder.rank(token("volatile k=v\n", "volatile")))
                .isEqualTo(ModifierOrder.rank(token("read-only k=v\n", "read-only")));
    }

    @Test
    @DisplayName("ranking rejects null")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> ModifierOrder.rank(null)).withMessage("token");
    }

    @NotNull
    private static SyntaxToken token(@NotNull final String input, @NotNull final String text) {
        for (final SyntaxToken candidate : XiniLanguage.xini()
                .parse(SourceUnit.standalone(SourceText.of("test.xini", input)))
                .tree().root().descendantTokens()) {
            if (candidate.text().equals(text)) {
                return candidate;
            }
        }
        throw new AssertionError("token fixture did not contain " + text);
    }
}
