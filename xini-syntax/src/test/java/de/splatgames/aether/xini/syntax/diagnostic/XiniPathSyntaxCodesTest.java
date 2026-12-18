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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies path-syntax diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniPathSyntaxCodesTest {

    @Test
    @DisplayName("path syntax codes match their lock file and explanation")
    void matchesLockFileAndExplanation() {
        CodeSpaceVerifier.assertValid(
                XiniPathSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniPathSyntaxCodes.codes"),
                new CodeRange(1200, 1299, "sections and paths"));
    }

    @Test
    @DisplayName("profile structure codes have their specified stable declarations")
    void declaresProfileStructureCodes() {
        assertThat(XiniPathSyntaxCodes.DUPLICATE_SECTION.id()).isEqualTo("XINI1215");
        assertThat(XiniPathSyntaxCodes.DUPLICATE_SECTION.defaultSeverity()).isEqualTo(Severity.ERROR);
        assertThat(XiniPathSyntaxCodes.DUPLICATE_SECTION.summary()).isEqualTo("duplicate section");
        assertThat(XiniPathSyntaxCodes.DUPLICATE_SECTION.message(Arg.code("name", "s")).toPlainString())
                .isEqualTo("section `s` is defined twice (profile `configparser`)");
        assertThat(XiniPathSyntaxCodes.DUPLICATE_KEY.id()).isEqualTo("XINI1216");
        assertThat(XiniPathSyntaxCodes.DUPLICATE_KEY.defaultSeverity()).isEqualTo(Severity.ERROR);
        assertThat(XiniPathSyntaxCodes.DUPLICATE_KEY.summary()).isEqualTo("duplicate key");
        assertThat(XiniPathSyntaxCodes.DUPLICATE_KEY.message(
                Arg.code("key", "port"), Arg.code("name", "s")).toPlainString())
                .isEqualTo("key `port` is defined twice in section `s` (profile `configparser`)");
        assertThat(XiniPathSyntaxCodes.ENTRY_BEFORE_SECTION.message().toPlainString())
                .isEqualTo("entry before the first section (profile `configparser`)");
        assertThat(XiniPathSyntaxCodes.DEFAULT_SECTION.defaultSeverity()).isEqualTo(Severity.WARNING);
        assertThat(XiniPathSyntaxCodes.DEFAULT_SECTION.message().toPlainString())
                .isEqualTo("section `DEFAULT` is an ordinary section here");
    }

    @Test
    @DisplayName("codes for ignored text are warnings with their specified messages")
    void declaresIgnoredTextCodes() {
        assertThat(XiniPathSyntaxCodes.IGNORED_HEADER_TEXT.id()).isEqualTo("XINI1220");
        assertThat(XiniPathSyntaxCodes.IGNORED_HEADER_TEXT.defaultSeverity()).isEqualTo(Severity.WARNING);
        assertThat(XiniPathSyntaxCodes.IGNORED_HEADER_TEXT.message().toPlainString())
                .isEqualTo("text after the section header is ignored");
        assertThat(XiniPathSyntaxCodes.REPEATED_SECTION.id()).isEqualTo("XINI1221");
        assertThat(XiniPathSyntaxCodes.REPEATED_SECTION.defaultSeverity()).isEqualTo(Severity.WARNING);
        assertThat(XiniPathSyntaxCodes.REPEATED_SECTION.message(Arg.code("name", "s")).toPlainString())
                .isEqualTo("section `s` is repeated; only the first one counts");
        assertThat(XiniPathSyntaxCodes.IGNORED_LEADING_ENTRIES.id()).isEqualTo("XINI1222");
        assertThat(XiniPathSyntaxCodes.IGNORED_LEADING_ENTRIES.defaultSeverity()).isEqualTo(Severity.WARNING);
        assertThat(XiniPathSyntaxCodes.IGNORED_LEADING_ENTRIES.message().toPlainString())
                .isEqualTo("entries before the first section are ignored");
    }

    @Test
    @DisplayName("profile explanations show their failing input and contain visible ASCII")
    void profileExplanationsShowTheFailingInput() throws Exception {
        final String[] examples = {
                "XINI1215.md|```text\n[server]\nport = 1\n[server]\nhost = a\n```",
                "XINI1216.md|```text\n[server]\nPort = 1\nport = 2\n```",
                "XINI1217.md|```text\nname = demo\n[server]\nport = 1\n```",
                "XINI1219.md|```text\n[DEFAULT]\ntimeout = 30\n[server]\nport = 1\n```",
                "XINI1220.md|```text\n[server] ; main server\nport = 1\n```",
                "XINI1221.md|```text\n[server]\nport = 1\n[Server]\nhost = a\n```",
                "XINI1222.md|```text\nname = demo\n[server]\nport = 1\n```"
        };
        for (final String row : examples) {
            final String[] parts = row.split("\\|", 2);
            final String explanation = Files.readString(Path.of(
                    "src/main/resources/META-INF/aether-nodes/explain/XINI/" + parts[0]), StandardCharsets.UTF_8);
            assertThat(explanation).contains(parts[1]);
            assertThat(explanation.chars().filter(character -> character != '\n'
                    && (character < ' ' || character > '~'))).isEmpty();
        }
    }

    @Test
    @DisplayName("empty section code has the specified stable declaration")
    void declaresEmptySectionName() throws Exception {
        final XiniPathSyntaxCodes code = XiniPathSyntaxCodes.EMPTY_SECTION_NAME;
        final String explanation = Files.readString(Path.of(
                "src/main/resources/META-INF/aether-nodes/explain/XINI/XINI1218.md"), StandardCharsets.UTF_8);

        assertThat(code.id()).isEqualTo("XINI1218");
        assertThat(code.defaultSeverity()).isEqualTo(Severity.WARNING);
        assertThat(code.summary()).isEqualTo("empty section name");
        assertThat(code.message().toPlainString()).isEqualTo("an empty section name selects the root section");
        assertThat(explanation).contains("```text\n[]\n```");
        assertThat(explanation.chars().filter(character -> character != '\n'
                && (character < ' ' || character > '~'))).isEmpty();
    }
}
