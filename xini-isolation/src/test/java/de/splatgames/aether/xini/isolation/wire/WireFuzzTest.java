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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes all isolation decoders for exception classification and canonical idempotence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireFuzzTest {

    /**
     * Greatest fuzz byte count converted to a Java string.
     */
    private static final int MAX_INPUT_BYTES = 65_536;

    /**
     * Two-file catalog that lets fuzz inputs reach quantity resolution.
     */
    @NotNull
    private static final QuantityCatalog QUANTITY_CATALOG = quantityCatalog();

    /**
     * Decodes arbitrary request JSON and checks canonical re-encoding.
     *
     * @param data arbitrary input bytes
     */
    @FuzzTest(maxDuration = "15s")
    void decodeRequest(@NotNull final byte[] data) {
        final JsonValue json = read(data);
        if (json == null) {
            return;
        }
        try {
            final WorkerRequest first = XiniWire.REQUEST.decode(json);
            final WorkerRequest second = XiniWire.REQUEST.decode(XiniWire.REQUEST.encode(first));
            assertThat(second).isEqualTo(first);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.reason()).isNotEmpty();
        }
    }

    /**
     * Decodes arbitrary response JSON and checks canonical re-encoding.
     *
     * @param data arbitrary input bytes
     */
    @FuzzTest(maxDuration = "15s")
    void decodeResponse(@NotNull final byte[] data) {
        final JsonValue json = read(data);
        if (json == null) {
            return;
        }
        try {
            final WorkerResponse first = XiniWire.RESPONSE.decode(json);
            final WorkerResponse second = XiniWire.RESPONSE.decode(XiniWire.RESPONSE.encode(first));
            assertThat(second).isEqualTo(first);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.reason()).isNotEmpty();
        }
    }

    /**
     * Decodes and resolves arbitrary flat values, allowing only classified malformed input.
     *
     * @param data arbitrary input bytes
     */
    @FuzzTest(maxDuration = "15s")
    void decodeValueAndResolve(@NotNull final byte[] data) {
        final JsonValue json = read(data);
        if (json == null) {
            return;
        }
        try {
            final WireValue first = XiniWire.VALUE.decode(json);
            final XiniValue resolved = first.resolve(QUANTITY_CATALOG);
            final WireValue canonical = WireValue.encode(resolved, QUANTITY_CATALOG);
            assertCanonicalValue(first, canonical, resolved);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.reason()).isNotEmpty();
        }
    }

    /**
     * Checks resolved-value canonicalization while allowing the two documented non-semantic table differences.
     *
     * <p>Node and type table order may differ while preserving a valid post-order/dependency-first representation.
     * Equal quantity declarations in two files may also produce a different tag. Those cases retain both table counts;
     * a changed count instead indicates that decoding accepted a second representation of a value.
     *
     * @param decoded structurally decoded value
     * @param canonical value freshly encoded from its resolved model value
     * @param resolved decoded model value
     */
    private static void assertCanonicalValue(@NotNull final WireValue decoded, @NotNull final WireValue canonical,
                                             @NotNull final XiniValue resolved) {
        if (decoded.equals(canonical)) {
            return;
        }
        final JsonArray decodedTypes = (JsonArray) decoded.json().require("types");
        final JsonArray canonicalTypes = (JsonArray) canonical.json().require("types");
        assertThat(decodedTypes.size()).isEqualTo(canonicalTypes.size());
        assertThat(decoded.nodeCount()).isEqualTo(canonical.nodeCount());
        assertThat(canonical.resolve(QUANTITY_CATALOG)).isEqualTo(resolved);
    }

    /**
     * Creates two files that each declare the quantity type exercised by fuzzed tags.
     *
     * @return immutable catalog containing both declarations
     */
    @NotNull
    private static QuantityCatalog quantityCatalog() {
        final ResourceId first = ResourceId.parse("mem:/a.xini");
        final ResourceId second = ResourceId.parse("mem:/b.xini");
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        return QuantityCatalog.of(List.of(
                QuantityTypes.of(first, List.of(declaration(first, ticks))),
                QuantityTypes.of(second, List.of(declaration(second, ticks)))));
    }

    /**
     * Creates one complete declaration for a fuzz-resolution catalog.
     *
     * @param resource file that declares the type
     * @param type resolved quantity type
     * @return declaration with the matching units
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ResourceId resource, @NotNull final XiniType type) {
        return new QuantityDeclaration(resource, "Ticks", false, Span.of(0, 0, 1), Span.of(0, 0, 1), XiniType.LONG,
                List.of(new QuantityDeclaration.UnitSite("t", Span.of(0, 0, 1), Span.of(0, 0, 1), BigInteger.ONE),
                        new QuantityDeclaration.UnitSite("sec", Span.of(0, 0, 1), Span.of(0, 0, 1),
                                BigInteger.valueOf(20))), type);
    }

    /**
     * Reads a bounded UTF-8-derived input with the host's actual transport limits.
     *
     * @param data arbitrary input bytes
     * @return parsed root, or {@code null} for malformed JSON
     */
    @org.jetbrains.annotations.Nullable
    private static JsonValue read(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_INPUT_BYTES ? data : Arrays.copyOf(data, MAX_INPUT_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);
        final JsonParseResult result = Json.read(text, IsolationProtocol.HOST_JSON_LIMITS);
        return result.value();
    }
}
