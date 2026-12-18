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

package de.splatgames.aether.xini.store.diagnostic;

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
 * Verifies export diagnostic declarations, lock ranges and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniExportCodesTest {

    @Test
    @DisplayName("export codes match their lock file range and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniExportCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniExportCodes.codes"),
                new CodeRange(4100, 4106, "export refusals"));
    }

    @Test
    @DisplayName("the enum declares seven error codes in id order")
    void declaresSevenErrorCodesInIdOrder() {
        assertAll(
                () -> assertThat(XiniExportCodes.values()).extracting(Enum::name).containsExactly(
                        "COMPUTED_NOT_EVALUABLE", "COMPUTED_VALUE_MISSING", "SCRIPT_SOURCE_UNAVAILABLE",
                        "VALUE_NOT_EXPORTABLE", "SNAPSHOT_INCOMPLETE", "EXPORT_TOO_LARGE", "SCRIPT_ITEM_NOT_CARRIED"),
                () -> assertThat(XiniExportCodes.values()).extracting(XiniExportCodes::id).containsExactly(
                        "XINI4100", "XINI4101", "XINI4102", "XINI4103", "XINI4104", "XINI4105", "XINI4106"),
                () -> assertThat(XiniExportCodes.values()).extracting(XiniExportCodes::defaultSeverity)
                        .containsOnly(Severity.ERROR));
    }

    @Test
    @DisplayName("every export code belongs to the XINI space, is no lint and prints its id")
    void everyCodeBelongsToSpaceAndIsNotALint() {
        for (final XiniExportCodes code : XiniExportCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code).hasToString(code.id()));
        }
    }

    @Test
    @DisplayName("code summaries are stable literal API")
    void summariesAreStableLiteralApi() {
        assertThat(XiniExportCodes.values()).extracting(XiniExportCodes::summary).containsExactly(
                "computed keys cannot be evaluated under their script mode",
                "no value was supplied for a computed key",
                "the script source is not available under script mode deny",
                "the value cannot be written in this export format",
                "an incomplete configuration cannot be exported",
                "the export exceeds its output limit",
                "the script of a computed key cannot be written as source");
    }

    @Test
    @DisplayName("every template renders typed arguments exactly")
    void rendersEveryTemplateAsSpecified() {
        assertAll(
                () -> assertThat(XiniExportCodes.COMPUTED_NOT_EVALUABLE.message(
                        Arg.count("count", 2, "computed key", "computed keys"), Arg.text("paths", "`a`, `b.c`"))
                        .toPlainString()).isEqualTo(
                        "script mode allow is required to export the evaluated value of 2 computed keys: `a`, `b.c`"),
                () -> assertThat(XiniExportCodes.COMPUTED_NOT_EVALUABLE.message(
                        Arg.count("count", 1, "computed key", "computed keys"), Arg.text("paths", "`a`"))
                        .toPlainString()).isEqualTo(
                        "script mode allow is required to export the evaluated value of 1 computed key: `a`"),
                () -> assertThat(XiniExportCodes.COMPUTED_VALUE_MISSING.message(Arg.code("path", "s.c"))
                        .toPlainString()).isEqualTo(
                        "no evaluated value was supplied for the computed key `s.c`"),
                () -> assertThat(XiniExportCodes.SCRIPT_SOURCE_UNAVAILABLE.message(Arg.code("path", "s.c"))
                        .toPlainString()).isEqualTo(
                        "the script source of `s.c` is not available: its file runs under script mode deny"),
                () -> assertThat(XiniExportCodes.VALUE_NOT_EXPORTABLE.message(Arg.code("path", "s.c"),
                        Arg.text("kind", "struct"), Arg.text("format", "JSON")).toPlainString()).isEqualTo(
                        "`s.c` holds a struct value, which JSON export cannot write"),
                () -> assertThat(XiniExportCodes.SNAPSHOT_INCOMPLETE.message(Arg.text("reason", "not loaded"))
                        .toPlainString()).isEqualTo("the configuration cannot be exported: not loaded"),
                () -> assertThat(XiniExportCodes.EXPORT_TOO_LARGE.message(Arg.number("limit", 10)).toPlainString())
                        .isEqualTo("the export exceeds the limit of 10 characters"),
                () -> assertThat(XiniExportCodes.SCRIPT_ITEM_NOT_CARRIED.message(
                        Arg.code("path", "s.k"), Arg.text("reason", "function `double`, which a flattened export "
                                + "does not carry")).toPlainString())
                        .isEqualTo("the script of `s.k` cannot be written as source: function `double`, "
                                + "which a flattened export does not carry"));
    }

    @Test
    @DisplayName("every export error has an explanation that starts with its id")
    void everyErrorHasAnExplanation() {
        for (final XiniExportCodes code : XiniExportCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id() + "\n");
        }
    }

    @Test
    @DisplayName("explanations contain only visible source text")
    void explanationsContainOnlyVisibleSourceText() {
        for (final XiniExportCodes code : XiniExportCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation).isNotNull(),
                    () -> assertThat(explanation.chars().boxed().toList()).as(code.id())
                            .allMatch(character -> character == '\n' || character >= 0x20),
                    () -> assertThat(explanation.codePoints().boxed().toList()).as(code.id())
                            .noneMatch(character -> (character >= 0x202A && character <= 0x202E)
                                    || (character >= 0x2066 && character <= 0x2069)));
        }
    }
}
