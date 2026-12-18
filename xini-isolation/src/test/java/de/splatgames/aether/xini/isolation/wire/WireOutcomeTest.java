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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies conversion between runtime and wire outcome carriers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireOutcomeTest {

    /**
     * Round-trips value, nothing and returned-error outcomes with flags and reads.
     */
    @Test
    void roundTripsCompletedOutcomeKinds() {
        final ScriptStats stats = ScriptStats.of(12, 3, 4, 5, Duration.ofNanos(6));
        final List<ScriptOutcome> outcomes = List.of(
                ScriptOutcome.value(XiniValue.of(7), stats),
                ScriptOutcome.nothing(stats),
                ScriptOutcome.returnedError(XiniValue.of("bad"), stats));

        for (final ScriptOutcome plain : outcomes) {
            final ScriptOutcome source = plain.withReads(List.of(XiniPath.parse("b"), XiniPath.parse("a")))
                    .withSecret(true).withVolatile(true);
            final WireOutcome wire = WireOutcome.of(source, QuantityCatalog.empty(), -1);
            final ScriptOutcome resolved = wire.toScriptOutcome(QuantityCatalog.empty(), List.of());

            assertThat(resolved).isEqualTo(source);
            assertThat(wire.isSecret()).isTrue();
            assertThat(wire.isVolatile()).isTrue();
            assertThat(wire.reads()).containsExactly(XiniPath.parse("a"), XiniPath.parse("b"));
            assertThat(wire.toString()).doesNotContain("bad");
        }
    }

    /**
     * Carries the key writes of a call across the boundary, a removal and a secret write included.
     */
    @Test
    void roundTripsAnOutcomeWithWrites() {
        final ScriptStats stats = ScriptStats.of(1, 1, 1, 1, Duration.ofNanos(1));
        final ScriptOutcome written = ScriptOutcome.nothing(stats).withWrites(List.of(
                new KeyWrite(XiniPath.parse("a.b"), XiniValue.of(1), false),
                new KeyWrite(XiniPath.parse("a.c"), null, false),
                new KeyWrite(XiniPath.parse("a.d"), XiniValue.of("hidden-marker"), true)));

        final WireOutcome wire = WireOutcome.of(written, QuantityCatalog.empty(), -1);
        final WireOutcome decoded = XiniWire.RESPONSE.decode(Json.parse(Json.write(XiniWire.RESPONSE.encode(
                WorkerResponse.of(List.of(wire)))))).outcomes().getFirst();

        assertThat(wire.writes()).extracting(WireWrite::path).containsExactly(XiniPath.parse("a.b"),
                XiniPath.parse("a.c"), XiniPath.parse("a.d"));
        assertThat(wire.writes().get(1).value()).isNull();
        assertThat(wire.writes().get(2).secret()).isTrue();
        assertThat(decoded).isEqualTo(wire);
        assertThat(decoded.toScriptOutcome(QuantityCatalog.empty(), List.of())).isEqualTo(written);
        assertThat(wire.toString()).contains("writes=3").doesNotContain("hidden-marker");
        assertThat(wire.writes().get(2).toString()).doesNotContain("hidden-marker");
        assertThat(WireOutcome.of(ScriptOutcome.nothing(stats), QuantityCatalog.empty(), -1).writes()).isEmpty();
    }

    /**
     * Round-trips a trapped failure through a matching diagnostic declaration.
     */
    @Test
    void roundTripsTrappedOutcome() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                Message.text("division by zero")).build();
        final ScriptFailure failure = ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, diagnostic)
                .withKeyChain(List.of(XiniPath.parse("computed")));
        final ScriptOutcome source = ScriptOutcome.trapped(failure, ScriptStats.none());
        final WireOutcome wire = WireOutcome.of(source, QuantityCatalog.empty(), 0);
        final ScriptOutcome resolved = wire.toScriptOutcome(QuantityCatalog.empty(), List.of(diagnostic));

        assertThat(wire.kind()).isEqualTo(WireOutcome.Kind.TRAPPED);
        assertThat(wire.failure()).isNotNull();
        assertThat(resolved).isEqualTo(source);
    }

    /**
     * Keeps a refused write grant apart from a refused write, which shares its code, and matches each to its kind.
     */
    @Test
    void roundTripsRefusedWriteGrant() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.WRITE_REFUSED,
                Message.text("cannot write a.k: the host did not grant writing it")).build();
        final ScriptOutcome notGranted = ScriptOutcome.trapped(ScriptFailure.writeNotGranted(diagnostic),
                ScriptStats.none());
        final ScriptOutcome refused = ScriptOutcome.trapped(ScriptFailure.of(XiniRuntimeCodes.WRITE_REFUSED,
                diagnostic), ScriptStats.none());
        final Diagnostic division = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                Message.text("division by zero")).build();

        final ScriptOutcome resolved = WireOutcome.of(notGranted, QuantityCatalog.empty(), 0)
                .toScriptOutcome(QuantityCatalog.empty(), List.of(diagnostic));
        assertThat(resolved).isEqualTo(notGranted);
        assertThat(((ScriptOutcome.Trapped) resolved).failure().kind())
                .isEqualTo(ScriptFailure.Kind.WRITE_NOT_GRANTED);
        assertThat(WireOutcome.of(refused, QuantityCatalog.empty(), 0)
                .toScriptOutcome(QuantityCatalog.empty(), List.of(diagnostic))).isEqualTo(refused);
        assertMismatch(WireOutcome.of(notGranted, QuantityCatalog.empty(), 0), List.of(division));
    }

    /**
     * Redacts a secret trapped diagnostic and masks its error payload before transport.
     */
    @Test
    void redactsSecretTrappedOutcome() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.RETURNED_ERROR,
                Message.text("S3CR3T diagnostic")).build();
        final ScriptFailure failure = ScriptFailure.of(XiniRuntimeCodes.RETURNED_ERROR, diagnostic)
                .withErrorValue(XiniValue.of("S3CR3T"));
        final ScriptOutcome source = ScriptOutcome.trapped(failure, ScriptStats.none()).withSecret(true);
        final WireOutcome wire = WireOutcome.of(source, QuantityCatalog.empty(), 0);
        final WireFailure encoded = java.util.Objects.requireNonNull(wire.failure(), "failure");
        final Diagnostic redactedDiagnostic = failure.redacted().diagnostic();
        final ScriptOutcome resolved = wire.toScriptOutcome(QuantityCatalog.empty(), List.of(redactedDiagnostic));

        assertThat(encoded.redacted()).isTrue();
        assertThat(encoded.error()).isNotNull().satisfies(error -> assertThat(error.isSecret()).isTrue());
        assertThat(redactedDiagnostic.message().toPlainString()).isEqualTo(XiniRuntimeCodes.RETURNED_ERROR.summary())
                .doesNotContain("S3CR3T");
        assertThat(resolved.isSecret()).isTrue();
        assertThat(((ScriptOutcome.Trapped) resolved).failure().isRedacted()).isTrue();
        assertThat(wire.toString()).doesNotContain("S3CR3T");
    }

    /**
     * Hashes the outcome kind by name and distinguishes cheap statistics changes.
     */
    @Test
    void hashesKindByNameAndOutcomesApart() {
        final WireOutcome first = WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()),
                QuantityCatalog.empty(), -1);
        final WireOutcome second = WireOutcome.of(ScriptOutcome.nothing(
                ScriptStats.of(1, 0, 0, 0, Duration.ZERO)), QuantityCatalog.empty(), -1);
        final int expected = Objects.hash(first.kind().name(), null, null, first.stats(), first.reads(),
                first.isSecret(), first.isVolatile());

        assertThat(first.hashCode()).isEqualTo(expected).isNotEqualTo(second.hashCode());
    }

    /**
     * Rejects statistics whose elapsed duration cannot fit the version 1 nanosecond field.
     */
    @Test
    void rejectsElapsedTimeBeyondWireRange() {
        final ScriptStats stats = ScriptStats.of(0, 0, 0, 0,
                Duration.ofNanos(Long.MAX_VALUE).plusNanos(1));

        assertThatIllegalArgumentException().isThrownBy(() -> WireOutcome.of(
                ScriptOutcome.nothing(stats), QuantityCatalog.empty(), -1))
                .withMessage("elapsed time exceeds the wire nanosecond range");
    }

    /**
     * Requires the documented diagnostic sentinel for each outcome variant.
     */
    @Test
    void validatesDiagnosticIndexByKind() {
        assertThatIllegalArgumentException().isThrownBy(() -> WireOutcome.of(
                ScriptOutcome.nothing(ScriptStats.none()), QuantityCatalog.empty(), 0));
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                Message.text("division by zero")).build();
        final ScriptOutcome trapped = ScriptOutcome.trapped(
                ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, diagnostic), ScriptStats.none());
        assertThatIllegalArgumentException().isThrownBy(
                () -> WireOutcome.of(trapped, QuantityCatalog.empty(), -1));
    }

    /**
     * Rejects a missing, wrong-code or wrong-kind diagnostic at reconstruction.
     */
    @Test
    void matchesFailureAgainstTransportedDiagnostic() {
        final Diagnostic division = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                Message.text("division by zero")).build();
        final Diagnostic returned = Diagnostic.builder(XiniRuntimeCodes.RETURNED_ERROR,
                Message.text("returned error")).build();
        final ScriptOutcome trapped = ScriptOutcome.trapped(
                ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, division), ScriptStats.none());
        final WireOutcome wire = WireOutcome.of(trapped, QuantityCatalog.empty(), 0);

        assertMismatch(wire, List.of());
        assertMismatch(wire, List.of(returned));
    }

    /**
     * Asserts the fixed failure/diagnostic mismatch contract.
     *
     * @param wire trapped wire outcome
     * @param diagnostics mismatching diagnostic list
     */
    private static void assertMismatch(@NotNull final WireOutcome wire,
                                       @NotNull final List<Diagnostic> diagnostics) {
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(
                        () -> wire.toScriptOutcome(QuantityCatalog.empty(), diagnostics))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the failure does not match its diagnostic");
                    assertThat(failure.path().toString()).isEqualTo("/failure");
                });
    }
}
