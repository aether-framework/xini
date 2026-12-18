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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises end-to-end non-disclosure properties of wire views and failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretWireTest {

    /**
     * Keeps transported marker text inside payload JSON and out of all object summaries.
     */
    @Test
    void keepsPayloadOutOfOrdinaryViews() {
        final ExecutionRequest runtime = ExecutionRequest.evaluate(XiniPath.parse("a"))
                .withOverlay(Map.of(XiniPath.parse("b"), XiniValue.of("S3CR3T")));
        final WorkerRequest request = WorkerRequest.of(runtime, List.of(), QuantityCatalog.empty());
        final ScriptOutcome runtimeOutcome = ScriptOutcome.value(XiniValue.of("S3CR3T"), ScriptStats.none())
                .withSecret(true);
        final WireOutcome outcome = WireOutcome.of(runtimeOutcome, QuantityCatalog.empty(), -1);
        final WorkerResponse response = WorkerResponse.of(List.of(outcome));
        final WireOutcome different = WireOutcome.of(
                ScriptOutcome.value(XiniValue.of("D1FF3R3"), ScriptStats.none()).withSecret(true),
                QuantityCatalog.empty(), -1);
        final WorkerResponse differentResponse = WorkerResponse.of(List.of(different));

        assertThat(Json.write(XiniWire.REQUEST.encode(request))).contains("S3CR3T");
        assertThat(Json.write(XiniWire.RESPONSE.encode(response))).contains("S3CR3T");
        assertThat(request.toString()).doesNotContain("S3CR3T");
        assertThat(outcome.toString()).doesNotContain("S3CR3T");
        assertThat(response.toString()).doesNotContain("S3CR3T");
        assertThat(outcome).isNotEqualTo(different);
        assertThat(outcome.hashCode()).isEqualTo(different.hashCode());
        assertThat(response.hashCode()).isEqualTo(differentResponse.hashCode());
    }

    /**
     * Keeps marker-bearing values and member names out of decode reasons and pointers.
     */
    @Test
    void keepsPayloadOutOfMalformedFailures() {
        final String[] malformed = {
                "{\"secret\":true,\"types\":[],\"nodes\":[{\"k\":\"bool\",\"v\":\"S3CR3T\"}]}",
                "{\"secret\":true,\"types\":[],\"nodes\":[{\"k\":\"bool\",\"v\":true,"
                        + "\"S3CR3T\":true}]}",
                "{\"secret\":true,\"types\":[{\"k\":\"named\",\"name\":\"S3CR3T\"}],"
                        + "\"nodes\":[{\"k\":\"typed\",\"t\":true,\"v\":\"S3CR3T\"}]}"
        };

        for (final String text : malformed) {
            try {
                XiniWire.VALUE.decode(Json.parse(text));
                throw new AssertionError("secret-shaped value unexpectedly decoded");
            } catch (final JsonDecodeException failure) {
                assertThat(failure.reason()).doesNotContain("S3CR3T");
                assertThat(failure.path().toString()).doesNotContain("S3CR3T");
                assertThat(XiniWire.diagnostic(failure).message().toPlainString()).doesNotContain("S3CR3T");
            }
        }
    }

    /**
     * Mutates every request member while retaining a marker-bearing payload and verifies failure views.
     */
    @Test
    void keepsSecretPayloadOutOfEveryMutatedRequestFailure() {
        final ExecutionRequest runtime = ExecutionRequest.evaluate(XiniPath.parse("a"))
                .withOverlay(Map.of(XiniPath.parse("b"), XiniValue.of("S3CR3T")));
        final WorkerRequest request = WorkerRequest.of(runtime, List.of(), QuantityCatalog.empty());
        final JsonObject encoded = (JsonObject) XiniWire.REQUEST.encode(request);
        final List<JsonValue> mutations = mutateEveryObjectMember(encoded);

        assertThat(mutations).hasSize(20);
        for (final JsonValue mutation : mutations) {
            final JsonDecodeException failure = requestFailure((JsonObject) mutation);
            assertThat(failure.reason()).doesNotContain("S3CR3T");
            assertThat(failure.path().toString()).doesNotContain("S3CR3T");
            assertThat(XiniWire.diagnostic(failure).message().toPlainString()).doesNotContain("S3CR3T");
        }
    }

    /**
     * Returns copies that replace every object member reachable through nested arrays and objects with a boolean.
     *
     * @param source encoded request fragment
     * @return immutable altered copies relative to the supplied fragment
     */
    @NotNull
    private static List<JsonValue> mutateEveryObjectMember(@NotNull final JsonValue source) {
        final List<JsonValue> result = new ArrayList<>();
        if (source instanceof JsonObject object) {
            for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
                result.add(replaceMember(object, entry.getKey(), JsonBoolean.TRUE));
                for (final JsonValue mutation : mutateEveryObjectMember(entry.getValue())) {
                    result.add(replaceMember(object, entry.getKey(), mutation));
                }
            }
        } else if (source instanceof JsonArray array) {
            for (int index = 0; index < array.size(); index++) {
                for (final JsonValue mutation : mutateEveryObjectMember(array.get(index))) {
                    final List<JsonValue> elements = new ArrayList<>(array.elements());
                    elements.set(index, mutation);
                    result.add(JsonArray.of(elements));
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Replaces one object member while preserving all other members and their order.
     *
     * @param source object to copy
     * @param replaced exact member to replace
     * @param value replacement JSON value
     * @return altered object copy
     */
    @NotNull
    private static JsonObject replaceMember(@NotNull final JsonObject source, @NotNull final String replaced,
                                            @NotNull final JsonValue value) {
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> entry : source.members().entrySet()) {
            result.put(entry.getKey(), entry.getKey().equals(replaced) ? value : entry.getValue());
        }
        return result.build();
    }

    /**
     * Decodes one malformed request and returns its classified codec failure.
     *
     * @param value malformed request candidate
     * @return decode failure
     */
    @NotNull
    private static JsonDecodeException requestFailure(@NotNull final JsonObject value) {
        try {
            XiniWire.REQUEST.decode(value);
            throw new AssertionError("request unexpectedly decoded");
        } catch (final JsonDecodeException failure) {
            return failure;
        }
    }
}
