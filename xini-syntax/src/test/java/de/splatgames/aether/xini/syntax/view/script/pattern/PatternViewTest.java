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

package de.splatgames.aether.xini.syntax.view.script.pattern;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the closed pattern-view descriptor and recovery status.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PatternViewTest {

    /**
     * Verifies that the union accepts exactly the script pattern kind set.
     */
    @Test
    @DisplayName("the pattern union accepts exactly the declared script pattern kinds")
    void unionMatchesKindSet() {
        for (final XiniKind kind : XiniKind.values()) {
            assertThat(PatternView.TYPE.accepts(kind.kind()))
                    .as(kind.name())
                    .isEqualTo(XiniKindSets.SCRIPT_PATTERNS.contains(kind.kind()));
        }
    }

    /**
     * Verifies well-formed and recovered pattern trees.
     */
    @Test
    @DisplayName("pattern views report descendant recovery")
    void reportsRecovery() {
        final PatternView valid = pattern("(a, _)");
        final PatternView invalid = pattern("(a)");

        assertThat(valid.isWellFormed()).isTrue();
        assertThat(invalid.isWellFormed()).isFalse();
    }

    /**
     * Parses one pattern as a match arm and returns the first pattern node.
     *
     * @param source pattern source
     * @return parsed pattern view
     */
    @NotNull
    private static PatternView pattern(@NotNull final String source) {
        return ScriptViewTest.view("match x { " + source + " => 1 }", PatternView.TYPE);
    }
}
