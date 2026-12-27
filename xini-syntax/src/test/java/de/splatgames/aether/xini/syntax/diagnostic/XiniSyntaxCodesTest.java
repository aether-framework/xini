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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax diagnostic declarations, templates, lints and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSyntaxCodesTest {

    @Test
    @DisplayName("syntax codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniSyntaxCodes.codes"),
                new CodeRange(1, 99, "levels, lexical structure, entry syntax"));
    }

    @Test
    @DisplayName("the enum declares twenty-seven codes in id order")
    void declaresTwentySevenCodes() {
        assertAll(
                () -> assertThat(XiniSyntaxCodes.values()).extracting(Enum::name).containsExactly(
                        "UNSUPPORTED_VERSION", "MALFORMED_MARKER", "MISPLACED_MARKER", "MARKER_IS_COMMENT",
                        "MISSING_MARKER", "MARKER_REQUIRED", "FORCED_INI_LEVEL", "NEEDS_VERSION",
                        "DEPRECATED_FEATURE", "MALFORMED_INPUT",
                        "CONTROL_CHARACTER", "EOF_CHARACTER", "TEXT_FLOW_CONTROL", "UNCLOSED_SECTION_HEADER",
                        "TEXT_AFTER_SECTION_HEADER", "KEY_WITHOUT_VALUE", "MISSING_DELIMITER", "EMPTY_KEY",
                        "TEXT_AFTER_VALUE", "COMMENT_LIKE_VALUE", "INVALID_NAME_CHARACTER", "UNEXPECTED_CHARACTER",
                        "EXPECTED_TOKEN", "LIMIT_EXCEEDED", "RESERVED_ANNOTATION", "RESERVED_APPEND",
                        "RESERVED_ATTRIBUTE"),
                () -> assertThat(XiniSyntaxCodes.values()).extracting(XiniSyntaxCodes::id).containsExactly(
                        "XINI0001", "XINI0002", "XINI0003", "XINI0004", "XINI0005", "XINI0006", "XINI0007",
                        "XINI0008", "XINI0009", "XINI0010", "XINI0011", "XINI0012", "XINI0013", "XINI0020",
                        "XINI0021", "XINI0022",
                        "XINI0023", "XINI0024", "XINI0026", "XINI0028", "XINI0029", "XINI0030", "XINI0031",
                        "XINI0040", "XINI0050", "XINI0051", "XINI0052"),
                () -> assertThat(XiniSyntaxCodes.values()).extracting(XiniSyntaxCodes::defaultSeverity).containsExactly(
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.WARNING,
                        Severity.ERROR, Severity.INFO, Severity.ERROR, Severity.WARNING, Severity.ERROR,
                        Severity.ERROR, Severity.WARNING,
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR,
                        Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR,
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR));
    }

    @Test
    @DisplayName("every code belongs to the one XINI space and prints its id")
    void everyCodeBelongsToSpace() {
        for (final XiniSyntaxCodes code : XiniSyntaxCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                    () -> assertThat(code).hasToString(code.id()));
        }
    }

    @Test
    @DisplayName("only three warning codes are configurable lints")
    void lintsAreSpecified() {
        assertAll(
                () -> assertThat(XiniSyntaxCodes.MISSING_MARKER.lint().name()).isEqualTo("missing-marker"),
                () -> assertThat(XiniSyntaxCodes.MISSING_MARKER.lint().defaultLevel()).isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniSyntaxCodes.MISSING_MARKER.lint().group()).isNull(),
                () -> assertThat(XiniSyntaxCodes.COMMENT_LIKE_VALUE.lint().name())
                        .isEqualTo("comment-like-value"),
                () -> assertThat(XiniSyntaxCodes.COMMENT_LIKE_VALUE.lint().defaultLevel())
                        .isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniSyntaxCodes.COMMENT_LIKE_VALUE.lint().group()).isNull(),
                () -> assertThat(XiniSyntaxCodes.DEPRECATED_FEATURE.lint().name()).isEqualTo("deprecated-feature"),
                () -> assertThat(XiniSyntaxCodes.DEPRECATED_FEATURE.lint().defaultLevel()).isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniSyntaxCodes.DEPRECATED_FEATURE.lint().group()).isNull(),
                () -> assertThat(List.of(XiniSyntaxCodes.values()))
                        .filteredOn(code -> code != XiniSyntaxCodes.MISSING_MARKER
                                && code != XiniSyntaxCodes.COMMENT_LIKE_VALUE
                                && code != XiniSyntaxCodes.DEPRECATED_FEATURE)
                        .allSatisfy(code -> assertThat(code.lint()).isNull()));
    }

    @Test
    @DisplayName("code summaries are stable literal API")
    void summariesAreStableLiteralApi() {
        assertThat(XiniSyntaxCodes.values()).extracting(XiniSyntaxCodes::summary).containsExactly(
                "unsupported XINI version", "malformed `#xini` marker", "`#xini` marker outside the marker position",
                "`#xini` line read as a comment", "file without a `#xini` marker",
                "missing `#xini` marker that the host requires", "`#xini` marker ignored at a forced INI level",
                "name that needs a later language version", "deprecated feature",
                "malformed encoded input", "control character in source text", "trailing end-of-file character",
                "text-flow control character", "section header is not closed", "text after a section header",
                "key without `=`", "entry without `=` or `:`", "empty key", "text after a closed value",
                "value that looks like a comment", "invalid character in a name", "unexpected character",
                "unexpected token", "frontend limit exceeded", "reserved `@` annotation", "reserved `+=` assignment",
                "reserved attribute line");
    }

    @Test
    @DisplayName("templates render typed arguments exactly")
    void rendersEveryTemplateAsSpecified() {
        assertAll(
                () -> assertThat(XiniSyntaxCodes.UNSUPPORTED_VERSION.message(
                        Arg.code("version", "2"), Arg.code("max", "1")).toPlainString())
                        .isEqualTo("unsupported XINI version `2`; this library supports up to `1`"),
                () -> assertThat(XiniSyntaxCodes.MALFORMED_MARKER.message(
                        Arg.text("problem", "`#xini` needs a version")).toPlainString())
                        .isEqualTo("`#xini` needs a version"),
                () -> assertThat(XiniSyntaxCodes.MISPLACED_MARKER.message().toPlainString())
                        .isEqualTo("`#xini` must be on the first line of the file, or on the second after a `#!` line"),
                () -> assertThat(XiniSyntaxCodes.MARKER_IS_COMMENT.message(Arg.number("line", 3)).toPlainString())
                        .isEqualTo("`#xini` on line 3 is a comment; the marker is only recognised on the first line, "
                                + "or on the second after a `#!` line"),
                () -> assertThat(XiniSyntaxCodes.MISSING_MARKER.message(Arg.code("file", "app.xini"))
                        .toPlainString()).isEqualTo(
                                "`app.xini` has no `#xini` marker and is read as XINI version 1"),
                () -> assertThat(XiniSyntaxCodes.MARKER_REQUIRED.message(Arg.code("file", "app.xini"))
                        .toPlainString()).isEqualTo("`app.xini` has no `#xini` marker, which this host requires"),
                () -> assertThat(XiniSyntaxCodes.FORCED_INI_LEVEL.message().toPlainString())
                        .isEqualTo("the host forces INI level; the `#xini` marker is a comment"),
                () -> assertThat(XiniSyntaxCodes.MALFORMED_INPUT.message(
                        Arg.text("charset", "UTF-8"), Arg.number("offset", 12)).toPlainString())
                        .isEqualTo("malformed UTF-8 input at byte 12"),
                () -> assertThat(XiniSyntaxCodes.CONTROL_CHARACTER.message(Arg.text("code", "001B"))
                        .toPlainString()).isEqualTo(
                                "control character U+001B is not allowed here; use an escape inside a string"),
                () -> assertThat(XiniSyntaxCodes.EOF_CHARACTER.message().toPlainString())
                        .isEqualTo("end-of-file character U+001A is ignored"),
                () -> assertThat(XiniSyntaxCodes.TEXT_FLOW_CONTROL.message(
                        Arg.text("code", "202E"), Arg.text("construct", "a comment")).toPlainString())
                        .isEqualTo("text-flow control character U+202E in a comment"),
                () -> assertThat(XiniSyntaxCodes.UNCLOSED_SECTION_HEADER.message().toPlainString())
                        .isEqualTo("section header is not closed; missing `]`"),
                () -> assertThat(XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER.message().toPlainString())
                        .isEqualTo("unexpected text after the section header"),
                () -> assertThat(XiniSyntaxCodes.KEY_WITHOUT_VALUE.message(Arg.code("key", "flag"))
                        .toPlainString()).isEqualTo("key `flag` has no `=`; it is stored without a value"),
                () -> assertThat(XiniSyntaxCodes.MISSING_DELIMITER.message(Arg.code("key", "port"))
                        .toPlainString()).isEqualTo("`=` or `:` is missing after `port`"),
                () -> assertThat(XiniSyntaxCodes.EMPTY_KEY.message(Arg.code("delimiter", "=")).toPlainString())
                        .isEqualTo("empty key before `=`"),
                () -> assertThat(XiniSyntaxCodes.EMPTY_KEY.message(Arg.code("delimiter", ":")).toPlainString())
                        .isEqualTo("empty key before `:`"),
                () -> assertThat(XiniSyntaxCodes.TEXT_AFTER_VALUE.message(Arg.text("form", "the string"))
                        .toPlainString()).isEqualTo("unexpected text after the string"),
                () -> assertThat(XiniSyntaxCodes.COMMENT_LIKE_VALUE.message(Arg.code("char", ";"))
                        .toPlainString()).isEqualTo("the value starts with `;` and is not a comment"),
                () -> assertThat(XiniSyntaxCodes.INVALID_NAME_CHARACTER.message(Arg.code("char", "*"))
                        .toPlainString()).isEqualTo("`*` cannot stand in a name without quotes"),
                () -> assertThat(XiniSyntaxCodes.UNEXPECTED_CHARACTER.message(Arg.code("char", "^"))
                        .toPlainString()).isEqualTo("unexpected character `^`"),
                () -> assertThat(XiniSyntaxCodes.EXPECTED_TOKEN.message(
                        Arg.text("expected", "`]`"), Arg.text("found", "end of input")).toPlainString())
                        .isEqualTo("expected `]`, found end of input"),
                () -> assertThat(XiniSyntaxCodes.LIMIT_EXCEEDED.message(
                        Arg.code("file", "big.xini"), Arg.number("max", 1_000_000), Arg.text("unit", "tokens"))
                        .toPlainString()).isEqualTo("`big.xini` exceeds the limit of 1000000 tokens"),
                () -> assertThat(XiniSyntaxCodes.RESERVED_ANNOTATION.message().toPlainString())
                        .isEqualTo("`@` annotations are reserved; modifiers are written as bare words"),
                () -> assertThat(XiniSyntaxCodes.RESERVED_APPEND.message().toPlainString())
                        .isEqualTo("`+=` is reserved; write the complete value"));
    }

    @Test
    @DisplayName("explanations show examples only for established diagnostic triggers")
    void explanationsShowExamplesOnlyForEstablishedDiagnosticTriggers() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.MALFORMED_INPUT))
                        .contains("C3 28"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.CONTROL_CHARACTER))
                        .contains("```text\nkey = \"<U+001B>\"\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.EOF_CHARACTER))
                        .contains("```text\nkey = value<U+001A>\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.TEXT_FLOW_CONTROL))
                        .contains("```text\nkey = \"<U+202E>\"\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.MISSING_DELIMITER))
                        .contains("```text\nport\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.INVALID_NAME_CHARACTER))
                        .contains("```text\n[*.md]\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.UNEXPECTED_CHARACTER))
                        .contains("No source sample is shown").doesNotContain("```text"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.EXPECTED_TOKEN))
                        .contains("```text\na.b c = 1\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.LIMIT_EXCEEDED))
                        .contains("maxTokens: 1,000,000", "maxModeDepth: 256", "maxNesting: 128",
                                "maxParserFuel: 1,000,000", "maxRepeatedErrors: 50",
                                "maxConditionalNesting: 64", "maxConditionNesting: 64", "maxPathDepth: 32"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.RESERVED_ANNOTATION))
                        .contains("```text\n@secret\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.RESERVED_APPEND))
                        .contains("```text\nhosts += \"c\"\n```"));
    }

    @Test
    @DisplayName("explanations give repairs applicable at their language levels")
    void explanationsGiveLevelApplicableRepairs() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.UNSUPPORTED_VERSION))
                        .contains("contributes nothing to the load or snapshot").doesNotContain("Loading stops"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.MARKER_REQUIRED))
                        .contains("identified as XINI by its extension")
                        .doesNotContain("altering an INI-level file"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.UNCLOSED_SECTION_HEADER))
                        .contains("cannot finish the header")
                        .doesNotContain("establishes the section that receives following entries"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.EMPTY_KEY))
                        .contains("empty key before the delimiter")
                        .doesNotContain("reports the delimiter position"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER))
                        .contains("A semicolon or number-sign comment may remain after the header")
                        .doesNotContain("complete section header occupies its own line"));
    }

    @Test
    @DisplayName("explanations contain no invisible or display-altering characters")
    void explanationsContainOnlyVisibleSourceText() {
        for (final XiniSyntaxCodes code : XiniSyntaxCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation.chars().boxed().toList()).as(code.id())
                            .allMatch(character -> character == '\n' || character >= 0x20),
                    () -> assertThat(explanation.codePoints().boxed().toList()).as(code.id())
                            .noneMatch(character -> (character >= 0x202A && character <= 0x202E)
                                    || (character >= 0x2066 && character <= 0x2069)));
        }
    }

    @Test
    @DisplayName("every syntax code has a bundled explanation")
    void everyCodeHasExplanation() {
        for (final XiniSyntaxCodes code : XiniSyntaxCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).as(code.id())
                    .startsWith("# " + code.id() + "\n");
        }
    }
}
