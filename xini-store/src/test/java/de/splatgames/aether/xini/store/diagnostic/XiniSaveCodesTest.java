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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies save diagnostic declarations, lock ranges and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSaveCodesTest {

    @Test
    @DisplayName("save codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniSaveCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniSaveCodes.codes"),
                new CodeRange(4031, 4035, "file conflicts and write failures"),
                new CodeRange(4037, 4044, "save defects, notes and partial saves"));
    }

    @Test
    @DisplayName("the enum declares thirteen codes in id order")
    void declaresThirteenCodesInIdOrder() {
        assertAll(
                () -> assertThat(XiniSaveCodes.values()).extracting(Enum::name).containsExactly(
                        "FILE_CHANGED_ON_DISK", "FILE_DELETED", "REPLACE_REFUSED", "NOT_ATOMIC", "WRITE_FAILED",
                        "REPARSE_MISMATCH", "VALUE_MISMATCH", "WRITTEN_IN_PLACE", "EDIT_IN_CONDITIONAL_BRANCH",
                        "SAVE_INCOMPLETE", "EXTERNAL_CHANGE_OVERWRITTEN", "STILL_DEFINED_IN_INACTIVE_BRANCH",
                        "INCLUDES_NOT_MOVABLE"),
                () -> assertThat(XiniSaveCodes.values()).extracting(XiniSaveCodes::id).containsExactly(
                        "XINI4031", "XINI4032", "XINI4033", "XINI4034", "XINI4035", "XINI4037", "XINI4038",
                        "XINI4039", "XINI4040", "XINI4041", "XINI4042", "XINI4043",
                        "XINI4044"),
                () -> assertThat(XiniSaveCodes.values()).extracting(XiniSaveCodes::defaultSeverity).containsExactly(
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.BUG,
                        Severity.BUG, Severity.INFO, Severity.INFO, Severity.ERROR, Severity.INFO, Severity.INFO,
                        Severity.ERROR));
    }

    @Test
    @DisplayName("every save code belongs to the XINI space and none is a lint")
    void everyCodeBelongsToSpaceAndIsNotALint() {
        for (final XiniSaveCodes code : XiniSaveCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code).hasToString(code.id()));
        }
    }

    @Test
    @DisplayName("code summaries are stable literal API")
    void summariesAreStableLiteralApi() {
        assertThat(XiniSaveCodes.values()).extracting(XiniSaveCodes::summary).containsExactly(
                "file changed on disk since it was loaded", "file was deleted since it was loaded",
                "file could not be replaced: access denied after all retries",
                "file cannot be replaced atomically here",
                "I/O error while writing", "edited text does not parse back to the edited tree",
                "saved text would not load as the intended value", "file was rewritten in place, not atomically",
                "the edit lies in a conditional branch and is effective only while its condition holds",
                "save stopped after writing some files", "an external modification was overwritten",
                "a removed key is still defined in an inactive branch", "includes do not work from the destination");
    }

    @Test
    @DisplayName("every template renders typed arguments exactly")
    void rendersEveryTemplateAsSpecified() {
        assertAll(
                () -> assertThat(XiniSaveCodes.FILE_CHANGED_ON_DISK.message(Arg.code("file", "server.ini"))
                        .toPlainString()).isEqualTo("`server.ini` changed on disk since it was loaded"),
                () -> assertThat(XiniSaveCodes.FILE_DELETED.message(Arg.code("file", "server.ini"))
                        .toPlainString()).isEqualTo("`server.ini` was deleted since it was loaded"),
                () -> assertThat(XiniSaveCodes.REPLACE_REFUSED.message(Arg.code("file", "server.ini"),
                        Arg.number("attempts", 5), Arg.text("reason", "permission denied")).toPlainString())
                        .isEqualTo("`server.ini` could not be replaced after 5 attempts: permission denied"),
                () -> assertThat(XiniSaveCodes.NOT_ATOMIC.message(Arg.code("file", "server.ini")).toPlainString())
                        .isEqualTo("`server.ini` cannot be replaced atomically here"),
                () -> assertThat(XiniSaveCodes.WRITE_FAILED.message(Arg.code("file", "server.ini"),
                        Arg.text("reason", "permission denied")).toPlainString())
                        .isEqualTo("`server.ini` could not be written: permission denied"),
                () -> assertThat(XiniSaveCodes.REPARSE_MISMATCH.message(Arg.code("file", "server.ini"))
                        .toPlainString()).isEqualTo(
                                "the edited text of `server.ini` does not parse back to the edited tree"),
                () -> assertThat(XiniSaveCodes.VALUE_MISMATCH.message(Arg.code("file", "server.ini"),
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("the saved text of `server.ini` would not load `server.port` as the intended value"),
                () -> assertThat(XiniSaveCodes.WRITTEN_IN_PLACE.message(Arg.code("file", "server.ini"))
                        .toPlainString()).isEqualTo("`server.ini` was rewritten in place, not atomically"),
                () -> assertThat(XiniSaveCodes.EDIT_IN_CONDITIONAL_BRANCH.message(
                        Arg.code("path", "server.port")).toPlainString()).isEqualTo(
                        "the edit of `server.port` lies in a conditional branch and is effective only while its "
                                + "condition holds"),
                () -> assertThat(XiniSaveCodes.SAVE_INCOMPLETE.message(Arg.number("written", 2),
                        Arg.number("total", 3)).toPlainString()).isEqualTo("save stopped after writing 2 of 3 files"),
                () -> assertThat(XiniSaveCodes.EXTERNAL_CHANGE_OVERWRITTEN.message(Arg.code("file", "server.ini"))
                        .toPlainString()).isEqualTo("an external modification of `server.ini` was overwritten"),
                () -> assertThat(XiniSaveCodes.STILL_DEFINED_IN_INACTIVE_BRANCH.message(
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("the removed key `server.port` is still defined in an inactive branch"),
                () -> assertThat(XiniSaveCodes.INCLUDES_NOT_MOVABLE.message(Arg.code("file", "server.ini"),
                        Arg.text("reason", "it lies elsewhere")).toPlainString())
                        .isEqualTo("`server.ini` was not written: it lies elsewhere"));
    }

    @Test
    @DisplayName("explanations exist for errors only")
    void explanationsExistForErrorsOnly() {
        final List<XiniSaveCodes> explained = List.of(XiniSaveCodes.FILE_CHANGED_ON_DISK, XiniSaveCodes.FILE_DELETED,
                XiniSaveCodes.REPLACE_REFUSED, XiniSaveCodes.NOT_ATOMIC, XiniSaveCodes.WRITE_FAILED,
                XiniSaveCodes.SAVE_INCOMPLETE, XiniSaveCodes.INCLUDES_NOT_MOVABLE);
        for (final XiniSaveCodes code : XiniSaveCodes.values()) {
            if (explained.contains(code)) {
                assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id());
            } else {
                assertThat(XiniCodeSpace.SPACE.explanation(code)).isNull();
            }
        }
    }

    @Test
    @DisplayName("the incomplete-save explanation qualifies in-place fallback failures")
    void explainsTheInPlaceFallbackCaveat() {
        assertThat(XiniCodeSpace.SPACE.explanation(XiniSaveCodes.SAVE_INCOMPLETE))
                .contains("an enabled in-place fallback can leave a failed file partly rewritten");
    }

    @Test
    @DisplayName("explanations contain only visible source text")
    void explanationsContainOnlyVisibleSourceText() {
        for (final XiniSaveCodes code : XiniSaveCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            if (explanation != null) {
                assertAll(
                        () -> assertThat(explanation.chars().boxed().toList()).as(code.id())
                                .allMatch(character -> character == '\n' || character >= 0x20),
                        () -> assertThat(explanation.codePoints().boxed().toList()).as(code.id())
                                .noneMatch(character -> (character >= 0x202A && character <= 0x202E)
                                        || (character >= 0x2066 && character <= 0x2069)));
            }
        }
    }
}
