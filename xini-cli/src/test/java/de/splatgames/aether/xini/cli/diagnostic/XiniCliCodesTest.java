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

package de.splatgames.aether.xini.cli.diagnostic;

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
 * Verifies the command-line declarations, their templates, their lock file and their explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCliCodesTest {

    @Test
    @DisplayName("command-line declarations match their lock file and explanation requirements")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniCliCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniCliCodes.codes"),
                new CodeRange(7_100, 7_112, "command line"), new CodeRange(7_150, 7_154, "migration"));
    }

    @Test
    @DisplayName("command-line declarations have stable identifiers and severities")
    void identifiersAndSeveritiesAreStable() {
        assertAll(
                () -> assertThat(XiniCliCodes.values()).extracting(XiniCliCodes::id)
                        .containsExactly("XINI7100", "XINI7101", "XINI7102", "XINI7103", "XINI7104", "XINI7105",
                                "XINI7106", "XINI7107", "XINI7108", "XINI7109", "XINI7110",
                                "XINI7111", "XINI7112", "XINI7150", "XINI7151", "XINI7152", "XINI7153",
                                "XINI7154"),
                () -> assertThat(XiniCliCodes.values()).extracting(XiniCliCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.BUG, Severity.ERROR),
                () -> assertThat(XiniCliCodes.UNKNOWN_COMMAND.toString()).isEqualTo("XINI7100"));
    }

    @Test
    @DisplayName("every command-line template renders its arguments")
    void templatesRender() {
        assertAll(
                () -> assertThat(XiniCliCodes.UNKNOWN_COMMAND.message(Arg.code("command", "chek")).toPlainString())
                        .isEqualTo("unknown command `chek`; expected `check`, `explain`, `export`, `format` or "
                                + "`migrate`"),
                () -> assertThat(XiniCliCodes.NO_COMMAND.message().toPlainString())
                        .isEqualTo("no command given; run `xini --help`"),
                () -> assertThat(XiniCliCodes.EXPLAIN_ARITY.message(Arg.number("count", 2)).toPlainString())
                        .isEqualTo("`explain` takes one diagnostic code, found 2"),
                () -> assertThat(XiniCliCodes.UNKNOWN_ERROR_CODE.message(
                        Arg.code("code", "XINI3001"), Arg.text("message", "a {b} c")).toPlainString())
                        .isEqualTo("the loader reported `XINI3001`, which this command line does not know: a {b} c"),
                () -> assertThat(XiniCliCodes.UNKNOWN_WARNING_CODE.message(
                        Arg.code("code", "XINI3002"), Arg.text("message", "m")).toPlainString())
                        .isEqualTo("the loader reported `XINI3002`, which this command line does not know: m"),
                () -> assertThat(XiniCliCodes.NOT_FORMATTED.message(Arg.code("file", "a.xini")).toPlainString())
                        .isEqualTo("`a.xini` is not formatted"),
                () -> assertThat(XiniCliCodes.UNKNOWN_OPTION.message(Arg.code("option", "--x"),
                        Arg.code("command", "format")).toPlainString())
                        .isEqualTo("unknown option `--x` for `format`"),
                () -> assertThat(XiniCliCodes.MISSING_OPERAND.message(Arg.code("command", "format"),
                        Arg.text("what", "a file or directory")).toPlainString())
                        .isEqualTo("`format` needs a file or directory"),
                () -> assertThat(XiniCliCodes.READ_FAILED.message(Arg.code("file", "a.xini"),
                        Arg.text("reason", "r")).toPlainString())
                        .isEqualTo("cannot read `a.xini`: r"),
                () -> assertThat(XiniCliCodes.WRITE_FAILED.message(Arg.code("file", "a.xini"),
                        Arg.text("reason", "r")).toPlainString())
                        .isEqualTo("cannot write `a.xini`: r"),
                () -> assertThat(XiniCliCodes.OUTPUT_COLLISION.message(Arg.code("first", "a.ini"),
                        Arg.code("second", "a.xini"), Arg.code("output", "a.json")).toPlainString())
                        .isEqualTo("`a.ini` and `a.xini` both export to `a.json`"),
                () -> assertThat(XiniCliCodes.INPUT_IN_OUTPUT.message(Arg.code("input", "a.xini"),
                        Arg.code("directory", ".")).toPlainString())
                        .isEqualTo("`a.xini` is read by this export and lies in, or would be overwritten through,"
                                + " the output directory `.`"));
    }

    @Test
    @DisplayName("every command-line code but a bug has an explanation, and a bug has none")
    void everyCodeIsExplained() {
        for (final XiniCliCodes code : XiniCliCodes.values()) {
            if (code.defaultSeverity() == Severity.BUG) {
                assertThat(XiniCodeSpace.SPACE.explanation(code)).as(code.id()).isNull();
            } else {
                assertThat(XiniCodeSpace.SPACE.explanation(code)).as(code.id()).startsWith("# " + code.id());
            }
        }
    }
}
