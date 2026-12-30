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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies write-planning diagnostic declarations and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniWriteCodesTest {

    @Test
    @DisplayName("write codes match their lock ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniWriteCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniWriteCodes.codes"),
                new CodeRange(4000, 4009, "write planning"),
                new CodeRange(4012, 4012, "quantity insertion"),
                new CodeRange(4013, 4013, "unresolved include"));
    }

    @Test
    @DisplayName("the enum declares twelve stable codes in id order")
    void declaresStableCodesInIdOrder() {
        assertAll(
                () -> assertThat(XiniWriteCodes.values()).extracting(Enum::name).containsExactly(
                        "READ_ONLY", "TYPE_MISMATCH", "NOT_SETTABLE", "NOT_WRITABLE", "REFUSED_BY_POLICY",
                        "NOT_INI_TEXT", "UNENCODABLE", "REQUIRED", "OUTSIDE_GRAPH", "DEPRECATED_WRITTEN",
                        "QUANTITY_TYPE_UNNAMED", "INCLUDE_UNRESOLVED"),
                () -> assertThat(XiniWriteCodes.values()).extracting(XiniWriteCodes::id).containsExactly(
                        "XINI4000", "XINI4001", "XINI4002", "XINI4003", "XINI4004", "XINI4005", "XINI4006",
                        "XINI4007", "XINI4008", "XINI4009", "XINI4012", "XINI4013"),
                () -> assertThat(XiniWriteCodes.values()).extracting(XiniWriteCodes::defaultSeverity).containsExactly(
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING,
                        Severity.ERROR, Severity.ERROR));
    }

    @Test
    @DisplayName("write templates render typed arguments exactly once")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniWriteCodes.READ_ONLY.message(
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("`server.port` is read-only"),
                () -> assertThat(XiniWriteCodes.TYPE_MISMATCH.message(
                        Arg.code("path", "server.port"), Arg.code("expected", "int"),
                        Arg.code("found", "string")).toPlainString())
                        .isEqualTo("`server.port` has type `int`, the value is `string`"),
                () -> assertThat(XiniWriteCodes.NOT_SETTABLE.message(
                        Arg.code("path", "server.port"), Arg.text("form", "a computed value")).toPlainString())
                        .isEqualTo("`server.port` is a computed value and cannot be set"),
                () -> assertThat(XiniWriteCodes.NOT_WRITABLE.message(
                        Arg.code("target", "server.port"), Arg.text("reason", "the file is read-only")).toPlainString())
                        .isEqualTo("`server.port` cannot be written: the file is read-only"),
                () -> assertThat(XiniWriteCodes.REFUSED_BY_POLICY.message(
                        Arg.code("path", "server.port"), Arg.text("reason", "host denied")).toPlainString())
                        .isEqualTo("the change of `server.port` was refused: host denied"),
                () -> assertThat(XiniWriteCodes.NOT_INI_TEXT.message(
                        Arg.code("path", "server.port"), Arg.code("file", "mem:/app.ini"),
                        Arg.text("reason", "no representation")).toPlainString())
                        .isEqualTo("`server.port` cannot be written to the INI file `mem:/app.ini`: "
                                + "no representation"),
                () -> assertThat(XiniWriteCodes.UNENCODABLE.message(
                        Arg.code("path", "server.port"), Arg.code("charset", "UTF-8")).toPlainString())
                        .isEqualTo("the value of `server.port` contains a character that `UTF-8` cannot encode"),
                () -> assertThat(XiniWriteCodes.REQUIRED.message(
                        Arg.code("path", "server.port")).toPlainString())
                        .isEqualTo("`server.port` is required and cannot be removed"),
                () -> assertThat(XiniWriteCodes.OUTSIDE_GRAPH.message(
                        Arg.code("file", "mem:/other.xini")).toPlainString())
                        .isEqualTo("`mem:/other.xini` is not part of the load graph"),
                () -> assertThat(XiniWriteCodes.DEPRECATED_WRITTEN.message(
                        Arg.code("path", "server.port"), Arg.code("message", "use server.bind")).toPlainString())
                        .isEqualTo("`server.port` is deprecated: `use server.bind`"),
                () -> assertThat(XiniWriteCodes.QUANTITY_TYPE_UNNAMED.message(
                        Arg.code("file", "mem:/app.xini"), Arg.code("type", "Ticks"),
                        Arg.code("path", "server.delay")).toPlainString())
                        .isEqualTo("`mem:/app.xini` cannot name the quantity type `Ticks` of `server.delay`"),
                () -> assertThat(XiniWriteCodes.INCLUDE_UNRESOLVED.message(
                        Arg.code("path", "server.port"), Arg.code("request", "base.xini")).toPlainString())
                        .isEqualTo("`server.port` cannot be changed: the include of `base.xini` could not be loaded"));
    }

    @Test
    @DisplayName("summaries and code-space ownership are stable")
    void summariesAndOwnershipAreStable() {
        assertThat(XiniWriteCodes.values()).extracting(XiniWriteCodes::summary).containsExactly(
                "key or section is read-only", "value does not fit the type of the key",
                "computed key, function or check cannot be set", "defining file is not writable",
                "change refused by the write policy, or the policy's target is not legal",
                "value cannot be written at INI level",
                "value contains a character the file's charset cannot encode", "required key cannot be removed",
                "target file is not part of the load graph", "a deprecated key was written",
                "a new key of a quantity type cannot be written: the target file cannot name the quantity type",
                "a configuration with an include that could not be loaded cannot be changed");
        for (final XiniWriteCodes code : XiniWriteCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code).hasToString(code.id()),
                    () -> assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id()));
        }
    }
}
