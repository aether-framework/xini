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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies canonical request encoding and runtime reconstruction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorkerRequestTest {

    /**
     * Pins the complete default evaluation request representation.
     */
    @Test
    void encodesLiteralEvaluationRequest() {
        final WorkerRequest request = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("a.b")),
                List.of(new WireFile("0", ResourceId.parse("mem:/app.xini"), ScriptMode.ALLOW)),
                QuantityCatalog.empty());

        assertThat(Json.write(XiniWire.REQUEST.encode(request))).isEqualTo("{\"version\":1,\"kind\":\"evaluate\","
                + "\"targets\":[[\"a\",\"b\"]],\"arguments\":[],\"limits\":{\"maxSteps\":\"1000000\","
                + "\"maxCallDepth\":\"200\",\"maxAllocationUnits\":\"16777216\","
                + "\"maxLength\":\"1048576\",\"deadlineNanos\":\"5000000000\"},\"overlay\":[],"
                + "\"files\":[{\"key\":\"0\",\"resource\":\"mem:/app.xini\",\"mode\":\"allow\"}]}");
        assertThat(request.toString()).isEqualTo(
                "WorkerRequest[EVALUATE, targets=1, first=a.b, arguments=0, overlay=0, files=1]");
    }

    /**
     * Settings travel as name and text pairs in name order, and round-trip.
     */
    @Test
    void encodesAndRoundTripsSettings() {
        final Map<String, String> settings = new LinkedHashMap<>();
        settings.put("syntax.maxNesting", "512");
        settings.put("profile", "XINI");
        final WorkerRequest request = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("a")), List.of(),
                QuantityCatalog.empty()).withSettings(settings);

        assertThat(request.settings().sequencedKeySet()).containsExactly("profile", "syntax.maxNesting");
        assertThat(Json.write(XiniWire.REQUEST.encode(request))).endsWith(
                ",\"files\":[],\"settings\":[[\"profile\",\"XINI\"],[\"syntax.maxNesting\",\"512\"]]}");
        final WorkerRequest decoded = XiniWire.REQUEST.decode(Json.parse(Json.write(XiniWire.REQUEST.encode(request))));
        assertThat(decoded).isEqualTo(request);
        assertThat(decoded.settings()).isEqualTo(Map.of("profile", "XINI", "syntax.maxNesting", "512"));
        assertThat(XiniWire.REQUEST.decode(Json.parse(defaultRequest())).settings()).isEmpty();
    }

    /**
     * Removed keys travel in path order and round-trip; a request without any carries no member for them.
     */
    @Test
    void encodesAndRoundTripsRemovedKeys() {
        final WorkerRequest plain = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("a")), List.of(),
                QuantityCatalog.empty());
        final WorkerRequest request = plain.withRemoved(List.of(XiniPath.parse("z"), XiniPath.parse("b")));

        assertThat(request.removed()).containsExactly(XiniPath.parse("b"), XiniPath.parse("z"));
        assertThat(Json.write(XiniWire.REQUEST.encode(plain))).doesNotContain("removed");
        final WorkerRequest decoded = XiniWire.REQUEST.decode(Json.parse(Json.write(XiniWire.REQUEST.encode(request))));
        assertThat(decoded.removed()).containsExactly(XiniPath.parse("b"), XiniPath.parse("z"));
        assertThat(decoded).isEqualTo(request);
    }

    /**
     * Live changes travel in their own order, secret ones marked, and round-trip; a request without any carries no
     * member for them.
     */
    @Test
    void encodesAndRoundTripsChanges() {
        final WorkerRequest plain = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("a")), List.of(),
                QuantityCatalog.empty());
        final Map<XiniPath, XiniValue> changes = new LinkedHashMap<>();
        changes.put(XiniPath.parse("z"), XiniValue.of(2));
        changes.put(XiniPath.parse("b"), XiniValue.secret(XiniValue.of("hidden-marker")));
        final WorkerRequest request = plain.withChanges(changes, QuantityCatalog.empty())
                .withRemoved(List.of(XiniPath.parse("c")));

        assertThat(Json.write(XiniWire.REQUEST.encode(plain))).doesNotContain("changes");
        assertThat(request.toString()).doesNotContain("hidden-marker");
        final WorkerRequest decoded = XiniWire.REQUEST.decode(Json.parse(Json.write(XiniWire.REQUEST.encode(request))));
        assertThat(decoded).isEqualTo(request).hasSameHashCodeAs(request);
        assertThat(decoded.changes().sequencedKeySet()).containsExactly(XiniPath.parse("z"), XiniPath.parse("b"));
        final Map<XiniPath, XiniValue> resolved = decoded.resolveChanges(QuantityCatalog.empty(), Cancellation.NONE);
        assertThat(resolved.get(XiniPath.parse("z"))).isEqualTo(XiniValue.of(2));
        assertThat(resolved.get(XiniPath.parse("b"))).isInstanceOf(XiniValue.Secret.class);

        final Map<XiniPath, XiniValue> reversed = new LinkedHashMap<>();
        reversed.put(XiniPath.parse("b"), changes.get(XiniPath.parse("b")));
        reversed.put(XiniPath.parse("z"), XiniValue.of(2));
        assertThat(plain.withChanges(reversed, QuantityCatalog.empty()).withRemoved(request.removed()))
                .isNotEqualTo(request);
        assertThatIllegalArgumentException().isThrownBy(() -> request.withRemoved(List.of(XiniPath.parse("z"))));
        assertThatIllegalArgumentException().isThrownBy(() -> plain.withChanges(
                Map.of(XiniPath.root(), XiniValue.of(1)), QuantityCatalog.empty()));
    }

    /**
     * A malformed or repeated change is refused with its position.
     */
    @Test
    void rejectsMalformedChanges() {
        final String body = defaultRequest().substring(0, defaultRequest().length() - 1);
        final String value = Json.write(XiniWire.VALUE.encode(WireValue.encode(XiniValue.of(1),
                QuantityCatalog.empty())));
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(body + ",\"changes\":[[[\"a\"]]]}")))
                .satisfies(failure -> assertThat(failure.path().toString()).isEqualTo("/changes/0"));
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(body + ",\"changes\":[[[\"a\"]," + value
                        + "],[[\"a\"]," + value + "]]}")))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("a path is changed twice");
                    assertThat(failure.path().toString()).isEqualTo("/changes/1/0");
                });
    }

    /**
     * A malformed or repeated setting is refused with its position.
     */
    @Test
    void rejectsMalformedSettings() {
        final String body = defaultRequest().substring(0, defaultRequest().length() - 1);
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(body + ",\"settings\":[[\"a\"]]}")))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("a setting is not a pair of name and text");
                    assertThat(failure.path().toString()).isEqualTo("/settings/0");
                });
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(body
                        + ",\"settings\":[[\"a\",\"1\"],[\"a\",\"2\"]]}")))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("a setting is named twice");
                    assertThat(failure.path().toString()).isEqualTo("/settings/1");
                });
        assertThatExceptionOfType(NullPointerException.class).isThrownBy(() -> WorkerRequest.of(
                ExecutionRequest.evaluate(XiniPath.parse("a")), List.of(), QuantityCatalog.empty()).withSettings(null));
    }

    /**
     * Round-trips every operation kind and sorted overlay values.
     */
    @Test
    void roundTripsEveryRequestKind() {
        final Map<XiniPath, XiniValue> overlay = new LinkedHashMap<>();
        overlay.put(XiniPath.parse("z"), XiniValue.of(2));
        overlay.put(XiniPath.parse("a"), XiniValue.of(1));
        final List<ExecutionRequest> requests = List.of(
                ExecutionRequest.evaluate(List.of(XiniPath.parse("a"), XiniPath.parse("b")))
                        .withOverlay(overlay),
                ExecutionRequest.check(List.of(XiniPath.parse("ready"))),
                ExecutionRequest.call(XiniPath.parse("math.add"), List.of(XiniValue.of(1), XiniValue.of(2))),
                ExecutionRequest.call(XiniPath.parse("math.pick"), Arrays.asList(XiniValue.of(1), null)));

        for (final ExecutionRequest request : requests) {
            final WorkerRequest wire = WorkerRequest.of(request, List.of(), QuantityCatalog.empty());
            final WorkerRequest decoded = XiniWire.REQUEST.decode(
                    Json.parse(Json.write(XiniWire.REQUEST.encode(wire))));
            final ExecutionRequest resolved = decoded.toExecutionRequest(QuantityCatalog.empty(), Cancellation.none());
            assertThat(resolved.kind()).isEqualTo(request.kind());
            assertThat(resolved.targets()).isEqualTo(request.targets());
            assertThat(resolved.arguments()).isEqualTo(request.arguments());
            assertThat(resolved.limits()).isEqualTo(request.limits());
            assertThat(resolved.overlay()).isEqualTo(request.overlay());
        }
    }

    /**
     * Hashes the request kind by its stable wire-independent name.
     */
    @Test
    void hashesKindByName() {
        final WorkerRequest request = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("a")), List.of(),
                QuantityCatalog.empty());
        final int expected = Objects.hash(request.kind().name(), request.targets(), request.arguments(),
                request.limits(), request.overlay(), request.files());

        final WorkerRequest different = WorkerRequest.of(ExecutionRequest.evaluate(XiniPath.parse("b")), List.of(),
                QuantityCatalog.empty());

        assertThat(request.hashCode()).isEqualTo(expected).isNotEqualTo(different.hashCode());
    }

    /**
     * Rejects request-kind and cardinality inconsistencies with fixed text.
     */
    @Test
    void rejectsKindInvariants() {
        final String base = defaultRequest();
        final String callTwo = base.replace("\"kind\":\"evaluate\"", "\"kind\":\"call\"")
                .replace("[[\"a\"]]", "[[\"a\"],[\"b\"]]");
        final String evaluateEmpty = base.replace("[[\"a\"]]", "[]");
        final String checkArguments = base.replace("\"kind\":\"evaluate\"", "\"kind\":\"check\"")
                .replace("\"arguments\":[]", "\"arguments\":[" + scalarValue(false) + "]");
        final String secretArgument = base.replace("\"kind\":\"evaluate\"", "\"kind\":\"call\"")
                .replace("\"arguments\":[]", "\"arguments\":[" + scalarValue(true) + "]");

        assertMalformedRequest(callTwo, "the request does not form a valid execution request");
        assertMalformedRequest(evaluateEmpty, "the request does not form a valid execution request");
        assertMalformedRequest(checkArguments, "the request does not form a valid execution request");
        assertMalformedRequest(secretArgument, "the request does not form a valid execution request");
    }

    /**
     * Rejects non-canonical overlays, duplicate files and wrong-case modes.
     */
    @Test
    void rejectsCanonicalOrderingAndFileIdentityViolations() {
        final String base = defaultRequest();
        final String value = scalarValue(false);
        final String descending = base.replace("\"overlay\":[]", "\"overlay\":[[[\"b\"] ," + value
                + "],[[\"a\"]," + value + "]]");
        final String duplicatePath = base.replace("\"overlay\":[]", "\"overlay\":[[[\"a\"] ," + value
                + "],[[\"a\"]," + value + "]]");
        final String duplicateKey = base.replace("\"files\":[]", "\"files\":["
                + file("0", "mem:/a.xini", "allow") + ',' + file("0", "mem:/b.xini", "deny") + "]");
        final String duplicateResource = base.replace("\"files\":[]", "\"files\":["
                + file("0", "mem:/a.xini", "allow") + ',' + file("1", "mem:/a.xini", "deny") + "]");
        final String wrongMode = base.replace("\"files\":[]", "\"files\":["
                + file("0", "mem:/a.xini", "ALLOW") + "]");

        assertMalformedRequest(descending, "overlay paths are not strictly ascending");
        assertMalformedRequest(duplicatePath, "overlay paths are not strictly ascending");
        assertMalformedRequest(duplicateKey, "the request does not form a valid execution request");
        assertMalformedRequest(duplicateResource, "the request does not form a valid execution request");
        assertMalformedRequest(wrongMode, "the script mode is not part of the format");
    }

    /**
     * Rejects a root target through the runtime request invariant.
     */
    @Test
    void rejectsRootTarget() {
        final String root = defaultRequest().replace("[[\"a\"]]", "[[]]");

        assertMalformedRequest(root, "the request does not form a valid execution request");
    }

    /**
     * Replaces framework range details for every finite script limit.
     */
    @Test
    void rejectsOutOfRangeLimits() {
        final String base = defaultRequest();
        final String depth = base.replace("\"maxCallDepth\":\"200\"", "\"maxCallDepth\":\"100001\"");
        final String deadline = base.replace("\"deadlineNanos\":\"5000000000\"",
                "\"deadlineNanos\":\"3600000000001\"");
        final String steps = base.replace("\"maxSteps\":\"1000000\"", "\"maxSteps\":\"0\"");

        assertLimitFailure(depth);
        assertLimitFailure(deadline);
        assertLimitFailure(steps);
    }

    /**
     * Rejects script overlay values before a request can cross the boundary.
     */
    @Test
    void rejectsScriptOverlayAtFactory() {
        final XiniValue.Script script = new XiniValue.Script(
                de.splatgames.aether.xini.model.value.ScriptText.of("1", "test.xini", 1, 1));
        final ExecutionRequest request = ExecutionRequest.evaluate(XiniPath.parse("a"))
                .withOverlay(Map.of(XiniPath.parse("b"), script));

        assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerRequest.of(request, List.of(), QuantityCatalog.empty()))
                .withMessage("a script value cannot cross the isolation boundary");
    }

    /**
     * Asserts one malformed request reason.
     *
     * @param text malformed request JSON
     * @param reason expected fixed reason
     */
    private static void assertMalformedRequest(@NotNull final String text, @NotNull final String reason) {
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(text)))
                .satisfies(failure -> assertThat(failure.reason()).isEqualTo(reason));
    }

    /**
     * Asserts canonical limit failure text and pointer.
     *
     * @param text request with an invalid limit
     */
    private static void assertLimitFailure(@NotNull final String text) {
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> XiniWire.REQUEST.decode(Json.parse(text)))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the limits are out of range");
                    assertThat(failure.path().toString()).isEqualTo("/limits");
                });
    }

    /**
     * Returns a minimal valid default request.
     *
     * @return canonical request JSON
     */
    @NotNull
    private static String defaultRequest() {
        return "{\"version\":1,\"kind\":\"evaluate\",\"targets\":[[\"a\"]],\"arguments\":[],"
                + "\"limits\":{\"maxSteps\":\"1000000\",\"maxCallDepth\":\"200\","
                + "\"maxAllocationUnits\":\"16777216\",\"maxLength\":\"1048576\","
                + "\"deadlineNanos\":\"5000000000\"},\"overlay\":[],\"files\":[]}";
    }

    /**
     * Returns one scalar boolean wire value.
     *
     * @param secret root secrecy flag
     * @return canonical wire value JSON
     */
    @NotNull
    private static String scalarValue(final boolean secret) {
        return "{\"secret\":" + secret + ",\"types\":[],\"nodes\":[{\"k\":\"bool\",\"v\":true}]}";
    }

    /**
     * Returns one encoded file object.
     *
     * @param key task key
     * @param resource canonical resource
     * @param mode script mode spelling
     * @return file JSON
     */
    @NotNull
    private static String file(@NotNull final String key, @NotNull final String resource,
                               @NotNull final String mode) {
        return "{\"key\":\"" + key + "\",\"resource\":\"" + resource + "\",\"mode\":\"" + mode
                + "\"}";
    }
}
