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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Adversarially verifies structural value-table validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueDecoderTest {

    /**
     * Rejects a child occurrence referenced twice and identifies its structural position.
     */
    @Test
    void rejectsDirectedAcyclicGraph() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"list\",\"of\":0}],\"nodes\":["
                + intNode("1") + ',' + intNode("2")
                + ", {\"k\":\"list\",\"t\":1,\"items\":[0,0]}]}");

        assertThat(failure.reason()).isEqualTo("the node is referenced more than once");
        assertThat(failure.path().toString()).isEqualTo("/nodes/2/items/1");
    }

    /**
     * Reports a shared map child at its single structural entry position.
     */
    @Test
    void rejectsSharedMapChildWithoutRepeatingPointerSegments() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"map\",\"of\":0}],\"nodes\":["
                + intNode("1") + ',' + intNode("2")
                + ", {\"k\":\"map\",\"t\":1,\"entries\":[[\"a\",0],[\"b\",0]]}]}");

        assertThat(failure.reason()).isEqualTo("the node is referenced more than once");
        assertThat(failure.path().toString()).isEqualTo("/nodes/2/entries/1");
    }

    /**
     * Rejects self and forward references before resolving any model object.
     */
    @Test
    void rejectsReferenceThatDoesNotPointBackward() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"list\",\"of\":0}],\"nodes\":["
                + intNode("1") + ',' + intNode("2")
                + ", {\"k\":\"list\",\"t\":1,\"items\":[2]}]}");

        assertThat(failure.reason()).isEqualTo("the child index must refer to an earlier node");
        assertThat(failure.path().toString()).isEqualTo("/nodes/2/items/0");
    }

    /**
     * Rejects every non-root node that is not owned by exactly one parent.
     */
    @Test
    void rejectsDisconnectedNode() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":[],\"nodes\":["
                + "{\"k\":\"bool\",\"v\":true},{\"k\":\"bool\",\"v\":false}]}");

        assertThat(failure.reason()).isEqualTo("the node is not part of the value");
        assertThat(failure.path().toString()).isEqualTo("/nodes/0");
    }

    /**
     * Rejects root node tables above the bound before walking their entries.
     */
    @Test
    void rejectsTooManyNodesBeforeReadingThem() {
        final int[] tooMany = new int[XiniWire.MAX_VALUE_NODES + 1];
        final JsonObject value = JsonObject.builder().put("secret", false).put("types", JsonArray.empty())
                .put("nodes", JsonArray.ofInts(tooMany)).build();

        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> XiniWire.VALUE.decode(value))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the value has too many nodes");
                    assertThat(failure.path().toString()).isEqualTo("/nodes");
                });
    }

    /**
     * Rejects child arrays longer than the preceding node table before reading their indices.
     */
    @Test
    void rejectsChildrenLongerThanAvailableEarlierNodes() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"list\",\"of\":0}],\"nodes\":["
                + intNode("1") + ",{\"k\":\"list\",\"t\":1,\"items\":[0,0]}]}");

        assertThat(failure.reason()).isEqualTo("the array is too long");
        assertThat(failure.path().toString()).isEqualTo("/nodes/1/items");
    }

    /**
     * Rejects every non-canonical integer payload spelling.
     */
    @Test
    void rejectsNonCanonicalIntegerSpellings() {
        final String[] rejected = {"007", "-0", "+1", "1_000", "0x1F", " 1", ""};
        for (final String text : rejected) {
            final JsonDecodeException failure = decodeFailure(intValue(text));
            assertThat(failure.reason()).as(text).isEqualTo("the integer is not in canonical form");
            assertThat(failure.path().toString()).as(text).isEqualTo("/nodes/0/v");
        }
    }

    /**
     * Rejects an overlong integer before constructing a big integer.
     */
    @Test
    void rejectsIntegerTextBeforeParsingMagnitude() {
        final JsonDecodeException failure = decodeFailure(intValue("1".repeat(4_098)));

        assertThat(failure.reason()).isEqualTo("the integer is too long");
        assertThat(failure.path().toString()).isEqualTo("/nodes/0/v");
    }

    /**
     * Rejects real aliases outside the exact binary64 grammar.
     */
    @Test
    void rejectsNonCanonicalRealSpellings() {
        final String[] rejected = {"0x1p3", "1d", "1.0f", "1e5", "nan"};
        for (final String text : rejected) {
            final JsonDecodeException failure = decodeFailure(realValue(text));
            assertThat(failure.reason()).as(text).isEqualTo("the real is not in canonical form");
            assertThat(failure.path().toString()).as(text).isEqualTo("/nodes/0/v");
        }
    }

    /**
     * Drops a model constructor's payload-bearing integer range detail.
     */
    @Test
    void dropsModelFailureMessage() {
        final WireValue wire = XiniWire.VALUE.decode(Json.parse(intValue("2147483648")));

        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> wire.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the node does not form a valid int value");
                    assertThat(failure.reason()).doesNotContain("2147483648");
                    assertThat(failure.path().toString()).isEqualTo("/nodes/0");
                });
    }

    /**
     * Rejects unknown quantity tags only when a load-specific catalog resolves them.
     */
    @Test
    void rejectsUnknownQuantityDuringResolution() {
        final String text = "{\"secret\":false,\"types\":[{\"k\":\"quantity\",\"name\":\"Ticks\","
                + "\"file\":\"mem:/missing.xini\"}],\"nodes\":[{\"k\":\"quantity\",\"t\":0,"
                + "\"count\":\"1\"}]}";
        final WireValue wire = XiniWire.VALUE.decode(Json.parse(text));

        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> wire.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the quantity type is not declared by the named file");
                    assertThat(failure.path().toString()).isEqualTo("/types/0");
                });
    }

    /**
     * Rejects built-in aliases and named entries that collide with built-ins.
     */
    @Test
    void rejectsNonCanonicalTypeSpelling() {
        final WireValue alias = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"i32\"}],\"nodes\":[{\"k\":\"int\",\"t\":0,"
                + "\"v\":\"1\",\"adaptable\":false}]}"));
        final WireValue named = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"named\",\"name\":\"int\"}],\"nodes\":[{\"k\":\"typed\",\"t\":0,"
                + "\"v\":\"x\"}]}"));

        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(
                        () -> alias.resolve(QuantityCatalog.empty()))
                .withMessageContaining("the type is not in canonical spelling");
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(
                        () -> named.resolve(QuantityCatalog.empty()))
                .withMessageContaining("a named type cannot use a built-in name");
    }

    /**
     * Rejects optional wrappers over optional types and collection nesting beyond the model bound.
     */
    @Test
    void enforcesTypeWrapperInvariantsAndDepth() {
        final WireValue nestedOptional = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"optional\",\"of\":0},"
                + "{\"k\":\"optional\",\"of\":1}],\"nodes\":[{\"k\":\"int\",\"t\":2,"
                + "\"v\":\"1\",\"adaptable\":false}]}"));
        final StringBuilder deep = new StringBuilder("{\"secret\":false,\"types\":[{\"k\":\"builtin\","
                + "\"name\":\"int\"}");
        for (int index = 1; index <= XiniType.MAX_DEPTH + 1; index++) {
            deep.append(",{\"k\":\"list\",\"of\":").append(index - 1).append('}');
        }
        deep.append("],\"nodes\":[{\"k\":\"list\",\"t\":").append(XiniType.MAX_DEPTH + 1)
                .append(",\"items\":[]}]}");
        final WireValue tooDeep = XiniWire.VALUE.decode(Json.parse(deep.toString()));

        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> nestedOptional.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> assertThat(failure.reason())
                        .isEqualTo("an optional type cannot wrap an optional type"));
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> tooDeep.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> assertThat(failure.reason()).isEqualTo("the type nests too deeply"));
    }

    /**
     * Rejects a quantity node whose declared type wraps a quantity in optionality.
     */
    @Test
    void rejectsOptionalQuantityType() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":[{\"k\":\"quantity\","
                + "\"name\":\"Ticks\",\"file\":\"mem:/a.xini\"},{\"k\":\"optional\",\"of\":0}],"
                + "\"nodes\":[{\"k\":\"quantity\",\"t\":1,\"count\":\"5\"}]}");

        assertThat(failure.reason()).isEqualTo("the quantity node requires a quantity type");
        assertThat(failure.path().toString()).isEqualTo("/nodes/0/t");
    }

    /**
     * Resolves the deepest collection type accepted by the model.
     */
    @Test
    void acceptsCollectionTypeAtMaximumDepth() {
        final StringBuilder value = new StringBuilder("{\"secret\":false,\"types\":[{\"k\":\"builtin\","
                + "\"name\":\"int\"}");
        for (int index = 1; index <= XiniType.MAX_DEPTH; index++) {
            value.append(",{\"k\":\"list\",\"of\":").append(index - 1).append('}');
        }
        value.append("],\"nodes\":[{\"k\":\"list\",\"t\":").append(XiniType.MAX_DEPTH)
                .append(",\"items\":[]}]}");

        final WireValue decoded = XiniWire.VALUE.decode(Json.parse(value.toString()));
        XiniType expectedType = XiniType.INT;
        for (int index = 1; index <= XiniType.MAX_DEPTH; index++) {
            expectedType = XiniType.listOf(expectedType);
        }

        assertThat(decoded.resolve(QuantityCatalog.empty()))
                .isEqualTo(new XiniValue.ListValue(List.of(), expectedType, null));
    }

    /**
     * Rejects a type table whose aggregate depth would amplify eager model type names.
     */
    @Test
    void rejectsTypeTableWhoseAggregateDepthExceedsBound() {
        final WireValue value = XiniWire.VALUE.decode(Json.parse(typeTableAboveAggregateDepthBound()));

        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> value.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the total type depth is too large");
                    assertThat(failure.path().toString()).startsWith("/types/");
                });
    }

    /**
     * Rejects duplicate and unused type entries before a value reaches the model.
     */
    @Test
    void rejectsDuplicateAndUnusedTypes() {
        final WireValue duplicate = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"builtin\",\"name\":\"int\"},"
                + "{\"k\":\"list\",\"of\":1}],\"nodes\":["
                + "{\"k\":\"int\",\"t\":0,\"v\":\"1\",\"adaptable\":false},"
                + "{\"k\":\"int\",\"t\":1,\"v\":\"2\",\"adaptable\":false},"
                + "{\"k\":\"list\",\"t\":2,\"items\":[0,1]}]}"));
        final JsonDecodeException unused = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"builtin\",\"name\":\"long\"}],"
                + "\"nodes\":[{\"k\":\"int\",\"t\":0,\"v\":\"1\",\"adaptable\":false}]}");

        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> duplicate.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> assertThat(failure.reason()).isEqualTo("the type occurs more than once"));
        assertThat(unused.reason()).isEqualTo("the type is not used");
        assertThat(unused.path().toString()).isEqualTo("/types/1");
    }

    /**
     * Keeps a map key marker out of the reason and pointer of malformed entry data.
     */
    @Test
    void neverCopiesMapKeyIntoFailureViews() {
        final JsonDecodeException failure = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"},{\"k\":\"map\",\"of\":0}],\"nodes\":["
                + intNode("1") + ",{\"k\":\"map\",\"t\":1,\"entries\":[[\"S3CR3T\"]]}]}");

        assertThat(failure.reason()).isEqualTo("a map entry does not contain two elements").doesNotContain("S3CR3T");
        assertThat(failure.path().toString()).isEqualTo("/nodes/1/entries/0").doesNotContain("S3CR3T");
    }

    /**
     * Rejects unknown members and present null optional members.
     */
    @Test
    void enforcesExactMemberSets() {
        final JsonDecodeException extra = decodeFailure("{\"secret\":false,\"types\":[],\"nodes\":["
                + "{\"k\":\"bool\",\"v\":true,\"S3CR3T\":1}]}");
        final JsonDecodeException source = decodeFailure("{\"secret\":false,\"types\":[],\"nodes\":["
                + "{\"k\":\"bool\",\"v\":true,\"src\":null}]}");

        assertThat(extra.reason()).isEqualTo("the member is not part of the format").doesNotContain("S3CR3T");
        assertThat(extra.path().toString()).isEqualTo("/nodes/0/member").doesNotContain("S3CR3T");
        assertThat(source.reason()).isEqualTo("expected a string");
        assertThat(source.path().toString()).isEqualTo("/nodes/0/src");
    }

    /**
     * Rejects invalid temporal text with a payload-free model reason.
     */
    @Test
    void catchesTemporalParserFailures() {
        final String text = "{\"secret\":false,\"types\":[{\"k\":\"builtin\",\"name\":\"date\"}],"
                + "\"nodes\":[{\"k\":\"temporal\",\"t\":0,\"v\":\"2024-02-30\"}]}";
        final WireValue wire = XiniWire.VALUE.decode(Json.parse(text));

        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> wire.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> {
                    assertThat(failure.reason()).isEqualTo("the node does not form a valid temporal value");
                    assertThat(failure.reason()).doesNotContain("2024-02-30");
                });
    }

    /**
     * Rejects invalid scalar ranges and temporal values without echoing their payloads.
     */
    @Test
    void rejectsInvalidScalarValuesWithoutEchoingPayloads() {
        final WireValue floatValue = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"float\"}],\"nodes\":[{\"k\":\"real\",\"t\":0,"
                + "\"v\":\"0.1\",\"adaptable\":false}]}"));
        final WireValue u8Value = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"u8\"}],\"nodes\":[{\"k\":\"int\",\"t\":0,"
                + "\"v\":\"256\",\"adaptable\":false}]}"));
        final WireValue extendedYear = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"date\"}],\"nodes\":[{\"k\":\"temporal\",\"t\":0,"
                + "\"v\":\"+12345-01-01\"}]}"));
        final JsonDecodeException nanos = decodeFailure("{\"secret\":false,\"types\":[],\"nodes\":["
                + "{\"k\":\"duration\",\"seconds\":\"0\",\"nanos\":\"1000000000\"}]}");

        assertInvalidNode(floatValue, "0.1");
        assertInvalidNode(u8Value, "256");
        assertInvalidNode(extendedYear, "+12345-01-01");
        assertThat(nanos.reason()).isEqualTo("the duration nanoseconds are out of range");
        assertThat(nanos.path().toString()).isEqualTo("/nodes/0/nanos");
    }

    /**
     * Rejects invalid UTF-16 text and source lexemes at their bounded structural fields.
     */
    @Test
    void rejectsUnpairedTextAndOverlongSource() {
        final WireValue unpaired = XiniWire.VALUE.decode(Json.parse("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"string\"}],\"nodes\":[{\"k\":\"text\",\"t\":0,"
                + "\"v\":\"\\ud800\"}]}"));
        final JsonDecodeException source = decodeFailure("{\"secret\":false,\"types\":["
                + "{\"k\":\"builtin\",\"name\":\"int\"}],\"nodes\":[{\"k\":\"int\",\"t\":0,"
                + "\"v\":\"1\",\"adaptable\":false,\"src\":\"" + "x".repeat(65_537) + "\"}]}");

        assertInvalidNode(unpaired, "\\ud800");
        assertThat(source.reason()).isEqualTo("the source text is too long");
        assertThat(source.path().toString()).isEqualTo("/nodes/0/src");
    }

    /**
     * Builds a structurally complete table with shallow branching above the aggregate depth bound.
     *
     * <p>The root references every earlier empty list node exactly once, which lets decoding reach type resolution
     * without requiring a large model value.
     *
     * @return valid wire JSON that exceeds only the aggregate type-depth bound during resolution
     */
    @NotNull
    private static String typeTableAboveAggregateDepthBound() {
        final StringBuilder text = new StringBuilder("{\"secret\":false,\"types\":[{\"k\":\"builtin\","
                + "\"name\":\"int\"}");
        List<Integer> prior = List.of(0);
        int nextIndex = 1;
        int depth = 0;
        int totalDepth = 0;
        while (depth < 500) {
            text.append(",{\"k\":\"list\",\"of\":").append(prior.getFirst()).append('}');
            prior = List.of(nextIndex++);
            depth++;
            totalDepth += depth;
        }
        while (totalDepth <= XiniWire.MAX_VALUE_TYPE_DEPTH_SUM) {
            final List<Integer> current = new ArrayList<>(prior.size() * 2);
            for (final int dependency : prior) {
                text.append(",{\"k\":\"list\",\"of\":").append(dependency).append('}');
                current.add(nextIndex++);
                text.append(",{\"k\":\"map\",\"of\":").append(dependency).append('}');
                current.add(nextIndex++);
                totalDepth += (depth + 1) * 2;
            }
            prior = current;
            depth++;
        }
        text.append("],\"nodes\":[");
        for (int index = 0; index < nextIndex - 1; index++) {
            if (index > 0) {
                text.append(',');
            }
            text.append("{\"k\":\"list\",\"t\":").append(index).append(",\"items\":[]}");
        }
        text.append(",{\"k\":\"list\",\"t\":").append(nextIndex - 1).append(",\"items\":[");
        for (int index = 0; index < nextIndex - 1; index++) {
            if (index > 0) {
                text.append(',');
            }
            text.append(index);
        }
        return text.append("]}]}").toString();
    }

    /**
     * Asserts the payload-free model failure used for a structurally valid scalar node.
     *
     * @param value decoded candidate value
     * @param marker rejected payload marker
     */
    private static void assertInvalidNode(@NotNull final WireValue value, @NotNull final String marker) {
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> value.resolve(QuantityCatalog.empty()))
                .satisfies(failure -> {
                    assertThat(failure.reason()).startsWith("the node does not form a valid").doesNotContain(marker);
                    assertThat(failure.path().toString()).isEqualTo("/nodes/0");
                });
    }

    /**
     * Returns one integer node object text.
     *
     * @param value canonical payload text
     * @return JSON object text
     */
    @NotNull
    private static String intNode(@NotNull final String value) {
        return "{\"k\":\"int\",\"t\":0,\"v\":\"" + value + "\",\"adaptable\":false}";
    }

    /**
     * Returns one complete integer wire value text.
     *
     * @param value candidate payload text
     * @return complete JSON text
     */
    @NotNull
    private static String intValue(@NotNull final String value) {
        return "{\"secret\":false,\"types\":[{\"k\":\"builtin\",\"name\":\"int\"}],\"nodes\":["
                + intNode(value) + "]}";
    }

    /**
     * Returns one complete binary64 wire value text.
     *
     * @param value candidate payload text
     * @return complete JSON text
     */
    @NotNull
    private static String realValue(@NotNull final String value) {
        return "{\"secret\":false,\"types\":[{\"k\":\"builtin\",\"name\":\"double\"}],"
                + "\"nodes\":[{\"k\":\"real\",\"t\":0,\"v\":\"" + value
                + "\",\"adaptable\":false}]}";
    }

    /**
     * Decodes malformed text and returns the expected codec failure.
     *
     * @param text malformed but syntactically valid JSON
     * @return decode failure
     */
    @NotNull
    private static JsonDecodeException decodeFailure(@NotNull final String text) {
        try {
            XiniWire.VALUE.decode(Json.parse(text));
            throw new AssertionError("value unexpectedly decoded");
        } catch (final JsonDecodeException failure) {
            return failure;
        }
    }
}
