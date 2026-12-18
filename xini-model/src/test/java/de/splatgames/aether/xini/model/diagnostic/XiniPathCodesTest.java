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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies model path diagnostic declarations and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniPathCodesTest {

    @Test
    @DisplayName("path codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniPathCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniPathCodes.codes"),
                new CodeRange(1201, 1206, "duplicates and names"),
                new CodeRange(1214, 1214, "opaque INI name"));
    }

    @Test
    @DisplayName("the enum declares seven codes in id order")
    void declaresSevenCodesInIdOrder() {
        assertAll(
                () -> assertThat(XiniPathCodes.values()).extracting(Enum::name).containsExactly(
                        "KEY_DEFINED_TWICE", "KEY_DEFINED_AGAIN", "SECTION_REOPENED", "VALUE_AND_SECTION",
                        "CONFUSABLE_KEYS", "NON_NFC_NAME", "OPAQUE_INI_NAME"),
                () -> assertThat(XiniPathCodes.values()).extracting(XiniPathCodes::id).containsExactly(
                        "XINI1201", "XINI1202", "XINI1203", "XINI1204", "XINI1205", "XINI1206", "XINI1214"),
                () -> assertThat(XiniPathCodes.values()).extracting(XiniPathCodes::defaultSeverity).containsExactly(
                        Severity.ERROR, Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.WARNING,
                        Severity.WARNING, Severity.WARNING));
    }

    @Test
    @DisplayName("every code belongs to the one XINI code space")
    void everyCodeBelongsToSpace() {
        for (final XiniPathCodes code : XiniPathCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                    () -> assertThat(code).hasToString(code.id()));
        }
    }

    @Test
    @DisplayName("the four path lints declare their names levels and absent groups")
    void lintsAreSpecified() {
        assertAll(
                () -> assertLint(XiniPathCodes.SECTION_REOPENED, "section-reopened", LintLevel.WARN),
                () -> assertLint(XiniPathCodes.VALUE_AND_SECTION, "value-and-section", LintLevel.ALLOW),
                () -> assertLint(XiniPathCodes.CONFUSABLE_KEYS, "confusable-keys", LintLevel.WARN),
                () -> assertLint(XiniPathCodes.NON_NFC_NAME, "non-nfc-name", LintLevel.WARN),
                () -> assertThat(List.of(XiniPathCodes.KEY_DEFINED_TWICE, XiniPathCodes.KEY_DEFINED_AGAIN,
                        XiniPathCodes.OPAQUE_INI_NAME)).allSatisfy(code -> assertThat(code.lint()).isNull()));
    }

    @Test
    @DisplayName("code summaries are stable literal API")
    void summariesAreStableLiteralApi() {
        assertThat(XiniPathCodes.values()).extracting(XiniPathCodes::summary).containsExactly(
                "key defined twice in one file", "key defined again at INI level", "section reopened",
                "path that is a value and a section", "keys that differ only by case or separators",
                "name not in Unicode normal form NFC", "opaque INI name beside a dotted path");
    }

    @Test
    @DisplayName("templates render typed arguments exactly")
    void rendersEveryTemplateAsSpecified() {
        assertAll(
                () -> assertThat(XiniPathCodes.KEY_DEFINED_TWICE.message(
                        Arg.code("path", "server.http.port")).toPlainString())
                        .isEqualTo("key `server.http.port` is defined twice in this file"),
                () -> assertThat(XiniPathCodes.KEY_DEFINED_AGAIN.message(
                        Arg.code("key", "tmp"), Arg.text("winner", "last")).toPlainString())
                        .isEqualTo("key `tmp` is defined again; the last value is used"),
                () -> assertThat(XiniPathCodes.SECTION_REOPENED.message(Arg.code("path", "s")).toPlainString())
                        .isEqualTo("section `s` is reopened"),
                () -> assertThat(XiniPathCodes.VALUE_AND_SECTION.message(Arg.code("path", "a")).toPlainString())
                        .isEqualTo("`a` is a value and a section"),
                () -> assertThat(XiniPathCodes.CONFUSABLE_KEYS.message(
                        Arg.code("a", "Port"), Arg.code("b", "port")).toPlainString())
                        .isEqualTo("keys `Port` and `port` differ only by case or separators"),
                () -> assertThat(XiniPathCodes.NON_NFC_NAME.message(Arg.code("name", "caf\u00E9"))
                        .toPlainString()).isEqualTo("name `caf\u00E9` is not in Unicode normal form NFC"),
                () -> assertThat(XiniPathCodes.OPAQUE_INI_NAME.message(
                        Arg.code("name", "a.b"), Arg.code("file", "legacy.ini"), Arg.code("path", "a.b"))
                        .toPlainString()).isEqualTo("`a.b` is one segment in `legacy.ini` and the path `a.b` here; "
                                + "they are different keys"));
    }

    @Test
    @DisplayName("every path code has an explanation showing its failing input")
    void explanationsShowTheFailingInput() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.KEY_DEFINED_TWICE))
                        .contains("```text\n[s]\na.b = 1\n[s.a]\nb = 2\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.KEY_DEFINED_AGAIN))
                        .contains("tmp = C:\\temp\ntmp = D:\\temp"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.SECTION_REOPENED))
                        .contains("[s]\nx = 1\n[t]\n[s]\ny = 2"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.VALUE_AND_SECTION))
                        .contains("level = INFO\nlevel.sql = DEBUG"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.CONFUSABLE_KEYS))
                        .contains("Port = 1\nport = 2"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.NON_NFC_NAME))
                        .contains("cafe<U+0301> = 1"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPathCodes.OPAQUE_INI_NAME))
                        .contains("; local.ini", "; defaults.xini"));
    }

    @Test
    @DisplayName("explanations contain no invisible or display-altering source characters")
    void explanationsContainOnlyVisibleSourceText() {
        for (final XiniPathCodes code : XiniPathCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation.chars().boxed().toList()).as(code.id())
                            .allMatch(character -> character == '\n' || character >= 0x20),
                    () -> assertThat(explanation.codePoints().boxed().toList()).as(code.id())
                            .noneMatch(character -> (character >= 0x202A && character <= 0x202E)
                                    || (character >= 0x2066 && character <= 0x2069)
                                    || (character >= 0x0300 && character <= 0x036F)));
        }
    }

    /**
     * Verifies one lint's complete policy tuple.
     *
     * @param code lint diagnostic
     * @param name stable lint name
     * @param level default level
     */
    private static void assertLint(@NotNull final XiniPathCodes code, @NotNull final String name,
                                   @NotNull final LintLevel level) {
        assertAll(
                () -> assertThat(code.lint()).isNotNull(),
                () -> assertThat(code.lint().name()).isEqualTo(name),
                () -> assertThat(code.lint().defaultLevel()).isEqualTo(level),
                () -> assertThat(code.lint().group()).isNull());
    }
}
