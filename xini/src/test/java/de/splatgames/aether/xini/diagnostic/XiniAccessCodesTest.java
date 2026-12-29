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

package de.splatgames.aether.xini.diagnostic;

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
 * Verifies facade diagnostic declarations, lock ranges and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniAccessCodesTest {

    @Test
    @DisplayName("access declarations match their lock file and explanation requirements")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniAccessCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniAccessCodes.codes"),
                new CodeRange(5_000, 5_004, "typed access"),
                new CodeRange(5_005, 5_006, "function calls"),
                new CodeRange(5_007, 5_009, "enum and computed access, writing functions"),
                new CodeRange(5_010, 5_011, "report limits and internal diagnostics"),
                new CodeRange(5_013, 5_013, "function handles"),
                new CodeRange(5_014, 5_014, "cancellation"));
    }

    @Test
    @DisplayName("access declarations and templates are stable")
    void declarationsAndTemplatesAreStable() {
        assertAll(
                () -> assertThat(XiniAccessCodes.values()).containsExactly(
                        XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.TYPE_MISMATCH,
                        XiniAccessCodes.NOT_REPRESENTABLE,
                        XiniAccessCodes.NOT_LENIENT,
                        XiniAccessCodes.SCRIPT_DENIED,
                        XiniAccessCodes.NOT_A_FUNCTION,
                        XiniAccessCodes.CALL_ARGUMENTS,
                        XiniAccessCodes.ENUM_CONSTANT_UNKNOWN,
                        XiniAccessCodes.NOT_COMPUTED,
                        XiniAccessCodes.WRITE_NOT_ALLOWED,
                        XiniAccessCodes.REPORT_LIMIT_REACHED,
                        XiniAccessCodes.INTERNAL_ERROR,
                        XiniAccessCodes.SIGNATURE_CHANGED,
                        XiniAccessCodes.CANCELLED),
                () -> assertThat(XiniAccessCodes.values()).extracting(XiniAccessCodes::id)
                        .containsExactly("XINI5000", "XINI5001", "XINI5002", "XINI5003", "XINI5004", "XINI5005",
                                "XINI5006", "XINI5007", "XINI5008", "XINI5009", "XINI5010", "XINI5011",
                                "XINI5013", "XINI5014"),
                () -> assertThat(XiniAccessCodes.values()).extracting(XiniAccessCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.INFO, Severity.BUG, Severity.ERROR, Severity.ERROR),
                () -> assertThat(XiniAccessCodes.NOT_A_FUNCTION.message(Arg.code("path", "a.b")).toPlainString())
                        .isEqualTo("`a.b` is not a function"),
                () -> assertThat(XiniAccessCodes.CALL_ARGUMENTS.message(
                        Arg.text("detail", "argument 2 of `a.b` must be long, found string")).toPlainString())
                        .isEqualTo("argument 2 of `a.b` must be long, found string"),
                () -> assertThat(XiniAccessCodes.WRITE_NOT_ALLOWED.message(Arg.code("path", "a.b"),
                        Arg.text("reason", "a snapshot cannot be changed")).toPlainString())
                        .isEqualTo("`a.b` may not write keys: a snapshot cannot be changed"),
                () -> assertThat(XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "a.b")).toPlainString())
                        .isEqualTo("key `a.b` does not exist"),
                () -> assertThat(XiniAccessCodes.TYPE_MISMATCH.message(Arg.code("key", "a.b"),
                        Arg.type("found", "string"), Arg.type("expected", "int")).toPlainString())
                        .isEqualTo("`a.b` is of type `string`, the application reads it as `int`"),
                () -> assertThat(XiniAccessCodes.NOT_REPRESENTABLE.message(
                        Arg.code("key", "a.b"), Arg.type("expected", "int")).toPlainString())
                        .isEqualTo("`a.b` does not fit `int`"),
                () -> assertThat(XiniAccessCodes.NOT_LENIENT.message(
                        Arg.code("key", "a.b"), Arg.type("expected", "int")).toPlainString())
                        .isEqualTo("`a.b` cannot be read leniently as `int`"),
                () -> assertThat(XiniAccessCodes.ENUM_CONSTANT_UNKNOWN.message(
                        Arg.code("key", "a.b"), Arg.type("expected", "enum Mode")).toPlainString())
                        .isEqualTo("`a.b` names no constant of `enum Mode`"),
                () -> assertThat(XiniAccessCodes.NOT_COMPUTED.message(
                        Arg.path("path", "a.b")).toPlainString())
                        .isEqualTo("a.b is not a computed value"),
                () -> assertThat(XiniAccessCodes.SCRIPT_DENIED.message(Arg.code("key", "a.b")).toPlainString())
                        .isEqualTo("computed key `a.b` cannot be read: scripts are not allowed for its file"),
                () -> assertThat(XiniAccessCodes.REPORT_LIMIT_REACHED.message(
                        Arg.number("count", 50), Arg.text("kind", "errors"), Arg.number("max", 100)).toPlainString())
                        .isEqualTo("50 further errors not reported; a load reports at most 100"),
                () -> assertThat(XiniAccessCodes.INTERNAL_ERROR.message().toPlainString()).isEqualTo("internal error"));
    }

    @Test
    @DisplayName("access explanations are bundled, unfiltered and visible")
    void explanationsAreBundledUnfilteredAndVisible() {
        assertThat(XiniCodeSpace.SPACE.explanation(XiniAccessCodes.KEY_MISSING)).startsWith("# XINI5000")
                .contains("server.prot");
        assertThat(XiniCodeSpace.SPACE.explanation(XiniAccessCodes.SCRIPT_DENIED)).startsWith("# XINI5004")
                .contains("${ cpus * 2 }");
        for (final XiniAccessCodes code : XiniAccessCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            if (code == XiniAccessCodes.REPORT_LIMIT_REACHED || code == XiniAccessCodes.INTERNAL_ERROR) {
                assertThat(explanation).isNull();
            } else {
                assertThat(explanation).isNotNull();
                assertThat(explanation.chars().boxed())
                        .allMatch(character -> character == '\n' || character >= 0x20);
            }
        }
    }
}
