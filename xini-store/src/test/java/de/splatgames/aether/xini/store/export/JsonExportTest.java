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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the JSON export: one test per value row, the path tree, ordering, layout and read-back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonExportTest {

    private static final String UNITS = "unit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n";

    @NotNull
    private static String compact(@NotNull final String body) {
        return ExportFixtures.text("#xini 1\n" + body, XiniExport.json().withIndent(0));
    }

    @Test
    @DisplayName("pretty layout uses two spaces and one final line feed")
    void prettyLayout() {
        assertThat(ExportFixtures.text("[s]\nk = v\n", XiniExport.json()))
                .isEqualTo("{\n  \"s\": {\n    \"k\": \"v\"\n  }\n}\n");
    }

    @Test
    @DisplayName("compact layout has no whitespace")
    void compactLayout() {
        assertThat(ExportFixtures.text("[s]\nk = v\n", XiniExport.json().withIndent(0)))
                .isEqualTo("{\"s\":{\"k\":\"v\"}}\n");
    }

    @Test
    @DisplayName("an empty snapshot is an empty object")
    void emptySnapshot() {
        assertAll(
                () -> assertThat(ExportFixtures.text("#xini 1\n", XiniExport.json())).isEqualTo("{}\n"),
                () -> assertThat(ExportFixtures.text("", XiniExport.json().withIndent(0))).isEqualTo("{}\n"));
    }

    @Test
    @DisplayName("booleans are JSON booleans")
    void booleans() {
        assertThat(compact("b: boolean = true\nc: boolean = false\n"))
                .isEqualTo("{\"b\":true,\"c\":false}\n");
    }

    @Test
    @DisplayName("integers of every width are written with all digits")
    void integers() {
        assertThat(compact("i: int = -5\nl: long = 9223372036854775807\n"
                + "big: bigint = 123456789012345678901234567890\n"))
                .isEqualTo("{\"i\":-5,\"l\":9223372036854775807,\"big\":123456789012345678901234567890}\n");
    }

    @Test
    @DisplayName("a float is written with the shortest decimal of the float")
    void floatsUseTheFloatSpelling() {
        assertThat(compact("f: float = 0.1F\n")).isEqualTo("{\"f\":0.1}\n");
    }

    @Test
    @DisplayName("a double is written with the JDK spelling of the double")
    void doubles() {
        assertThat(compact("d: double = 1.5e300\ne: double = 0.25\nn: double = -0.0\n"))
                .isEqualTo("{\"d\":1.5E300,\"e\":0.25,\"n\":-0.0}\n");
    }

    @Test
    @DisplayName("NaN and the infinities are strings because JSON has no number for them")
    void nonFiniteReals() {
        assertThat(compact("a: double = NaN\nb: double = Infinity\nc: double = -Infinity\n"))
                .isEqualTo("{\"a\":\"NaN\",\"b\":\"Infinity\",\"c\":\"-Infinity\"}\n");
    }

    @Test
    @DisplayName("a decimal keeps its scale")
    void decimals() {
        assertThat(compact("d: decimal = 1.50\n")).isEqualTo("{\"d\":1.50}\n");
    }

    @Test
    @DisplayName("strings are written decoded and escaped")
    void strings() {
        assertThat(compact("s: string = \"say \\\"hi\\\"\\n\"\nc: char = 'x'\n"))
                .isEqualTo("{\"s\":\"say \\\"hi\\\"\\n\",\"c\":\"x\"}\n");
    }

    @Test
    @DisplayName("an untyped unit-shaped value is text")
    void untypedUnitShapedValueIsText() {
        assertThat(compact("raw = 40t\n")).isEqualTo("{\"raw\":\"40t\"}\n");
    }

    @Test
    @DisplayName("paths and URIs are strings")
    void typedValues() {
        assertThat(compact("p: path = \"/etc/x\"\nu: uri = \"https://example.org/a\"\n"))
                .isEqualTo("{\"p\":\"/etc/x\",\"u\":\"https://example.org/a\"}\n");
    }

    @Test
    @DisplayName("durations and periods are ISO-8601 strings")
    void durationsAndPeriods() {
        assertThat(compact("d: duration = 30s\np: period = P1M\n"))
                .isEqualTo("{\"d\":\"PT30S\",\"p\":\"P1M\"}\n");
    }

    @Test
    @DisplayName("a size is its byte count")
    void sizes() {
        assertAll(
                () -> assertThat(compact("s: size = 4KiB\n")).isEqualTo("{\"s\":{\"value\":4,\"unit\":\"KiB\"}}\n"),
                () -> assertThat(compact("s: size = 10MB\n")).isEqualTo("{\"s\":{\"value\":10,\"unit\":\"MB\"}}\n"),
                () -> assertThat(compact("s: size = 1.5KiB\n"))
                        .isEqualTo("{\"s\":{\"value\":1.5,\"unit\":\"KiB\"}}\n"),
                () -> assertThat(compact("s: size = 1.50MB\n"))
                        .isEqualTo("{\"s\":{\"value\":1.5,\"unit\":\"MB\"}}\n"),
                () -> assertThat(compact("s: List<size> = [1kB, 2B]\n"))
                        .isEqualTo("{\"s\":[{\"value\":1,\"unit\":\"kB\"},{\"value\":2,\"unit\":\"B\"}]}\n"));
    }

    @Test
    @DisplayName("a quantity is an object of its exact amount and its largest readable written unit, value first")
    void quantities() {
        assertAll(
                () -> assertThat(compact(UNITS + "delay: Ticks = 1minute30sec\n"))
                        .isEqualTo("{\"delay\":{\"value\":1.5,\"unit\":\"minute\"}}\n"),
                () -> assertThat(compact("unit Length: long { nm = 1, mm = 1000000nm }\nw: Length = 254mm\n"))
                        .isEqualTo("{\"w\":{\"value\":254,\"unit\":\"mm\"}}\n"),
                () -> assertThat(compact("unit Mass: long { g = 1, kg = 1000g }\nm: Mass = 1.5kg\n"))
                        .isEqualTo("{\"m\":{\"value\":1.5,\"unit\":\"kg\"}}\n"),
                () -> assertThat(compact("unit Length: long { um = 1, inch = 25400um, m = 1000000um }\n"
                        + "w: Length = 1m1inch\n"))
                        .isEqualTo("{\"w\":{\"value\":1025400,\"unit\":\"um\"}}\n"),
                () -> assertThat(compact("unit Length: long { um = 1, inch = 25400um, m = 1000000um }\n"
                        + "w: Length = 1m254um\n"))
                        .isEqualTo("{\"w\":{\"value\":1000254,\"unit\":\"um\"}}\n"),
                () -> assertThat(compact("unit Length: long { um = 1, inch = 25400um, m = 1000000um }\n"
                        + "w: Length = 0.5inch\n"))
                        .isEqualTo("{\"w\":{\"value\":0.5,\"unit\":\"inch\"}}\n"),
                () -> assertThat(compact(UNITS + "z: Ticks = 0minute\nn: Ticks = -40t\n"))
                        .isEqualTo("{\"z\":{\"value\":0,\"unit\":\"minute\"},"
                                + "\"n\":{\"value\":-40,\"unit\":\"t\"}}\n"));
    }

    @Test
    @DisplayName("quantities in lists and maps nest their objects")
    void quantitiesInComposites() {
        assertThat(compact(UNITS + "l: List<Ticks> = [20t, 2sec]\nm: Map<string, Ticks> = {a = 1minute}\n"))
                .isEqualTo("{\"l\":[{\"value\":20,\"unit\":\"t\"},{\"value\":2,\"unit\":\"sec\"}],"
                        + "\"m\":{\"a\":{\"value\":1,\"unit\":\"minute\"}}}\n");
    }

    @Test
    @DisplayName("integers beyond 2^53 are exact JSON numbers")
    void integersBeyondDoublePrecision() {
        assertThat(compact("a: long = 9007199254740993\nb: long = 9223372036854775807\n"
                + "c: long = -9223372036854775808\nd: u64 = 18446744073709551615\ne: long = -9007199254740993\n"))
                .isEqualTo("{\"a\":9007199254740993,\"b\":9223372036854775807,\"c\":-9223372036854775808,"
                        + "\"d\":18446744073709551615,\"e\":-9007199254740993}\n");
    }

    @Test
    @DisplayName("dates and times are ISO-8601 strings")
    void temporals() {
        assertThat(compact("d: date = 2024-01-02\nt: time = 10:15:00\nm: datetime = 2024-01-02T10:15:00\n"
                + "o: offsetdatetime = 2024-01-02T10:15:00+01:00\n"))
                .isEqualTo("{\"d\":\"2024-01-02\",\"t\":\"10:15:00\",\"m\":\"2024-01-02T10:15:00\","
                        + "\"o\":\"2024-01-02T10:15:00+01:00\"}\n");
    }

    @Test
    @DisplayName("lists are arrays and maps are objects, nested")
    void composites() {
        assertThat(compact("l: List<int> = [1, 2]\nm: Map<string, List<int>> = {a = [1], b = []}\ne: List<int> = []\n"))
                .isEqualTo("{\"l\":[1,2],\"m\":{\"a\":[1],\"b\":[]},\"e\":[]}\n");
    }

    @Test
    @DisplayName("a symbol reference is written as its constant")
    void symbolReference() {
        assertThat(compact("#define HOST \"example.org\"\n#define PORT 8080\nhost = ${HOST}\nport: int = ${PORT}\n"))
                .isEqualTo("{\"host\":\"example.org\",\"port\":8080}\n");
    }

    @Test
    @DisplayName("a key that is also a section is an object with a first member $value")
    void keyAndSection() {
        assertThat(ExportFixtures.text("#xini 1\na = 1\na.b = 2\n[a.c]\nx = 3\n", XiniExport.json()))
                .isEqualTo("{\n  \"a\": {\n    \"$value\": 1,\n    \"b\": 2,\n    \"c\": {\n"
                        + "      \"x\": 3\n    }\n  }\n}\n");
    }

    @Test
    @DisplayName("a segment that starts with a dollar sign gets one more dollar sign")
    void dollarSegments() {
        assertThat(compact("a = 1\na.b = 2\n\"$value\" = 3\n\"$x\" = 4\n[s]\n\"$value\" = 5\n"))
                .isEqualTo("{\"a\":{\"$value\":1,\"b\":2},\"$$value\":3,\"$$x\":4,\"s\":{\"$$value\":5}}\n");
    }

    @Test
    @DisplayName("a quoted key with a dot is one member")
    void quotedKeyWithDot() {
        assertThat(compact("[s]\n\"a.b\" = 1\n")).isEqualTo("{\"s\":{\"a.b\":1}}\n");
    }

    @Test
    @DisplayName("a section without keys is an empty object")
    void emptySection() {
        assertThat(compact("a = 1\n[empty]\n")).isEqualTo("{\"a\":1,\"empty\":{}}\n");
    }

    @Test
    @DisplayName("sorted order sorts the members of every object, sections included")
    void sortedOrder() {
        final String source = "#xini 1\nz = 1\nb = 2\n[m]\nz = 1\na = 2\n[b2]\n[a]\nx = 1\n";
        assertAll(
                () -> assertThat(ExportFixtures.text(source, XiniExport.json().withIndent(0)))
                        .isEqualTo("{\"z\":1,\"b\":2,\"m\":{\"z\":1,\"a\":2},\"a\":{\"x\":1},\"b2\":{}}\n"),
                () -> assertThat(ExportFixtures.text(source,
                        XiniExport.json().withIndent(0).withOrder(XiniExport.Order.SORTED)))
                        .isEqualTo("{\"a\":{\"x\":1},\"b\":2,\"b2\":{},\"m\":{\"a\":2,\"z\":1},\"z\":1}\n"));
    }

    @Test
    @DisplayName("keys of one section from different files are gathered in snapshot order")
    void keysOfOneSectionAcrossIncludes() {
        final String root = "#xini 1\n#include \"inc.xini\"\n[a]\nk3 = 3\n";
        final String inc = "#xini 1\n[a]\nk1 = 1\n[b]\nk2 = 2\n";
        final var snapshot = ExportFixtures.load(java.util.Map.of("app.xini", root, "inc.xini", inc), "app.xini",
                de.splatgames.aether.xini.model.header.ScriptCeiling.silent());
        assertThat(ExportFixtures.export(snapshot, XiniExport.json().withIndent(0)).text())
                .isEqualTo("{\"a\":{\"k3\":3,\"k1\":1},\"b\":{\"k2\":2}}\n");
    }

    @Test
    @DisplayName("the exported document reads back member by member")
    void readBack() {
        final String text = ExportFixtures.text("#xini 1\n" + UNITS
                + "secret pw = \"hunter2\"\nname = \"app\"\nport: int = 8080\nd: Ticks = 90sec\n[a]\nk = true\n"
                + "[a.b]\nl: List<int> = [1, 2]\n", XiniExport.json());
        final JsonValue parsed = Json.parse(text);
        final JsonObject root = (JsonObject) parsed;
        final List<String> names = new ArrayList<>(root.members().keySet());
        assertAll(
                () -> assertThat(names).containsExactly("pw", "name", "port", "d", "a"),
                () -> assertThat(root.require("pw").toString()).isEqualTo("\"***\""),
                () -> assertThat(root.require("port").toString()).isEqualTo("8080"),
                () -> assertThat(root.require("d").toString()).isEqualTo("{\"value\":90,\"unit\":\"sec\"}"),
                () -> assertThat(((JsonObject) root.require("a")).require("k").toString()).isEqualTo("true"),
                () -> assertThat(((JsonArray) ((JsonObject) ((JsonObject) root.require("a")).require("b")).require("l"))
                        .size()).isEqualTo(2));
    }
}
