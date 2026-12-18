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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the immutable completed-parse value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniParseTest {

    @Test
    @DisplayName("accessors retain the language, source, tree and diagnostics")
    void retainsParseParts() {
        final XiniLanguage language = XiniLanguage.ini();
        final XiniParse parse = language.parse(ParserSupport.unit("flag\n"));

        assertThat(parse.language()).isSameAs(language);
        assertThat(parse.unit().name()).isEqualTo("test.ini");
        assertThat(parse.tree().text()).isEqualTo("flag\n");
        assertThat(parse.diagnostics()).hasSize(1);
        assertThat(parse.status()).isEqualTo(InputStatus.COMPLETE);
        assertThat(parse.hasErrors()).isFalse();
    }

    @Test
    @DisplayName("toString exposes metadata but no key or value text")
    void descriptionContainsNoSourceText() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, "password = hunter2\n");

        assertThat(parse.toString())
                .isEqualTo("XiniParse[xini ini-1, unit=test.ini, length=19, diagnostics=0, "
                        + "errors=false, status=COMPLETE]")
                .doesNotContain("password", "hunter2");
        assertThat(ParserSupport.parseXini("password = hunter2\n").toString())
                .isEqualTo("XiniParse[xini xini, unit=test.ini, length=19, diagnostics=0, "
                        + "errors=false, status=COMPLETE]")
                .doesNotContain("password", "hunter2");
    }

    @Test
    @DisplayName("constructor rejects every null component")
    void rejectsNullComponents() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.INI_1, "");

        assertThatNullPointerException().isThrownBy(
                () -> new XiniParse(null, parse.unit(), parse.tree(), DiagnosticList.empty(), InputStatus.EMPTY))
                .withMessage("language");
        assertThatNullPointerException().isThrownBy(
                () -> new XiniParse(parse.language(), null, parse.tree(), DiagnosticList.empty(), InputStatus.EMPTY))
                .withMessage("unit");
        assertThatNullPointerException().isThrownBy(
                () -> new XiniParse(parse.language(), parse.unit(), null, DiagnosticList.empty(), InputStatus.EMPTY))
                .withMessage("tree");
        assertThatNullPointerException().isThrownBy(
                () -> new XiniParse(parse.language(), parse.unit(), parse.tree(), null, InputStatus.EMPTY))
                .withMessage("diagnostics");
        assertThatNullPointerException().isThrownBy(
                () -> new XiniParse(parse.language(), parse.unit(), parse.tree(), DiagnosticList.empty(), null))
                .withMessage("status");
    }
}
