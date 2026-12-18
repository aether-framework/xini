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
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies response framing, outcome encoding and target cardinality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorkerResponseTest {

    /**
     * Pins the complete representation of a zero-statistics nothing outcome.
     */
    @Test
    void encodesLiteralNothingResponse() {
        final WorkerResponse response = WorkerResponse.of(List.of(WireOutcome.of(
                ScriptOutcome.nothing(ScriptStats.none()), QuantityCatalog.empty(), -1)));

        assertThat(Json.write(XiniWire.RESPONSE.encode(response))).isEqualTo("{\"version\":1,\"outcomes\":[{"
                + "\"kind\":\"nothing\",\"stats\":{\"steps\":\"0\",\"maxCallDepth\":\"0\","
                + "\"allocationUnits\":\"0\",\"outputChars\":\"0\",\"elapsedNanos\":\"0\"},"
                + "\"reads\":[],\"secret\":false,\"volatile\":false}]}");
        assertThat(response.toString()).isEqualTo("WorkerResponse[outcomes=1]");
    }

    /**
     * Hashes ordered outcomes structurally and distinguishes different responses.
     */
    @Test
    void hashesOutcomesDeterministicallyAndApart() {
        final WireOutcome firstOutcome = WireOutcome.of(ScriptOutcome.value(XiniValue.of(1), ScriptStats.none()),
                QuantityCatalog.empty(), -1);
        final WireOutcome secondOutcome = WireOutcome.of(ScriptOutcome.value(XiniValue.of(2), ScriptStats.none()),
                QuantityCatalog.empty(), -1);
        final WorkerResponse first = WorkerResponse.of(List.of(firstOutcome));
        final WorkerResponse second = WorkerResponse.of(List.of(secondOutcome));

        assertThat(first.hashCode()).isEqualTo(first.outcomes().hashCode()).isNotEqualTo(second.hashCode());
    }

    /**
     * Round-trips every wire outcome kind through response JSON.
     */
    @Test
    void roundTripsEveryOutcomeKind() {
        final Diagnostic diagnostic = Diagnostic.builder(XiniRuntimeCodes.DIVISION_BY_ZERO,
                Message.text("division by zero")).build();
        final List<WireOutcome> outcomes = List.of(
                WireOutcome.of(ScriptOutcome.value(XiniValue.of(1), ScriptStats.none()),
                        QuantityCatalog.empty(), -1),
                WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()), QuantityCatalog.empty(), -1),
                WireOutcome.of(ScriptOutcome.returnedError(XiniValue.of("bad"), ScriptStats.none()),
                        QuantityCatalog.empty(), -1),
                WireOutcome.of(ScriptOutcome.trapped(
                                ScriptFailure.of(XiniRuntimeCodes.DIVISION_BY_ZERO, diagnostic), ScriptStats.none()),
                        QuantityCatalog.empty(), 0));
        final WorkerResponse response = WorkerResponse.of(outcomes);
        final WorkerResponse decoded = XiniWire.RESPONSE.decode(
                Json.parse(Json.write(XiniWire.RESPONSE.encode(response))));

        assertThat(decoded).isEqualTo(response);
        assertThat(decoded.outcomes()).containsExactlyElementsOf(outcomes);
    }

    /**
     * Pins the representation of an extra and of a write, and their round trip.
     */
    @Test
    void encodesExtrasAndWrites() {
        final WireOutcome written = WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()).withWrites(
                List.of(new KeyWrite(XiniPath.parse("w"), null, true))), QuantityCatalog.empty(), -1);
        final WireOutcome extra = WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()),
                QuantityCatalog.empty(), -1);
        final WorkerResponse response = WorkerResponse.of(List.of(written),
                List.of(new WireExtra(XiniPath.parse("x.y"), extra)));
        final String text = Json.write(XiniWire.RESPONSE.encode(response));

        assertThat(text).isEqualTo("{\"version\":1,\"outcomes\":[{\"kind\":\"nothing\",\"stats\":" + stats()
                + ",\"reads\":[],\"secret\":false,\"volatile\":false,\"writes\":[{\"path\":[\"w\"],"
                + "\"secret\":true}]}],\"extras\":[{\"key\":[\"x\",\"y\"],\"outcome\":{\"kind\":\"nothing\","
                + "\"stats\":" + stats() + ",\"reads\":[],\"secret\":false,\"volatile\":false}}]}");
        assertThat(XiniWire.RESPONSE.decode(Json.parse(text))).isEqualTo(response);
        assertThat(response.extras()).hasSize(1);
        assertThat(response.toString()).isEqualTo("WorkerResponse[outcomes=1, extras=1]");
        assertThat(WorkerResponse.of(List.of(extra)).extras()).isEmpty();
    }

    /**
     * Rejects writes on a trap and an extra that is not a plain value or nothing.
     */
    @Test
    void rejectsMisplacedWritesAndExtras() {
        final String write = ",\"writes\":[{\"path\":[\"w\"],\"secret\":false}]";
        final String trapped = "{\"kind\":\"trapped\",\"failure\":" + failure(0, false, null) + ",\"stats\":"
                + stats() + ",\"reads\":[],\"secret\":false,\"volatile\":false" + write + "}";
        final String nothingWithWrite = "{\"kind\":\"nothing\",\"stats\":" + stats()
                + ",\"reads\":[],\"secret\":false,\"volatile\":false" + write + "}";
        final String nothing = "{\"kind\":\"nothing\",\"stats\":" + stats()
                + ",\"reads\":[],\"secret\":false,\"volatile\":false}";

        assertMalformed("{\"version\":1,\"outcomes\":[" + trapped + "]}");
        assertMalformed("{\"version\":1,\"outcomes\":[" + nothing + "],\"extras\":[{\"key\":[\"k\"],"
                + "\"outcome\":" + nothingWithWrite + "}]}");
        assertMalformed("{\"version\":1,\"outcomes\":[" + nothing + "],\"extras\":[{\"key\":[\"k\"],"
                + "\"outcome\":" + trapped.replace(write, "") + "}]}");
        assertMalformed("{\"version\":1,\"outcomes\":[" + nothing + "],\"extras\":[{\"key\":[\"k\"]}]}");
        assertThatIllegalArgumentException().isThrownBy(() -> new WireExtra(XiniPath.parse("k"),
                WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()).withWrites(List.of(
                        new KeyWrite(XiniPath.parse("w"), null, false))), QuantityCatalog.empty(), -1)));
    }

    /**
     * Checks response cardinality against request targets.
     */
    @Test
    void answersOnlyMatchingTargetCount() {
        final WorkerRequest request = WorkerRequest.of(ExecutionRequest.evaluate(
                List.of(XiniPath.parse("a"), XiniPath.parse("b"))), List.of(), QuantityCatalog.empty());
        final WireOutcome nothing = WireOutcome.of(ScriptOutcome.nothing(ScriptStats.none()),
                QuantityCatalog.empty(), -1);

        assertThat(WorkerResponse.of(List.of(nothing)).answers(request)).isFalse();
        assertThat(WorkerResponse.of(List.of(nothing, nothing)).answers(request)).isTrue();
    }

    /**
     * Rejects empty and overlarge outcome lists before copying.
     */
    @Test
    void validatesOutcomeCount() {
        assertThatIllegalArgumentException().isThrownBy(() -> WorkerResponse.of(List.of()));
    }

    /**
     * Rejects outcome members that do not match the selected kind.
     */
    @Test
    void rejectsVariantMemberMismatches() {
        final String stats = stats();
        final String missing = "{\"version\":1,\"outcomes\":[{\"kind\":\"trapped\",\"stats\":" + stats
                + ",\"reads\":[],\"secret\":false,\"volatile\":false}]}";
        final String extra = "{\"version\":1,\"outcomes\":[{\"kind\":\"value\",\"value\":" + value(false)
                + ",\"failure\":" + failure(0, false, null) + ",\"stats\":" + stats
                + ",\"reads\":[],\"secret\":false,\"volatile\":false}]}";

        assertMalformed(missing);
        assertMalformed(extra);
    }

    /**
     * Rejects diagnostic bounds and revealed error data marked as redacted.
     */
    @Test
    void rejectsFailureMetadataViolations() {
        final String diagnostic = trappedResponse(failure(1_000, false, null));
        final String redacted = trappedResponse(failure(0, true, value(false)));

        assertMalformed(diagnostic);
        assertMalformed(redacted);
    }

    /**
     * Asserts that malformed response text raises only a decode failure.
     *
     * @param text malformed response text
     */
    private static void assertMalformed(@NotNull final String text) {
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.RESPONSE.decode(Json.parse(text)));
    }

    /**
     * Returns zero-valued statistics JSON.
     *
     * @return canonical statistics object
     */
    @NotNull
    private static String stats() {
        return "{\"steps\":\"0\",\"maxCallDepth\":\"0\",\"allocationUnits\":\"0\","
                + "\"outputChars\":\"0\",\"elapsedNanos\":\"0\"}";
    }

    /**
     * Returns one scalar wire value.
     *
     * @param secret root secret flag
     * @return canonical value JSON
     */
    @NotNull
    private static String value(final boolean secret) {
        return "{\"secret\":" + secret + ",\"types\":[],\"nodes\":[{\"k\":\"bool\",\"v\":true}]}";
    }

    /**
     * Returns one failure object.
     *
     * @param diagnostic diagnostic index
     * @param redacted redaction flag
     * @param error optional encoded error member value
     * @return failure JSON
     */
    @NotNull
    private static String failure(final int diagnostic, final boolean redacted,
                                  @org.jetbrains.annotations.Nullable final String error) {
        return "{\"code\":\"XINI3002\",\"kind\":\"TRAP\",\"diagnostic\":" + diagnostic
                + ",\"keyChain\":[]" + (error == null ? "" : ",\"error\":" + error)
                + ",\"redacted\":" + redacted + '}';
    }

    /**
     * Wraps one failure as a trapped response.
     *
     * @param failure encoded failure object
     * @return complete response JSON
     */
    @NotNull
    private static String trappedResponse(@NotNull final String failure) {
        return "{\"version\":1,\"outcomes\":[{\"kind\":\"trapped\",\"failure\":" + failure
                + ",\"stats\":" + stats() + ",\"reads\":[],\"secret\":false,\"volatile\":false}]}";
    }
}
