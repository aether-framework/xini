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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the key-write record and the write list that completed outcomes carry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyWriteRecordTest {

    /**
     * Shared literal statistics used by outcome assertions.
     */
    @NotNull
    private static final ScriptStats STATS = ScriptStats.of(17L, 2, 3L, 0L, Duration.ofMillis(4L));

    /**
     * Path written by most cases.
     */
    @NotNull
    private static final XiniPath CURRENT = XiniPath.parse("pool.current");

    @Test
    @DisplayName("a key write keeps its path, value and secrecy")
    void keepsComponents() {
        final XiniValue value = XiniValue.of(32);
        final KeyWrite write = new KeyWrite(CURRENT, value, true);

        assertAll(
                () -> assertThat(write.path()).isEqualTo(CURRENT),
                () -> assertThat(write.value()).isSameAs(value),
                () -> assertThat(write.secret()).isTrue());
    }

    @Test
    @DisplayName("a key write rejects the root, wrapped values and a null path; a null value is an absent key")
    void rejectsInvalidComponents() {
        final XiniValue secret = XiniValue.secret(XiniValue.of("payload"));
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 + 1 ", "app.xini", 1, 3));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new KeyWrite(XiniPath.root(), XiniValue.of(1), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new KeyWrite(CURRENT, secret, true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new KeyWrite(CURRENT, script, false)),
                () -> assertThatNullPointerException().isThrownBy(() -> new KeyWrite(null, XiniValue.of(1), false)),
                () -> assertThat(new KeyWrite(CURRENT, null, false).value()).as("absent optional key").isNull());
    }

    @Test
    @DisplayName("the string form of a key write names the path and never the value")
    void stringFormHidesValue() {
        final String marker = "marker-" + UUID.randomUUID();
        final KeyWrite open = new KeyWrite(CURRENT, XiniValue.of(marker), false);
        final KeyWrite hidden = new KeyWrite(CURRENT, XiniValue.of(marker), true);

        assertAll(
                () -> assertThat(open.toString()).isEqualTo("KeyWrite[pool.current]"),
                () -> assertThat(hidden.toString()).isEqualTo("KeyWrite[pool.current]"));
    }

    @Test
    @DisplayName("completed outcomes carry their writes in order and are no longer memoisable")
    void outcomesCarryWrites() {
        final KeyWrite first = new KeyWrite(CURRENT, XiniValue.of(32), false);
        final KeyWrite second = new KeyWrite(XiniPath.parse("pool.max"), XiniValue.of(64), false);
        final ScriptOutcome value = ScriptOutcome.value(XiniValue.of(0), STATS).withWrites(List.of(first, second));
        final ScriptOutcome nothing = ScriptOutcome.nothing(STATS).withWrites(List.of(second));

        assertAll(
                () -> assertThat(value.writes()).containsExactly(first, second),
                () -> assertThat(nothing.writes()).containsExactly(second),
                () -> assertThat(value.isMemoisable()).isFalse(),
                () -> assertThat(nothing.isMemoisable()).isFalse(),
                () -> assertThat(ScriptOutcome.value(XiniValue.of(0), STATS).writes()).isEmpty(),
                () -> assertThat(ScriptOutcome.value(XiniValue.of(0), STATS).withWrites(List.of()).isMemoisable())
                        .isTrue(),
                () -> assertThat(value).isNotEqualTo(ScriptOutcome.value(XiniValue.of(0), STATS)),
                () -> assertThat(value.withReads(List.of(CURRENT)).writes()).containsExactly(first, second),
                () -> assertThat(value.withSecret(true).writes()).containsExactly(first, second),
                () -> assertThat(value.withVolatile(true).writes()).containsExactly(first, second));
    }

    @Test
    @DisplayName("an outcome rejects two writes of one path")
    void rejectsDuplicatePaths() {
        final KeyWrite first = new KeyWrite(CURRENT, XiniValue.of(32), false);
        final KeyWrite again = new KeyWrite(CURRENT, XiniValue.of(33), false);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> ScriptOutcome.value(XiniValue.of(0), STATS).withWrites(List.of(first, again))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> ScriptOutcome.nothing(STATS).withWrites(List.of(first, again))));
    }

    @Test
    @DisplayName("errors and traps take no writes, and a redacted trap stays redacted")
    void failuresTakeNoWrites() {
        final KeyWrite write = new KeyWrite(CURRENT, XiniValue.of(32), false);
        final ScriptOutcome error = ScriptOutcome.returnedError(XiniValue.of("full"), STATS);
        final ScriptOutcome.Trapped redacted = ScriptOutcome.trapped(divisionFailure().redacted(), STATS)
                .withSecret(true);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> error.withWrites(List.of(write))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> redacted.withWrites(List.of(write))),
                () -> assertThat(error.withWrites(List.of()).writes()).isEmpty(),
                () -> assertThat(((ScriptOutcome.Trapped) redacted.withWrites(List.of())).failure().isRedacted())
                        .isTrue(),
                () -> assertThat(redacted.withWrites(List.of()).isSecret()).isTrue());
    }

    @Test
    @DisplayName("the string form counts writes unless secret and never shows a written value")
    void stringFormCountsWrites() {
        final String marker = "marker-" + UUID.randomUUID();
        final KeyWrite write = new KeyWrite(CURRENT, XiniValue.of(marker), false);
        final ScriptOutcome open = ScriptOutcome.nothing(STATS).withWrites(List.of(write));
        final ScriptOutcome secret = ScriptOutcome.nothing(STATS).withWrites(List.of(write)).withSecret(true);
        final ScriptOutcome otherSecret = ScriptOutcome.nothing(STATS)
                .withWrites(List.of(new KeyWrite(CURRENT, XiniValue.of("other-" + marker), true))).withSecret(true);

        assertAll(
                () -> assertThat(open.toString()).contains("writes=1").doesNotContain(marker),
                () -> assertThat(secret.toString()).doesNotContain("writes").doesNotContain(marker),
                () -> assertThat(secret.toString()).isEqualTo(otherSecret.toString()),
                () -> assertThat(ScriptOutcome.nothing(STATS).toString()).doesNotContain("writes"));
    }

    /**
     * Creates one deterministic division failure.
     *
     * @return a division-by-zero failure
     */
    @NotNull
    private static ScriptFailure divisionFailure() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message()).build();
        return ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, diagnostic);
    }
}
