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

package de.splatgames.aether.xini.format.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies formatter diagnostic declarations, lock allocation and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFormatCodesTest {

    @Test
    @DisplayName("formatter codes match their locked allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniFormatCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniFormatCodes.codes"),
                new CodeRange(7000, 7008, "formatter"));
    }

    @Test
    @DisplayName("declarations have stable identifiers and severities")
    void declaresStableMetadata() {
        assertAll(
                () -> assertThat(XiniFormatCodes.values()).extracting(XiniFormatCodes::id).containsExactly(
                        "XINI7000", "XINI7001", "XINI7002", "XINI7003", "XINI7004", "XINI7005", "XINI7006",
                        "XINI7007", "XINI7008"),
                () -> assertThat(XiniFormatCodes.values()).extracting(XiniFormatCodes::defaultSeverity).containsExactly(
                        Severity.INFO, Severity.BUG, Severity.BUG, Severity.BUG, Severity.BUG, Severity.WARNING,
                        Severity.INFO, Severity.BUG, Severity.INFO),
                () -> assertThat(XiniFormatCodes.values()).allSatisfy(code -> {
                    assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE);
                    assertThat(code.lint()).isNull();
                    assertThat(code).hasToString(code.id());
                }));
    }

    @Test
    @DisplayName("every formatter template renders as fixed source-free text")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniFormatCodes.KEPT_ERROR_REGIONS.message(
                        Arg.count("regions", 2, "region", "regions")).toPlainString())
                        .isEqualTo("formatting kept 2 regions with syntax errors unchanged"),
                () -> assertThat(XiniFormatCodes.COMMENT_DROPPED.message().toPlainString())
                        .isEqualTo("the formatter would drop a comment; the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.COMMENT_DUPLICATED.message().toPlainString())
                        .isEqualTo("the formatter would repeat a comment; the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.TOKENS_CHANGED.message().toPlainString())
                        .isEqualTo("the formatter would change the tokens of the file; the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.NOT_IDEMPOTENT.message().toPlainString())
                        .isEqualTo("the formatter output is not stable; the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.MARKER_POSITION.message().toPlainString())
                        .isEqualTo("formatting would move a `#xini` line into the marker position; "
                                + "the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.INI_LEVEL_KEPT.message().toPlainString())
                        .isEqualTo("the file is at INI level and was left unchanged"),
                () -> assertThat(XiniFormatCodes.DIAGNOSTICS_CHANGED.message().toPlainString())
                        .isEqualTo("the formatter would change what the parser reports; the file was left unchanged"),
                () -> assertThat(XiniFormatCodes.DECLARATION_KEPT.message().toPlainString())
                        .isEqualTo("formatting kept a declaration without a safe layout unchanged"));
    }

    @Test
    @DisplayName("the marker warning has the formatter explanation")
    void markerWarningIsExplained() {
        assertThat(XiniCodeSpace.SPACE.explanation(XiniFormatCodes.MARKER_POSITION))
                .startsWith("# XINI7005");
    }
}
