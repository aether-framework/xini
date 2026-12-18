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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies bounded and value-free codec output capture.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodeWriterTest {

    @Test
    void capturesScalarAndNestedKeyShapes() {
        final Encoded scalar = NodeWriter.encode(XiniCodecs.INT, 7);
        final XiniCodec<String> keys = XiniCodec.of(
                section -> section.getString("name"),
                (value, out) -> out.set("name", value).set("count", 2));
        final Encoded nested = NodeWriter.encode(keys, "private-marker");
        assertAll(
                () -> assertThat(scalar).isEqualTo(new Encoded.Value(7)),
                () -> assertThat(nested).isInstanceOf(Encoded.Keys.class),
                () -> assertThat(((Encoded.Keys) nested).keys().keySet()).containsExactly("name", "count"),
                () -> assertThat(nested.toString()).doesNotContain("private-marker"),
                () -> assertThat(scalar.toString()).doesNotContain("7"));
    }

    @Test
    void quantityCodecsWriteTheQuantityOrTheCarrierOfTheRecord() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", BigInteger.ONE)));
        final XiniType frames = XiniType.quantity("Frames", XiniType.LONG, List.of(XiniUnit.of("fr", BigInteger.ONE)));
        final XiniQuantity quantity = XiniQuantity.of(ticks, 987_654_321L);
        final Encoded direct = NodeWriter.encode(XiniCodecs.quantity("Ticks"), quantity);
        final Encoded record = NodeWriter.encode(XiniCodecs.quantityOf("Ticks", Ticks.class), new Ticks(987_654_321L));
        final Object carrier = ((Encoded.Value) record).value();

        assertAll(
                () -> assertThat(direct).isEqualTo(new Encoded.Value(quantity)),
                () -> assertThat(carrier)
                        .isEqualTo(new QuantityRecord.Carrier("Ticks", BigInteger.valueOf(987_654_321L))),
                () -> assertThat(carrier.toString()).isEqualTo("QuantityRecord.Carrier[Ticks]"),
                () -> assertThat(record.toString()).doesNotContain("987654321"),
                () -> assertThatThrownBy(() -> NodeWriter.encode(XiniCodecs.quantity("Ticks"),
                        XiniQuantity.of(frames, 987_654_321L)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the quantity has type Frames, not Ticks"));
    }

    /**
     * Record holding a count of ticks.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    @Test
    void recordCodecEncodesExactNamesAndSkipsEmptyOptionals() {
        final Encoded encoded = NodeWriter.encode(XiniCodecs.recordOf(Server.class),
                new Server("localhost", 25565, 100, new Tls(true, "cert.pem"), Optional.empty()));
        final Encoded.Keys root = (Encoded.Keys) encoded;
        final Encoded.Keys tls = (Encoded.Keys) root.keys().get("tls");
        assertAll(
                () -> assertThat(root.keys().keySet())
                        .containsExactly("host", "port", "maxPlayers", "tls"),
                () -> assertThat(root.keys()).doesNotContainKey("max_players").doesNotContainKey("motd"),
                () -> assertThat(tls.keys().keySet()).containsExactly("enabled", "cert"));
    }

    @Test
    void refusesMixedDuplicateEmptyAndUnsupportedOutput() {
        final XiniCodec<String> mixed = XiniCodec.of(section -> "", (value, out) -> {
            out.value(value);
            out.set("a", 2);
        });
        final XiniCodec<String> duplicate = XiniCodec.of(section -> "", (value, out) -> {
            out.set("a", 1);
            out.set("a", 2);
        });
        final XiniCodec<String> empty = XiniCodec.of(section -> "", (value, out) -> out.set("", value));
        final XiniCodec<String> dotted = XiniCodec.of(section -> "", (value, out) -> out.set("a.b", value));
        final XiniCodec<String> unsupported = XiniCodec.of(section -> "", (value, out) -> out.value(new Object()));
        assertAll(
                () -> assertThatThrownBy(() -> NodeWriter.encode(mixed, "x"))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(duplicate, "x"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(empty, "x"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(dotted, "x"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(unsupported, "x"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("java.lang.Object")
                        .hasMessageNotContaining("x"));
    }

    @Test
    void validatesCompositeValuesIterativelyAtBothDepthBoundaries() {
        final Object atLimit = nestedList(64);
        final Object beyondLimit = nestedList(65);
        final XiniCodec<Object> codec = XiniCodec.of(section -> "", (value, out) -> out.value(value));
        assertAll(
                () -> assertThat(NodeWriter.encode(codec, atLimit)).isInstanceOf(Encoded.Value.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(codec, beyondLimit))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("value nests deeper than 64 levels"),
                () -> assertThatThrownBy(() -> NodeWriter.encode(codec, List.of(new Object())))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> NodeWriter.encode(codec, Map.of(1, "value")))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void validatesSharedSublistsWithinABoundedDuration() {
        Object value = "leaf";
        for (int index = 0; index < 27; index++) {
            value = List.of(value, value);
        }
        final Object shared = value;
        final XiniCodec<Object> codec = XiniCodec.of(section -> "", (ignored, out) -> out.value(shared));
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> assertThat(NodeWriter.encode(codec, shared))
                .isInstanceOf(Encoded.Value.class));
    }

    @Test
    void detachesMutableCompositeValuesBeforeTheyBecomeEncodedOutput() {
        final List<Object> values = new ArrayList<>(List.of("first"));
        final XiniCodec<List<Object>> codec = XiniCodec.of(section -> List.of(), (value, out) -> out.value(value));
        final Encoded.Value encoded = (Encoded.Value) NodeWriter.encode(codec, values);
        values.set(0, new Object());
        assertAll(
                () -> assertThat(encoded.value()).isEqualTo(List.of("first")),
                () -> assertThat(encoded.value()).isNotSameAs(values));
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void requiresExactlyOneCodecOutput() {
        final XiniCodec<String> silent = XiniCodec.of(section -> "", (value, out) -> {
        });
        assertAll(
                () -> assertThatThrownBy(() -> NodeWriter.encode(silent, "x"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the codec wrote no value or keys"),
                () -> assertThatThrownBy(() -> NodeWriter.encode(null, "x"))
                        .isInstanceOf(NullPointerException.class).hasMessage("codec"),
                () -> assertThatThrownBy(() -> NodeWriter.encode(XiniCodecs.STRING, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"));
    }

    @NotNull
    private static Object nestedList(final int depth) {
        final Object[] current = {"leaf"};
        for (int index = 0; index < depth; index++) {
            current[0] = List.of(current[0]);
        }
        return current[0];
    }

    /**
     * Nested record encoder fixture.
     *
     * @param enabled enabled flag
     * @param cert certificate name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }

    /**
     * Record encoder fixture with a nested record and optional value.
     *
     * @param host host name
     * @param port listener port
     * @param maxPlayers player limit
     * @param tls nested TLS settings
     * @param motd optional message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host, int port, int maxPlayers, @NotNull Tls tls,
                         @NotNull Optional<String> motd) {
    }
}
