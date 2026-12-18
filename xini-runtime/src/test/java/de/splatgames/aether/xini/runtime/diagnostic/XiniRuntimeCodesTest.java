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

package de.splatgames.aether.xini.runtime.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies runtime diagnostic declarations, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniRuntimeCodesTest {

    @Test
    @DisplayName("runtime codes match their lock range")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniRuntimeCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniRuntimeCodes.codes"),
                new CodeRange(3001, 3027, "script execution"));
    }

    @Test
    @DisplayName("the enum declares the consecutive runtime range in identifier order")
    void declaresCodesInOrder() {
        assertThat(XiniRuntimeCodes.values()).extracting(XiniRuntimeCodes::id).containsExactly(
                "XINI3001", "XINI3002", "XINI3003", "XINI3004", "XINI3005", "XINI3006", "XINI3007",
                "XINI3008", "XINI3009", "XINI3010", "XINI3011", "XINI3012", "XINI3013", "XINI3014",
                "XINI3015", "XINI3016", "XINI3017", "XINI3018", "XINI3019", "XINI3020", "XINI3021",
                "XINI3022", "XINI3023", "XINI3024", "XINI3025", "XINI3026", "XINI3027");
        assertThat(XiniRuntimeCodes.values()).extracting(XiniRuntimeCodes::lint).containsOnlyNulls();
    }

    @Test
    @DisplayName("only an escaped internal defect has bug severity")
    void declaresSeverities() {
        assertThat(XiniRuntimeCodes.values()).allSatisfy(code -> {
            final Severity expected = code == XiniRuntimeCodes.INTERNAL_FAILURE ? Severity.BUG : Severity.ERROR;
            assertThat(code.defaultSeverity()).isEqualTo(expected);
        });
    }

    @Test
    @DisplayName("all runtime templates render their named arguments literally")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniRuntimeCodes.INTEGER_OVERFLOW.message(
                        Arg.type("type", "int"), Arg.code("op", "+")).toPlainString())
                        .isEqualTo("`int` overflow in `+`"),
                () -> assertThat(XiniRuntimeCodes.DIVISION_BY_ZERO.message().toPlainString())
                        .isEqualTo("division by zero"),
                () -> assertThat(XiniRuntimeCodes.SHIFT_OUT_OF_RANGE.message(
                        Arg.number("count", 32), Arg.type("type", "int")).toPlainString())
                        .isEqualTo("shift count 32 out of range for `int`"),
                () -> assertThat(XiniRuntimeCodes.INDEX_OUT_OF_RANGE.message(
                        Arg.number("index", 4), Arg.number("length", 3)).toPlainString())
                        .isEqualTo("index 4 out of range for length 3"),
                () -> assertThat(XiniRuntimeCodes.KEY_NOT_IN_MAP.message(
                        Arg.text("key", "missing")).toPlainString())
                        .isEqualTo("key missing is not in the map"),
                () -> assertThat(XiniRuntimeCodes.CONVERSION_FAILED.message(
                        Arg.text("value", "large value"), Arg.type("type", "u8")).toPlainString())
                        .isEqualTo("large value cannot be converted to `u8`"),
                () -> assertThat(XiniRuntimeCodes.ABSENT_VALUE.message(
                        Arg.text("method", "unwrap"), Arg.text("detail", "")).toPlainString())
                        .isEqualTo("unwrap on an absent value"),
                () -> assertThat(XiniRuntimeCodes.UNHANDLED_ERROR.message(
                        Arg.text("path", "app.port"), Arg.text("error", "invalid port")).toPlainString())
                        .isEqualTo("unhandled error in computed value app.port: invalid port"),
                () -> assertThat(XiniRuntimeCodes.EXPLICIT_FAILURE.message(
                        Arg.text("message", "feature disabled")).toPlainString())
                        .isEqualTo("feature disabled"),
                () -> assertThat(XiniRuntimeCodes.EVALUATION_CYCLE.message(
                        Arg.text("path", "a"), Arg.text("chain", "a -> b -> a")).toPlainString())
                        .isEqualTo("a needs its own value: a -> b -> a"),
                () -> assertThat(XiniRuntimeCodes.STEP_LIMIT.message(
                        Arg.number("limit", 100), Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("step limit of 100 exceeded while evaluating app.port"),
                () -> assertThat(XiniRuntimeCodes.CALL_DEPTH_LIMIT.message(
                        Arg.number("limit", 32)).toPlainString())
                        .isEqualTo("call depth limit of 32 exceeded"),
                () -> assertThat(XiniRuntimeCodes.ALLOCATION_LIMIT.message(
                        Arg.text("detail", "list length 9")).toPlainString())
                        .isEqualTo("allocation limit exceeded (list length 9)"),
                () -> assertThat(XiniRuntimeCodes.OUTPUT_LIMIT.message(
                        Arg.number("limit", 0)).toPlainString())
                        .isEqualTo("output limit of 0 characters exceeded"),
                () -> assertThat(XiniRuntimeCodes.DEADLINE.message(
                        Arg.text("duration", "PT1S"), Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("deadline of PT1S exceeded while evaluating app.port"),
                () -> assertThat(XiniRuntimeCodes.CANCELLED.message(
                        Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("evaluation of app.port was cancelled"),
                () -> assertThat(XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED.message(
                        Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("evaluation of app.port nests too deeply"),
                () -> assertThat(XiniRuntimeCodes.HOST_FUNCTION_FAILED.message(
                        Arg.code("name", "host::lookup"), Arg.text("reason", "returned null")).toPlainString())
                        .isEqualTo("host function `host::lookup` failed: returned null"),
                () -> assertThat(XiniRuntimeCodes.SCRIPT_DENIED.message(
                        Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("app.port is a script in a file where scripts do not run"),
                () -> assertThat(XiniRuntimeCodes.SECRET_READ.message(
                        Arg.text("path", "db.password")).toPlainString())
                        .isEqualTo("db.password is secret and cannot be read from a value that is not `secret`"),
                () -> assertThat(XiniRuntimeCodes.WRITE_REFUSED.message(
                        Arg.text("path", "app.port"), Arg.text("reason", "the host did not grant writing it"))
                        .toPlainString())
                        .isEqualTo("cannot write app.port: the host did not grant writing it"),
                () -> assertThat(XiniRuntimeCodes.CHECK_FAILED.message(
                        Arg.text("path", "checks.port"), Arg.text("message", "must be positive")).toPlainString())
                        .isEqualTo("check checks.port failed: must be positive"),
                () -> assertThat(XiniRuntimeCodes.UNRESPONSIVE.message(
                        Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("evaluation of app.port did not respond to cancellation"),
                () -> assertThat(XiniRuntimeCodes.CONSTANT_FAILED.message(
                        Arg.text("name", "base"), Arg.text("trap", "division by zero")).toPlainString())
                        .isEqualTo("constant base could not be evaluated: division by zero"),
                () -> assertThat(XiniRuntimeCodes.RETURNED_ERROR.message(
                        Arg.text("path", "deploy"), Arg.text("error", "offline")).toPlainString())
                        .isEqualTo("function deploy returned an error: offline"),
                () -> assertThat(XiniRuntimeCodes.INTERNAL_FAILURE.message(
                        Arg.text("path", "app.port")).toPlainString())
                        .isEqualTo("evaluation of app.port failed with an internal error"));
    }

    @Test
    @DisplayName("explanations describe host outcome mismatches and checks at load")
    void explainsHostOutcomesAndLoadChecks() {
        final String hostFailure = XiniRuntimeCodes.HOST_FUNCTION_FAILED.space()
                .explanation(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        final String checkFailure = XiniRuntimeCodes.CHECK_FAILED.space().explanation(XiniRuntimeCodes.CHECK_FAILED);

        assertAll(
                () -> assertThat(hostFailure).contains("does not fit its declared result type"),
                () -> assertThat(checkFailure).contains("allow file", "load error", "mutating function"));
    }

    @Test
    @DisplayName("runtime declarations use the shared XINI code-space identity")
    void usesSharedCodeSpace() {
        assertThat(XiniRuntimeCodes.INTEGER_OVERFLOW.space())
                .isSameAs(XiniScriptCodes.UNKNOWN_TYPE.space());
    }

    @Test
    @DisplayName("error explanations start with their id and contain visible prose")
    void explanationsAreVisibleProse() {
        for (final XiniRuntimeCodes code : XiniRuntimeCodes.values()) {
            if (code == XiniRuntimeCodes.INTERNAL_FAILURE) {
                continue;
            }
            final String explanation = code.space().explanation(code);
            assertThat(explanation).startsWith("# " + code.id()).doesNotContain("```");
            assertThat(explanation.codePoints().boxed().toList()).allMatch(character -> character == '\n'
                    || (character >= 0x20 && !Character.isISOControl(character)
                    && Character.getType(character) != Character.FORMAT));
        }
    }
}
