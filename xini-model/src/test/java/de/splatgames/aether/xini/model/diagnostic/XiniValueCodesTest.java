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

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniValueCodesTest {

    @Test
    @DisplayName("value codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniValueCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniValueCodes.codes"),
                new CodeRange(1011, 1013, "composite values"), new CodeRange(1020, 1024, "number lints"),
                new CodeRange(1026, 1026, "date and time lint"), new CodeRange(1028, 1028, "unit exactness lint"),
                new CodeRange(1030, 1034, "text, unit and redaction lints"));
    }

    @Test
    @DisplayName("the enum declares fifteen codes in identifier order")
    void declaresCodesInOrder() {
        assertThat(XiniValueCodes.values()).extracting(XiniValueCodes::id).containsExactly(
                "XINI1011", "XINI1012", "XINI1013", "XINI1020", "XINI1021", "XINI1022", "XINI1023", "XINI1024",
                "XINI1026", "XINI1028", "XINI1030", "XINI1031", "XINI1032", "XINI1033", "XINI1034");
    }

    @Test
    @DisplayName("value templates render typed arguments exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniValueCodes.BARE_ELEMENT.message(Arg.code("text", "alpha")).toPlainString())
                        .isEqualTo("bare text `alpha` is not allowed in a list or map; quote it"),
                () -> assertThat(XiniValueCodes.ELEMENT_TYPE_MISMATCH.message(
                        Arg.type("first", "int"), Arg.type("other", "string")).toPlainString())
                        .isEqualTo("elements have different types: `int` and `string`"),
                () -> assertThat(XiniValueCodes.NUMBER_OUT_OF_RANGE.message(
                        Arg.code("text", "99999999999999999999"), Arg.text("kind", "an integer")).toPlainString())
                        .isEqualTo("`99999999999999999999` is out of range for an integer and is read as text"),
                () -> assertThat(XiniValueCodes.SUSPICIOUS_ESCAPE.message(
                        Arg.code("escape", "\\n")).toPlainString())
                        .isEqualTo("`\\n` is an escape; for a path use a raw string `'...'` or `\\\\`"),
                () -> assertThat(XiniValueCodes.UNTYPED_UNIT_LITERAL.message(Arg.code("text", "40t"),
                        Arg.type("type", "Ticks"), Arg.code("key", "delay")).toPlainString())
                        .isEqualTo("`40t` is read as text; give `delay` the type `Ticks`"),
                () -> assertThat(XiniValueCodes.DECIMAL_KILOBYTE.message().toPlainString())
                        .isEqualTo("`KB` means 1000 bytes here; write `KiB` for 1024 or `kB` for 1000"));
    }

    @Test
    @DisplayName("value lints expose stable names levels and absent groups")
    void exposesLintPolicies() {
        assertAll(
                () -> assertThat(XiniValueCodes.NUMBER_OUT_OF_RANGE.lint().name())
                        .isEqualTo("number-out-of-range"),
                () -> assertThat(XiniValueCodes.NUMBER_LIKE_TEXT.lint().defaultLevel()).isEqualTo(LintLevel.ALLOW),
                () -> assertThat(XiniValueCodes.BARE_TEXT.lint().group()).isNull(),
                () -> assertThat(XiniValueCodes.UNTYPED_UNIT_LITERAL.lint().name())
                        .isEqualTo("untyped-unit-literal"),
                () -> assertThat(XiniValueCodes.UNTYPED_UNIT_LITERAL.lint().defaultLevel())
                        .isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniValueCodes.DECIMAL_KILOBYTE.lint().name()).isEqualTo("decimal-kilobyte"),
                () -> assertThat(XiniValueCodes.DECIMAL_KILOBYTE.lint().defaultLevel()).isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniValueCodes.ELEMENT_TYPE_MISMATCH.lint()).isNull());
    }

    @Test
    @DisplayName("every value explanation starts with its identifier and contains visible text")
    void explanationsArePresentAndVisible() {
        for (final XiniValueCodes code : XiniValueCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation).startsWith("# " + code.id()).contains("```text\n"),
                    () -> assertThat(explanation.codePoints().boxed().toList())
                            .allMatch(character -> character == '\n'
                                    || (character >= 0x20
                                    && !Character.isISOControl(character)
                                    && Character.getType(character) != Character.FORMAT)));
        }
        assertThat(XiniCodeSpace.SPACE.explanation(XiniValueCodes.BARE_ELEMENT))
                .contains("```text\ntags = [alpha, beta]\n```");
    }
}
