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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies model include diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniIncludeCodesTest {

    @Test
    @DisplayName("include codes match their lock ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniIncludeCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniIncludeCodes.codes"),
                new CodeRange(1401, 1413, "include graph and precedence"),
                new CodeRange(1415, 1423, "include portability, request limits, prefixes and ambiguity"));
    }

    @Test
    @DisplayName("the enum declares include codes in identifier order")
    void declaresCodesInOrder() {
        assertAll(
                () -> assertThat(XiniIncludeCodes.values()).extracting(Enum::name).containsExactly(
                        "INVALID_INCLUDE_PATH", "INCLUDE_OPTION_RESERVED", "INCLUDE_NOT_FOUND",
                        "INCLUDE_OUTSIDE_ROOTS", "FILE_UNREADABLE", "INCLUDE_CYCLE", "INCLUDE_TOO_DEEP",
                        "TOO_MANY_FILES", "FILE_TOO_LARGE", "INCLUDE_RANKS_BELOW", "DUPLICATE_INCLUDE",
                        "LOAD_TOO_LARGE", "INCLUDE_CASE_MISMATCH", "NON_PORTABLE_INCLUDE", "TOO_MANY_INCLUDE_REQUESTS",
                        "RESERVED_SCHEME", "UNKNOWN_LIBRARY_MODULE", "UNKNOWN_INCLUDE_PREFIX",
                        "MALFORMED_LIBRARY_REQUEST", "LIBRARY_INTEGRITY", "ALWAYS_LOADED_INCLUDE", "INCLUDE_AMBIGUOUS"),
                () -> assertThat(XiniIncludeCodes.values()).extracting(XiniIncludeCodes::id).containsExactly(
                        "XINI1401", "XINI1402", "XINI1403", "XINI1404", "XINI1405", "XINI1406",
                        "XINI1407", "XINI1408", "XINI1409", "XINI1410", "XINI1411", "XINI1412",
                        "XINI1413", "XINI1415", "XINI1416", "XINI1417", "XINI1418", "XINI1419", "XINI1420", "XINI1421",
                        "XINI1422", "XINI1423"),
                () -> assertThat(XiniIncludeCodes.values()).extracting(XiniIncludeCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.WARNING, Severity.WARNING, Severity.ERROR, Severity.WARNING, Severity.WARNING,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.WARNING, Severity.ERROR),
                () -> assertThat(XiniIncludeCodes.values()).extracting(XiniIncludeCodes::summary).containsExactly(
                        "invalid include path", "text after an include path", "included file that does not exist",
                        "include path outside the allowed roots", "file that cannot be read", "include cycle",
                        "includes nested too deeply", "too many files in one load",
                        "file larger than the size limit", "include that does not change precedence",
                        "file included twice by one file", "files of a load too large in total",
                        "include path differs from the file name only by case",
                        "include path that is not portable", "too many include requests in one load",
                        "include prefix reserved for the standard library", "unknown standard library module",
                        "unknown include prefix", "malformed standard library request",
                        "standard library module failed its integrity check",
                        "include of a module that is always loaded",
                        "include that more than one member could answer"));
    }

    @Test
    @DisplayName("codes share the XINI space and declare only the case-mismatch, portability and prelude-include lints")
    void metadataIsStable() {
        assertAll(
                () -> assertThat(XiniIncludeCodes.INVALID_INCLUDE_PATH.space()).isSameAs(XiniCodeSpace.SPACE),
                () -> assertThat(XiniIncludeCodes.NON_PORTABLE_INCLUDE.space()).isSameAs(XiniCodeSpace.SPACE),
                () -> assertThat(XiniIncludeCodes.INVALID_INCLUDE_PATH.lint()).isNull(),
                () -> assertThat(XiniIncludeCodes.FILE_UNREADABLE.lint()).isNull(),
                () -> assertThat(XiniIncludeCodes.FILE_TOO_LARGE.lint()).isNull(),
                () -> assertThat(XiniIncludeCodes.INCLUDE_CASE_MISMATCH.lint().name())
                        .isEqualTo("include-case-mismatch"),
                () -> assertThat(XiniIncludeCodes.INCLUDE_CASE_MISMATCH.lint().defaultLevel())
                        .isEqualTo(LintLevel.DENY),
                () -> assertThat(XiniIncludeCodes.INCLUDE_CASE_MISMATCH.lint().group()).isNull(),
                () -> assertThat(Arrays.stream(XiniIncludeCodes.values()).filter(code -> code.lint() != null))
                        .containsExactly(XiniIncludeCodes.INCLUDE_CASE_MISMATCH,
                                XiniIncludeCodes.NON_PORTABLE_INCLUDE, XiniIncludeCodes.ALWAYS_LOADED_INCLUDE),
                () -> assertThat(XiniIncludeCodes.NON_PORTABLE_INCLUDE.lint().name())
                        .isEqualTo("non-portable-include"),
                () -> assertThat(XiniIncludeCodes.NON_PORTABLE_INCLUDE.lint().defaultLevel())
                        .isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniIncludeCodes.NON_PORTABLE_INCLUDE.lint().group()).isNull(),
                () -> assertThat(XiniIncludeCodes.INVALID_INCLUDE_PATH).hasToString("XINI1401"));
    }

    @Test
    @DisplayName("templates render path and reason arguments literally")
    void templatesRenderLiterally() {
        assertAll(
                () -> assertThat(XiniIncludeCodes.INVALID_INCLUDE_PATH.message(
                        Arg.text("reason", "glob includes are reserved")).toPlainString())
                        .isEqualTo("invalid include path: glob includes are reserved"),
                () -> assertThat(XiniIncludeCodes.INCLUDE_CASE_MISMATCH.message(
                        Arg.path("request", "Base.xini"), Arg.path("actual", "base.xini")).toPlainString())
                        .isEqualTo("include path differs from the file name only by case: "
                                + "\"Base.xini\" names \"base.xini\""),
                () -> assertThat(XiniIncludeCodes.NON_PORTABLE_INCLUDE.message(
                        Arg.path("path", "C:\\conf\\base.xini"),
                        Arg.text("reason", "it contains a backslash and is absolute")).toPlainString())
                        .isEqualTo("include path \"C:\\conf\\base.xini\" is not portable: "
                                + "it contains a backslash and is absolute"));
    }

    @Test
    @DisplayName("explanations show failing input using only visible ASCII")
    void explanationsShowFailingVisibleInput() {
        final String invalid = XiniCodeSpace.SPACE.explanation(XiniIncludeCodes.INVALID_INCLUDE_PATH);
        final String portable = XiniCodeSpace.SPACE.explanation(XiniIncludeCodes.NON_PORTABLE_INCLUDE);
        assertAll(
                () -> assertThat(invalid).contains("#include 'https://example.org/base.xini'",
                        "#include 'conf.d/*.xini'", "#include 'nul'"),
                () -> assertThat(portable).contains("#include 'conf\\db.xini'",
                        "#include '/etc/app/base.xini'"),
                () -> assertThat((invalid + portable).chars().boxed().toList())
                        .allMatch(character -> character == '\n' || (character >= 0x20 && character <= 0x7E)));
    }

    @Test
    @DisplayName("explanations state the file-size remedy and locationless source rule")
    void explanationsContainRequiredGuidance() throws IOException {
        assertAll(
                () -> assertThat(explanation("XINI1405")).contains("No source sample is shown"),
                () -> assertThat(explanation("XINI1409")).contains("LoadLimits.withMaxFileBytes(int)"));
    }

    @Test
    @DisplayName("file diagnostics retain stable identifiers severities and templates")
    void stableDeclarations() {
        assertAll(
                () -> assertThat(XiniIncludeCodes.FILE_UNREADABLE.id()).isEqualTo("XINI1405"),
                () -> assertThat(XiniIncludeCodes.FILE_TOO_LARGE.id()).isEqualTo("XINI1409"),
                () -> assertThat(XiniIncludeCodes.FILE_UNREADABLE.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(XiniIncludeCodes.FILE_TOO_LARGE.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(XiniIncludeCodes.FILE_UNREADABLE.message(
                        Arg.path("path", "app.ini"), Arg.text("reason", "not found")).toPlainString())
                        .isEqualTo("file app.ini cannot be read: not found"),
                () -> assertThat(XiniIncludeCodes.FILE_TOO_LARGE.message(
                        Arg.path("path", "app.ini"), Arg.number("limit", 4)).toPlainString())
                        .isEqualTo("file app.ini is larger than 4 bytes"));
    }

    /**
     * Reads one bundled diagnostic explanation as UTF-8 text.
     *
     * @param code diagnostic identifier
     * @return explanation text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String explanation(@NotNull final String code) throws IOException {
        final String path = "/META-INF/aether-nodes/explain/XINI/" + code + ".md";
        try (InputStream stream = Objects.requireNonNull(
                XiniIncludeCodesTest.class.getResourceAsStream(path), "bundled explanation " + code)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
