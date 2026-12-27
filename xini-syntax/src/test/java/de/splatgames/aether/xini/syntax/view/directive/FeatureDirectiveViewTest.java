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
package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the view of a {@code #feature} line for malformed and rejected lines.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class FeatureDirectiveViewTest {

    /**
     * Verifies that a malformed line answers nothing, also for the parts before the error.
     *
     * @param line the feature line
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "#feature",
            "#feature stable a.b for 0.2",
            "#feature preview",
            "#feature preview units for 0.2",
            "#feature preview a.b",
            "#feature preview a.b in 0.2",
            "#feature preview a.b for",
            "#feature preview a.b for 0.2.1",
            "#feature preview a.b for 0.2 now",
            "#feature preview a.b for 0.2;why",
            "#feature preview \"a.b\" for 0.2"
    })
    @DisplayName("a malformed line has no stage, name or release line")
    void malformedAnswersNothing(@NotNull final String line) {
        final FeatureDirectiveView view = view("#xini 1\n" + line + "\n");
        assertThat(view.isWellFormed()).isFalse();
        assertThat(view.stage()).isNull();
        assertThat(view.name()).isNull();
        assertThat(view.releaseLine()).isNull();
    }

    /**
     * Verifies that a line the checks rejected still answers its words.
     */
    @Test
    @DisplayName("a well-formed line that is rejected still answers")
    void rejectedLineAnswers() {
        final FeatureDirectiveView view = view("#xini 1\n#feature preview units.nautical for 0.2\n");
        assertThat(view.isWellFormed()).isTrue();
        assertThat(view.name()).isEqualTo("units.nautical");
    }

    /**
     * Returns the view of the first feature line of a file.
     *
     * @param text complete text
     * @return the view
     */
    @NotNull
    private static FeatureDirectiveView view(@NotNull final String text) {
        return Objects.requireNonNull(new FileView(XiniLanguage.xini()
                        .parse(SourceUnit.standalone(SourceText.of("test.xini", text))).tree().root()).header())
                .directives().stream()
                .filter(FeatureDirectiveView.class::isInstance).map(FeatureDirectiveView.class::cast)
                .findFirst().orElseThrow();
    }
}
