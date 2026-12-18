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

package de.splatgames.aether.xini.syntax.view.condition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies conditional directive forms and arguments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalDirectiveViewTest {

    @Test
    @DisplayName("directive views distinguish expression symbol and marker forms")
    void distinguishesForms() {
        final ConditionalGroupView group = ConditionalGroupViewTest.group("""
                #ifdef FEATURE
                #elif other
                #else
                #endif
                """);
        final ConditionalDirectiveView opener = group.branches().getFirst().directive();
        final ConditionalDirectiveView elif = group.branches().get(1).directive();
        final ConditionalDirectiveView fallback = group.branches().getLast().directive();

        assertThat(opener.form()).isEqualTo(ConditionalDirectiveView.Form.IFDEF);
        assertThat(opener.symbol().text()).isEqualTo("FEATURE");
        assertThat(opener.condition()).isNull();
        assertThat(elif.form()).isEqualTo(ConditionalDirectiveView.Form.ELIF);
        assertThat(elif.condition()).isNotNull();
        assertThat(fallback.form()).isEqualTo(ConditionalDirectiveView.Form.ELSE);
        assertThat(group.endif().form()).isEqualTo(ConditionalDirectiveView.Form.ENDIF);
        assertThat(opener.isWellFormed()).isTrue();
    }

    @Test
    @DisplayName("quoted ifdef symbols retain their argument token")
    void retainsQuotedSymbol() {
        final ConditionalDirectiveView doubleQuoted = ConditionalGroupViewTest.group("#ifndef \"x\"\n#endif\n")
                .branches().getFirst().directive();
        final ConditionalDirectiveView rawQuoted = ConditionalGroupViewTest.group("#ifdef 'x'\n#endif\n")
                .branches().getFirst().directive();

        assertThat(doubleQuoted.isWellFormed()).isTrue();
        assertThat(doubleQuoted.symbol().text()).isEqualTo("\"x\"");
        assertThat(rawQuoted.isWellFormed()).isTrue();
        assertThat(rawQuoted.symbol().text()).isEqualTo("'x'");
    }

    @Test
    @DisplayName("a missing condition makes its directive malformed without throwing")
    void handlesRecovery() {
        final ConditionalDirectiveView directive = ConditionalGroupViewTest.group("#if\n")
                .branches().getFirst().directive();

        assertThat(directive.keyword()).isNotNull();
        assertThat(directive.form()).isEqualTo(ConditionalDirectiveView.Form.IF);
        assertThat(directive.condition()).isNull();
        assertThat(directive.isWellFormed()).isFalse();
    }
}
