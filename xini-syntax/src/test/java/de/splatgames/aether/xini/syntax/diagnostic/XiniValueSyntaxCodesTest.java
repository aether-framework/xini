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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value-syntax diagnostic declarations, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniValueSyntaxCodesTest {

    @Test
    @DisplayName("value syntax codes match their lock file range and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniValueSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniValueSyntaxCodes.codes"),
                new CodeRange(1000, 1099, "values and literals"));
    }

    @Test
    @DisplayName("the enum declares eight errors in id order")
    void declaresEightErrors() {
        assertAll(
                () -> assertThat(XiniValueSyntaxCodes.values()).extracting(Enum::name).containsExactly(
                        "UNCLOSED_STRING", "UNKNOWN_ESCAPE", "UNCLOSED_TEXT_BLOCK", "TEXT_BLOCK_OPENER",
                        "UNCLOSED_RAW_TEXT_BLOCK", "RESERVED_TEMPLATE_STRING", "UNCLOSED_RAW_STRING",
                        "UNCLOSED_COLLECTION"),
                () -> assertThat(XiniValueSyntaxCodes.values()).extracting(XiniValueSyntaxCodes::id).containsExactly(
                        "XINI1000", "XINI1001", "XINI1003", "XINI1004", "XINI1005", "XINI1006", "XINI1007",
                        "XINI1010"),
                () -> assertThat(XiniValueSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code.defaultSeverity()).isEqualTo(Severity.ERROR)),
                () -> assertThat(XiniValueSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code.lint()).isNull()),
                () -> assertThat(XiniValueSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE)),
                () -> assertThat(XiniValueSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code).hasToString(code.id())));
    }

    @Test
    @DisplayName("summaries and rendered templates are stable literal API")
    void summariesAndTemplatesAreStable() {
        assertAll(
                () -> assertThat(XiniValueSyntaxCodes.values()).extracting(XiniValueSyntaxCodes::summary)
                        .containsExactly("string is not closed", "unknown escape sequence", "text block is not closed",
                                "text block opener without a line break", "raw text block is not closed",
                                "reserved template string", "raw string is not closed", "list or map is not closed"),
                () -> assertThat(XiniValueSyntaxCodes.UNCLOSED_STRING.message().toPlainString())
                        .isEqualTo("string is not closed; missing `\"`"),
                () -> assertThat(XiniValueSyntaxCodes.UNKNOWN_ESCAPE.message().toPlainString())
                        .isEqualTo("unknown escape sequence"),
                () -> assertThat(XiniValueSyntaxCodes.UNCLOSED_TEXT_BLOCK.message().toPlainString())
                        .isEqualTo("text block is not closed; missing `\"\"\"`"),
                () -> assertThat(XiniValueSyntaxCodes.TEXT_BLOCK_OPENER.message(
                        Arg.code("delimiter", "'''" )).toPlainString())
                        .isEqualTo("the opening `'''` must be followed by a line break"),
                () -> assertThat(XiniValueSyntaxCodes.TEXT_BLOCK_OPENER.message(
                        Arg.code("delimiter", "\"\"\"" )).toPlainString())
                        .isEqualTo("the opening `\"\"\"` must be followed by a line break"),
                () -> assertThat(XiniValueSyntaxCodes.UNCLOSED_RAW_TEXT_BLOCK.message().toPlainString())
                        .isEqualTo("raw text block is not closed; missing `'''`"),
                () -> assertThat(XiniValueSyntaxCodes.RESERVED_TEMPLATE_STRING.message().toPlainString())
                        .isEqualTo("`$\"` is reserved; write a template as `${ \"...\" }`"),
                () -> assertThat(XiniValueSyntaxCodes.UNCLOSED_RAW_STRING.message().toPlainString())
                        .isEqualTo("raw string is not closed; missing `'`"),
                () -> assertThat(XiniValueSyntaxCodes.UNCLOSED_COLLECTION.message(
                        Arg.text("form", "list"), Arg.code("token", "]")).toPlainString())
                        .isEqualTo("list is not closed; expected `]`"));
    }

    @Test
    @DisplayName("every explanation is visible and starts with its diagnostic heading")
    void explanationsAreVisibleAndPresent() {
        for (final XiniValueSyntaxCodes code : XiniValueSyntaxCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation).startsWith("# " + code.id() + "\n"),
                    () -> assertThat(explanation.chars().boxed().toList()).as(code.id())
                            .allMatch(character -> character == '\n' || (character >= 0x20 && character != 0x7F)),
                    () -> assertThat(explanation.codePoints().boxed().toList()).as(code.id())
                            .noneMatch(character -> (character >= 0x202A && character <= 0x202E)
                                    || (character >= 0x2066 && character <= 0x2069)));
        }
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNCLOSED_STRING))
                        .contains("```text\nt = \"open\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNKNOWN_ESCAPE))
                        .contains("```text\nt = \"\\q\"\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNCLOSED_TEXT_BLOCK))
                        .contains("```text\nbanner = \"\"\"\nWelcome\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.TEXT_BLOCK_OPENER))
                        .contains("```text\nt = \"\"\"abc\"\"\"\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNCLOSED_RAW_TEXT_BLOCK))
                        .contains("```text\nbanner = '''\nWelcome\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.RESERVED_TEMPLATE_STRING))
                        .contains("```text\nx = $\"a ${b}\"\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNCLOSED_RAW_STRING))
                        .contains("```text\nt = 'open\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniValueSyntaxCodes.UNCLOSED_COLLECTION))
                        .contains("```text\nports = [80, 443\n```"));
    }
}
