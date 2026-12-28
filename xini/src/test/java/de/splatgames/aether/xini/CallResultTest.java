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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests {@link XiniCallResult} on its own: the three outcomes of a call and the refusal before one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal")
class CallResultTest {

    /**
     * Work of a run, distinct from {@link ScriptStats#none()}.
     */
    @NotNull
    private static final ScriptStats STATS = ScriptStats.of(7, 2, 3, 0, Duration.ofMillis(5));

    /**
     * Captures the refusal of a call with an argument of the wrong type.
     *
     * @return the exception
     */
    @NotNull
    private static XiniTypeException refusal() {
        final XiniFunction twice = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nfn twice(x: long) -> long = x * 2\n"))
                .function("twice");
        return assertThatExceptionOfType(XiniTypeException.class).isThrownBy(() -> twice.call("five")).actual();
    }

    @Test
    @DisplayName("a delivered value is returned by every accessor and no error is reported")
    void value() {
        final List<XiniPath> written = new ArrayList<>(List.of(XiniPath.parse("a.b")));
        final XiniCallResult result = XiniCallResult.success(XiniValue.of(4L), STATS, written);
        written.clear();

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.render()).isEmpty();
        assertThat(result.hasValue()).isTrue();
        assertThat(result.valueOrNull()).isEqualTo(XiniValue.of(4L));
        assertThat(result.valueOrThrow()).isEqualTo(XiniValue.of(4L));
        assertThat(result.errorOrNull()).isNull();
        assertThatCode(result::orThrow).doesNotThrowAnyException();
        assertThat(result.failure()).isNull();
        assertThat(result.stats()).isSameAs(STATS);
        assertThat(result.writtenPaths()).containsExactly(XiniPath.parse("a.b"));
        assertThatThrownBy(() -> result.writtenPaths().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(result).hasToString("XiniCallResult[value]");
    }

    @Test
    @DisplayName("a call without a value completes; only valueOrThrow refuses")
    void nothing() {
        final XiniCallResult result = XiniCallResult.success(null, STATS, List.of());

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.hasValue()).isFalse();
        assertThat(result.valueOrNull()).isNull();
        assertThatCode(result::orThrow).doesNotThrowAnyException();
        assertThatIllegalStateException().isThrownBy(result::valueOrThrow).withMessage("the call delivered no value");
        assertThat(result.writtenPaths()).isEmpty();
        assertThat(result).hasToString("XiniCallResult[no value]");
    }

    @Test
    @DisplayName("a refusal has errors and no failure; both throwing accessors rethrow the refusal itself")
    void refused() {
        final XiniTypeException refusal = refusal();
        final XiniCallResult result = XiniCallResult.failure(refusal, ScriptStats.none());

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics()).isEqualTo(refusal.diagnostics()).isNotEmpty();
        assertThat(result.render()).isEqualTo(refusal.render()).contains("XINI5006");
        assertThat(result.hasValue()).isFalse();
        assertThat(result.valueOrNull()).isNull();
        assertThat(result.errorOrNull()).isNull();
        assertThat(result.failure()).isNull();
        assertThat(result.stats()).isEqualTo(ScriptStats.none());
        assertThatExceptionOfType(XiniTypeException.class).isThrownBy(result::orThrow).isSameAs(refusal);
        assertThatExceptionOfType(XiniTypeException.class).isThrownBy(result::valueOrThrow).isSameAs(refusal);
        assertThat(result).hasToString("XiniCallResult[XINI5006, failed]");
    }

    @Test
    @DisplayName("the factories refuse null where the result needs a value")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> XiniCallResult.success(null, null, List.of()))
                .withMessage("stats");
        assertThatNullPointerException().isThrownBy(() -> XiniCallResult.success(null, STATS, null))
                .withMessage("writtenPaths");
        assertThatNullPointerException().isThrownBy(() -> XiniCallResult.failure(null, STATS))
                .withMessage("thrown");
    }
}
