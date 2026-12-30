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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests generic non-throwing access results and exact captured-exception identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResultTest {

    @Test
    @DisplayName("a successful result contains only its non-null value")
    void successContainsOnlyTheNonNullValue() {
        final XiniConfig config = Xini.parse("#xini 1\nworkers = 8\n");
        final XiniResult<Integer> result = config.tryGet("workers", Integer.class);
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.valueOrNull()).isEqualTo(8),
                () -> assertThat(result.valueOrThrow()).isEqualTo(8),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(result.render()).isEmpty(),
                () -> assertThat(result.render(XiniRender.terminal())).isEmpty(),
                () -> assertThat(result.toString()).isEqualTo("XiniResult[success]"));
    }

    @Test
    @DisplayName("missing and wrong-type failures expose matching codes and exception types")
    void missingAndWrongTypeFailuresExposeMatchingCodesAndConcreteTypes() {
        final XiniConfig config = Xini.parse("#xini 1\nname = host\n");
        final XiniResult<String> missing = config.tryGet("missing", String.class);
        final XiniResult<Integer> wrongType = config.tryGet("name", Integer.class);
        assertAll(
                () -> assertFailure(missing, "XINI5000", XiniMissingKeyException.class),
                () -> assertFailure(wrongType, "XINI5001", XiniTypeException.class),
                () -> assertThat(wrongType.render()).contains("XINI5001"),
                () -> assertThat(wrongType.toString()).doesNotContain("host"));
    }

    @Test
    @DisplayName("a denied script is captured without exposing its source")
    void deniedScriptIsCapturedWithoutItsSource() {
        final XiniConfig config = Xini.parse("#xini 1\nworkers = ${ cpus * 2 }\n");
        final XiniResult<Integer> result = config.tryGet("workers", Integer.class);
        assertAll(
                () -> assertFailure(result, "XINI5004", XiniScriptDeniedException.class),
                () -> assertThat(result.render()).doesNotContain("cpus * 2"),
                () -> assertThat(result.toString()).doesNotContain("cpus * 2"));
    }

    @Test
    @DisplayName("a successful binding retains warning diagnostics without exposing its value")
    void successfulBindingRetainsWarningDiagnostics() {
        final XiniResult<ExampleRecord> result = Xini.parse("""
                #xini 1
                [s]
                value = visible
                extra = 1
                """).section("s").tryBind(ExampleRecord.class, BindOptions.defaults().warnUnknownKeys());
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.valueOrThrow()).isEqualTo(new ExampleRecord("visible")),
                () -> assertThat(result.codes()).containsExactly("XINI5053"),
                () -> assertThat(result.diagnostics()).singleElement()
                        .extracting(XiniDiagnostic::severity).isEqualTo(XiniDiagnostic.Severity.WARNING),
                () -> assertThat(result.render()).contains("XINI5053"),
                () -> assertThat(result.toString()).isEqualTo("XiniResult[success, 1 diagnostics]")
                        .doesNotContain("visible"));
    }

    @Test
    @DisplayName("programming errors still throw before a result exists")
    void programmingErrorsStillThrowBeforeAResultExists() {
        final XiniConfig config = Xini.parse("#xini 1\nkey = value\n");
        assertAll(
                () -> assertThatThrownBy(() -> config.tryGet(null, String.class))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> config.tryGet("key", null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> config.tryGet(".", String.class))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> config.tryGet("key", Thread.class))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    /**
     * Verifies one failed result and that every throwing access reuses the captured instance.
     *
     * @param result failed result
     * @param code expected first code
     * @param type expected concrete exception type
     */
    private static void assertFailure(@NotNull final XiniResult<?> result, @NotNull final String code,
                                      @NotNull final Class<? extends XiniException> type) {
        final Throwable first = catchThrowable(result::valueOrThrow);
        final Throwable second = catchThrowable(result::valueOrThrow);
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.valueOrNull()).isNull(),
                () -> assertThat(result.codes()).containsExactly(code),
                () -> assertThat(result.diagnostics()).singleElement()
                        .extracting(XiniDiagnostic::code).isEqualTo(code),
                () -> assertThat(first).isInstanceOf(type),
                () -> assertThat(second).isSameAs(first));
    }

    /**
     * Unsupported class used to distinguish programming errors from access failures.
     *
     * @param value arbitrary component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ExampleRecord(@NotNull String value) {
    }
}
