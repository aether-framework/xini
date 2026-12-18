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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies include directive views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeDirectiveViewTest {

    @Test
    @DisplayName("optional includes expose quoted paths and semantic trailing arguments")
    void exposesOptionalPathAndTrailingArguments() {
        final FileView file = file("#include? 'base.xini' as base\n");
        final IncludeDirectiveView directive = (IncludeDirectiveView) file.header().directives().getFirst();

        assertThat(directive.isOptional()).isTrue();
        assertThat(directive.path().text()).isEqualTo("'base.xini'");
        assertThat(directive.trailing()).extracting(token -> token.text()).containsExactly("as", "base");
        assertThat(directive.trailing()).isNotSameAs(directive.trailing());
        assertThat(directive.isWellFormed()).isTrue();
    }

    @Test
    @DisplayName("a recovered unquoted path is hidden inside the error child")
    void excludesRecoveredPath() {
        final IncludeDirectiveView directive = (IncludeDirectiveView) file("#include private-path\n")
                .header().directives().getFirst();

        assertThat(directive.isOptional()).isFalse();
        assertThat(directive.path()).isNull();
        assertThat(directive.trailing()).isEmpty();
        assertThat(directive.trailing()).isNotSameAs(directive.trailing());
        assertThat(directive.isWellFormed()).isFalse();
        assertThat(directive.toString()).doesNotContain("private-path");
    }

    /**
     * Parses XINI text and wraps its file root.
     *
     * @param text complete source text
     * @return the file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", text))).tree().root());
    }
}
