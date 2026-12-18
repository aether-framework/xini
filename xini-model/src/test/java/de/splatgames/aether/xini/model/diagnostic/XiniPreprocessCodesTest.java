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
package de.splatgames.aether.xini.model.diagnostic;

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
 * Verifies conditional-evaluation diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniPreprocessCodesTest {

    @Test
    @DisplayName("preprocess codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniPreprocessCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniPreprocessCodes.codes"),
                new CodeRange(1700, 1706, "symbol directives"),
                new CodeRange(1716, 1716, "inactive diagnostics"),
                new CodeRange(1721, 1724, "condition evaluation"),
                new CodeRange(1726, 1726, "script item and symbol names"),
                new CodeRange(1727, 1727, "symbol references"),
                new CodeRange(1730, 1731, "message directives"));
    }

    @Test
    @DisplayName("the enum declares identifiers and severities in order")
    void declaresIdentifiersAndSeveritiesInOrder() {
        assertAll(
                () -> assertThat(XiniPreprocessCodes.values()).extracting(XiniPreprocessCodes::id).containsExactly(
                        "XINI1700", "XINI1701", "XINI1702", "XINI1703", "XINI1704", "XINI1705", "XINI1706",
                        "XINI1716", "XINI1721", "XINI1722", "XINI1723", "XINI1724", "XINI1726", "XINI1727",
                        "XINI1730",
                        "XINI1731"),
                () -> assertThat(XiniPreprocessCodes.UNDEF_NOT_DEFINED.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniPreprocessCodes.INACTIVE_BRANCH.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniPreprocessCodes.UNDEFINED_SYMBOL_REFERENCE.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniPreprocessCodes.WARNING_DIRECTIVE.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniPreprocessCodes.values()).allMatch(code -> code.lint() == null));
    }

    @Test
    @DisplayName("preprocess templates render typed arguments exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniPreprocessCodes.INVALID_SYMBOL_NAME.message(
                        Arg.code("text", "1bad")).toPlainString()).isEqualTo("invalid symbol name `1bad`"),
                () -> assertThat(XiniPreprocessCodes.OPERAND_TYPES.message(
                        Arg.code("op", "&&"), Arg.text("operands", "long and bool")).toPlainString())
                        .isEqualTo("operator `&&` cannot be applied to long and bool"),
                () -> assertThat(XiniPreprocessCodes.UNDEFINED_SYMBOL_REFERENCE.message(
                        Arg.code("name", "NOPE")).toPlainString()).isEqualTo(
                        "`NOPE` is not a defined symbol; this value is a script and scripts are not enabled for "
                                + "this file"),
                () -> assertThat(XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL.message(
                        Arg.code("name", "MAX"), Arg.text("declaration", "a script item")).toPlainString())
                        .isEqualTo("`MAX` is a symbol and cannot be declared as a script item"),
                () -> assertThat(XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL.message(
                        Arg.code("name", "MAX"), Arg.text("declaration", "a quantity type")).toPlainString())
                        .isEqualTo("`MAX` is a symbol and cannot be declared as a quantity type"),
                () -> assertThat(XiniPreprocessCodes.ERROR_DIRECTIVE.message(
                        Arg.text("message", "stop now")).toPlainString()).isEqualTo("stop now"));
    }

    @Test
    @DisplayName("every preprocess explanation starts with its identifier")
    void explanationsArePresent() {
        for (final XiniPreprocessCodes code : XiniPreprocessCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id()).contains("```text\n");
        }
    }
}
