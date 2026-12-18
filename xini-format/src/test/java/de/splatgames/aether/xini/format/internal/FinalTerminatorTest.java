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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies protection against extending unterminated token and comment forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FinalTerminatorTest {

    @Test
    @DisplayName("ordinary non-empty source allows a generated final terminator")
    void allowsOrdinarySource() {
        assertThat(FinalTerminator.allows(tree("k = v"), Cancellation.NONE)).isTrue();
        assertThat(FinalTerminator.allows(tree("k = v\u001A"), Cancellation.NONE)).isTrue();
        assertThat(FinalTerminator.allows(tree(""), Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("unterminated text blocks errors and block comments retain exact end of input")
    void protectsSensitiveFinalUnits() {
        assertThat(FinalTerminator.allows(tree("tb = \"\"\""), Cancellation.NONE)).isFalse();
        assertThat(FinalTerminator.allows(tree("tb = \"\"\"\nx\n"), Cancellation.NONE)).isFalse();
        assertThat(FinalTerminator.allows(tree("a = ${ /*"), Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("operation rejects null arguments")
    void rejectsNulls() {
        final SyntaxTree tree = tree("");
        assertThatNullPointerException().isThrownBy(() -> FinalTerminator.allows(null, Cancellation.NONE));
        assertThatNullPointerException().isThrownBy(() -> FinalTerminator.allows(tree, null));
    }

    @NotNull
    private static SyntaxTree tree(@NotNull final String text) {
        return XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("test.xini", text))).tree();
    }
}
