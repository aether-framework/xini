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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed script-outcome value set and metadata policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptOutcomeTest {

    /**
     * Shared literal statistics used by outcome assertions.
     */
    @NotNull
    private static final ScriptStats STATS = ScriptStats.of(17L, 2, 3L, 0L, Duration.ofMillis(4L));

    @Test
    @DisplayName("factories create four default outcome variants")
    void createsFourVariants() {
        final XiniValue value = XiniValue.of(7);
        final XiniValue error = XiniValue.of("offline");
        final ScriptFailure failure = divisionFailure();

        assertAll(
                () -> assertThat(ScriptOutcome.value(value, STATS).value()).isSameAs(value),
                () -> assertThat(ScriptOutcome.nothing(STATS)).isInstanceOf(ScriptOutcome.Nothing.class),
                () -> assertThat(ScriptOutcome.returnedError(error, STATS).error()).isSameAs(error),
                () -> assertThat(ScriptOutcome.trapped(failure, STATS).failure()).isSameAs(failure),
                () -> assertThat(ScriptOutcome.value(value, STATS).stats()).isSameAs(STATS),
                () -> assertThat(ScriptOutcome.value(value, STATS).reads()).isEmpty(),
                () -> assertThat(ScriptOutcome.value(value, STATS).isSecret()).isFalse(),
                () -> assertThat(ScriptOutcome.value(value, STATS).isVolatile()).isFalse());
    }

    @Test
    @DisplayName("value outcomes reject secret and unevaluated script carriers")
    void rejectsWrappedValues() {
        final XiniValue secret = XiniValue.secret(XiniValue.of("payload"));
        final XiniValue script = new XiniValue.Script(ScriptText.of(" 1 + 1 ", "app.xini", 1, 3));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScriptOutcome.value(secret, STATS))
                        .withMessage("value must be revealed before creating a script outcome"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptOutcome.returnedError(secret, STATS))
                        .withMessage("error must be revealed before creating a script outcome"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScriptOutcome.value(script, STATS))
                        .withMessage("value must not be unevaluated script source"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptOutcome.returnedError(script, STATS))
                        .withMessage("error must not be unevaluated script source"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptOutcome.value(null, STATS))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptOutcome.value(XiniValue.of(1), null))
                        .withMessage("stats"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptOutcome.nothing(null))
                        .withMessage("stats"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptOutcome.trapped(null, STATS))
                        .withMessage("failure"));
    }

    @Test
    @DisplayName("read sets are bounded sorted distinct immutable snapshots")
    void normalizesReadSets() {
        final XiniPath a = XiniPath.of("a");
        final XiniPath b = XiniPath.of("b");
        final List<XiniPath> input = new java.util.ArrayList<>(List.of(b, a, b));
        final ScriptOutcome.Value changed = ScriptOutcome.value(XiniValue.of(1), STATS).withReads(input);
        input.clear();

        assertAll(
                () -> assertThat(changed.reads()).containsExactly(a, b),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> changed.withReads(
                        Collections.nCopies(1_000_001, a)))
                        .withMessage("reads must contain at most 1000000 paths: 1000001"),
                () -> assertThatNullPointerException().isThrownBy(() -> changed.withReads(null))
                        .withMessage("reads"),
                () -> assertThatNullPointerException().isThrownBy(() -> changed.withReads(
                        java.util.Arrays.asList(a, null)))
                        .withMessage("reads[1]"),
                () -> org.assertj.core.api.Assertions.assertThatThrownBy(() -> changed.reads().add(a))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("covariant metadata copies retain each outcome form")
    void copiesMetadataCovariantly() {
        final XiniPath path = XiniPath.of("read");
        final ScriptOutcome.Value value = ScriptOutcome.value(XiniValue.of(1), STATS)
                .withReads(List.of(path)).withSecret(true).withVolatile(true);
        final ScriptOutcome.Nothing nothing = ScriptOutcome.nothing(STATS)
                .withReads(List.of(path)).withSecret(true).withVolatile(true);
        final ScriptOutcome.ReturnedError error = ScriptOutcome.returnedError(XiniValue.of("e"), STATS)
                .withReads(List.of(path)).withSecret(true).withVolatile(true);
        final ScriptOutcome.Trapped trapped = ScriptOutcome.trapped(divisionFailure(), STATS)
                .withReads(List.of(path)).withSecret(true).withVolatile(true);

        assertAll(
                () -> assertMetadata(value, path),
                () -> assertMetadata(nothing, path),
                () -> assertMetadata(error, path),
                () -> assertMetadata(trapped, path));
    }

    @Test
    @DisplayName("memoisation follows volatility, form and failure category")
    void appliesMemoisationPolicy() {
        final ScriptOutcome.Value value = ScriptOutcome.value(XiniValue.of(1), STATS);
        final ScriptOutcome.Nothing nothing = ScriptOutcome.nothing(STATS);
        final ScriptOutcome.ReturnedError error = ScriptOutcome.returnedError(XiniValue.of("e"), STATS);
        final ScriptOutcome.Trapped deterministic = ScriptOutcome.trapped(divisionFailure(), STATS);
        final ScriptOutcome.Trapped deadline = ScriptOutcome.trapped(deadlineFailure(), STATS);

        assertAll(
                () -> assertThat(value.isMemoisable()).isTrue(),
                () -> assertThat(value.withVolatile(true).isMemoisable()).isFalse(),
                () -> assertThat(nothing.isMemoisable()).isTrue(),
                () -> assertThat(nothing.withVolatile(true).isMemoisable()).isFalse(),
                () -> assertThat(error.isMemoisable()).isFalse(),
                () -> assertThat(deterministic.isMemoisable()).isTrue(),
                () -> assertThat(deterministic.withVolatile(true).isMemoisable()).isFalse(),
                () -> assertThat(deadline.isMemoisable()).isFalse());
    }

    @Test
    @DisplayName("string forms contain metadata and kinds but no payloads")
    void hasPayloadFreeStringForms() {
        final String marker = "s3cr3t";
        final ScriptOutcome.Value value = ScriptOutcome.value(XiniValue.of(marker), STATS)
                .withReads(List.of(XiniPath.of("a"), XiniPath.of("b")));
        final ScriptOutcome.ReturnedError error = ScriptOutcome.returnedError(XiniValue.of(marker), STATS);
        final ScriptOutcome.Trapped trapped = ScriptOutcome.trapped(divisionFailure(), STATS);
        final ScriptOutcome.Trapped secretTrapped = ScriptOutcome.trapped(conversionFailure(marker), STATS)
                .withSecret(true);

        assertAll(
                () -> assertThat(value).hasToString(
                        "ScriptOutcome.Value[kind=TEXT, secret=false, volatile=false, reads=2, steps=17]")
                        .asString().doesNotContain(marker),
                () -> assertThat(ScriptOutcome.nothing(STATS)).hasToString(
                        "ScriptOutcome.Nothing[secret=false, volatile=false, reads=0, steps=17]"),
                () -> assertThat(error).hasToString(
                        "ScriptOutcome.ReturnedError[kind=TEXT, secret=false, volatile=false, reads=0, steps=17]")
                        .asString().doesNotContain(marker),
                () -> assertThat(trapped).hasToString(
                        "ScriptOutcome.Trapped[secret=false, volatile=false, reads=0, steps=17, "
                                + "failure=ScriptFailure[XINI3002 TRAP: division by zero in a script]]"),
                () -> assertThat(secretTrapped).asString().doesNotContain(marker));
    }

    @Test
    @DisplayName("each outcome form has structural equality and a useful hash")
    void hasStructuralValueSemantics() {
        final ScriptStats otherStats = ScriptStats.of(18L, 2, 3L, 0L, Duration.ofMillis(4L));
        final ScriptOutcome.Value value = ScriptOutcome.value(XiniValue.of(1), STATS);
        final ScriptOutcome.Nothing nothing = ScriptOutcome.nothing(STATS);
        final ScriptOutcome.ReturnedError error = ScriptOutcome.returnedError(XiniValue.of("a"), STATS);
        final ScriptOutcome.Trapped trapped = ScriptOutcome.trapped(divisionFailure(), STATS);

        assertAll(
                () -> assertThat(value).isEqualTo(ScriptOutcome.value(XiniValue.of(1), STATS))
                        .hasSameHashCodeAs(ScriptOutcome.value(XiniValue.of(1), STATS)),
                () -> assertThat(value.hashCode())
                        .isNotEqualTo(ScriptOutcome.value(XiniValue.of(2), STATS).hashCode()),
                () -> assertThat(nothing.hashCode())
                        .isNotEqualTo(ScriptOutcome.nothing(otherStats).hashCode()),
                () -> assertThat(error.hashCode())
                        .isNotEqualTo(ScriptOutcome.returnedError(XiniValue.of("b"), STATS).hashCode()),
                () -> assertThat(trapped.hashCode())
                        .isNotEqualTo(ScriptOutcome.trapped(deadlineFailure(), STATS).hashCode()),
                () -> assertThat(value).isNotEqualTo(null),
                () -> assertThat(value).isNotEqualTo(nothing));
    }

    /**
     * Asserts common metadata on one copied outcome.
     *
     * @param outcome copied outcome
     * @param path sole dynamic read path
     */
    private static void assertMetadata(@NotNull final ScriptOutcome outcome, @NotNull final XiniPath path) {
        assertAll(
                () -> assertThat(outcome.reads()).containsExactly(path),
                () -> assertThat(outcome.isSecret()).isTrue(),
                () -> assertThat(outcome.isVolatile()).isTrue(),
                () -> assertThat(outcome.stats()).isSameAs(STATS));
    }

    /**
     * Creates one deterministic division-by-zero failure.
     *
     * @return immutable trap failure
     */
    @NotNull
    private static ScriptFailure divisionFailure() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                XiniRuntimeCodes.DIVISION_BY_ZERO.message()).build();
        return ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, diagnostic);
    }

    /**
     * Creates one value-bearing conversion failure.
     *
     * @param marker value bound into the diagnostic message
     * @return immutable trap failure
     */
    @NotNull
    private static ScriptFailure conversionFailure(@NotNull final String marker) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.CONVERSION_FAILED,
                XiniRuntimeCodes.CONVERSION_FAILED.message(Arg.text("value", marker), Arg.text("type", "int")))
                .build();
        return ScriptFailure.of(XiniRuntimeCodes.CONVERSION_FAILED, diagnostic);
    }

    /**
     * Creates one non-deterministic deadline failure.
     *
     * @return immutable deadline failure
     */
    @NotNull
    private static ScriptFailure deadlineFailure() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DEADLINE,
                XiniRuntimeCodes.DEADLINE.message(
                        Arg.text("duration", "PT1S"), Arg.text("path", "a"))).build();
        return ScriptFailure.of(XiniRuntimeCodes.DEADLINE, diagnostic);
    }
}
