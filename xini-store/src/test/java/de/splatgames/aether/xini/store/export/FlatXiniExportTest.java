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

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the flattened-XINI export: exact layout, masking, quantity declarations, origin comments and the round trip
 * through the loader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlatXiniExportTest {

    private static final String FIXTURE = """
            #xini 1
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            root = 1
            secret pw = "hunter2"
            delay: Ticks = 1minute30sec
            l: List<Ticks> = [20t, 40t]
            o: int? = 1
            m: Map<string, List<int>> = {a = [1]}
            big: bigint = 123456789012345678901234567890
            pe: period = P1M
            t: time = 10:15:00
            p: path = "/etc/x"
            f: float = 0.1F
            raw = 40t
            "a.b" = 1
            "$value" = 2
            a = 1
            a.b = 2
            [a.c]
            x = 3
            [s]
            read-only volatile required deprecated("say \\"hi\\"") k = "v"
            secret [db]
            p = 5
            [empty]
            """;

    private static final String REVEALED = """
            #xini 1

            unit Ticks: long { t = 1, sec = 20, minute = 1200 }

            root: int = 1
            secret pw: string = "hunter2"
            delay: Ticks = 1minute30sec
            l: List<Ticks> = [20t, 40t]
            o: int? = 1
            m: Map<string, List<int>> = { a = [1] }
            big: bigint = 123456789012345678901234567890
            pe: period = P1M
            t: time = 10:15
            p: path = "/etc/x"
            f: float = 0.1F
            raw: string = "40t"
            "a.b": int = 1
            "$value": int = 2
            a: int = 1

            [a]
            b: int = 2

            [a.c]
            x: int = 3

            [s]
            deprecated("say \\"hi\\"") required read-only volatile k: string = "v"

            [db]
            secret p: int = 5

            [empty]
            """;

    @NotNull
    private static String flat(@NotNull final String source, @NotNull final XiniExport options) {
        return ExportFixtures.export(ExportFixtures.load(source, ScriptMode.ALLOW), options).text();
    }

    @Test
    @DisplayName("the revealed fixture is written in the exact layout")
    void exactLayoutRevealed() {
        assertThat(flat(FIXTURE, XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL)))
                .isEqualTo(REVEALED);
    }

    @Test
    @DisplayName("by default secrets are written as the placeholder and keep their secret flag")
    void defaultMasksSecrets() {
        final String text = flat(FIXTURE, XiniExport.flatXini());
        assertAll(
                () -> assertThat(text).contains("secret pw = <redacted>\n"),
                () -> assertThat(text).contains("[db]\nsecret p = <redacted>\n"),
                () -> assertThat(text).doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("omitting secrets drops the key and keeps the written header of its section")
    void omitSecrets() {
        assertThat(flat("#xini 1\nsecret pw = \"x\"\nk = 1\nsecret [db]\np = 5\n",
                XiniExport.flatXini().withSecrets(XiniExport.Secrets.OMIT)))
                .isEqualTo("#xini 1\n\nk: int = 1\n\n[db]\n");
    }

    @Test
    @DisplayName("an empty snapshot is the header only")
    void emptySnapshot() {
        assertThat(flat("#xini 1\n", XiniExport.flatXini())).isEqualTo("#xini 1\n");
    }

    @Test
    @DisplayName("an INI file is a header and sections with string keys")
    void iniFile() {
        assertThat(flat("[s]\nk = v\n", XiniExport.flatXini())).isEqualTo("#xini 1\n\n[s]\nk: string = \"v\"\n");
    }

    @Test
    @DisplayName("root keys that follow section keys still come before the first header")
    void rootKeysFirst() {
        assertThat(flat("#xini 1\n[s]\nk = 1\n[t]\nj = 2\n", XiniExport.flatXini().withOrder(XiniExport.Order.SORTED)))
                .isEqualTo("#xini 1\n\n[s]\nk: int = 1\n\n[t]\nj: int = 2\n");
        assertThat(flat("#xini 1\nr = 1\n[s]\nk = 1\n", XiniExport.flatXini()))
                .isEqualTo("#xini 1\n\nr: int = 1\n\n[s]\nk: int = 1\n");
    }

    @Test
    @DisplayName("keys of one section are gathered under one header")
    void oneHeaderPerSection() {
        final String root = "#xini 1\n#include \"inc.xini\"\n[a]\nk3 = 3\n";
        final String inc = "#xini 1\n[a]\nk1 = 1\n[b]\nk2 = 2\n";
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(Map.of("app.xini", root, "inc.xini", inc),
                "app.xini", de.splatgames.aether.xini.model.header.ScriptCeiling.silent());
        assertThat(ExportFixtures.export(snapshot, XiniExport.flatXini()).text())
                .isEqualTo("#xini 1\n\n[a]\nk3: int = 3\nk1: int = 1\n\n[b]\nk2: int = 2\n");
    }

    @Test
    @DisplayName("origin comments name the file and the line, an included key its own file")
    void originComments() {
        final String root = "#xini 1\n#include \"inc.xini\"\nr = 1\n";
        final String inc = "#xini 1\n\nk1 = 1\n";
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(Map.of("app.xini", root, "inc.xini", inc),
                "app.xini", de.splatgames.aether.xini.model.header.ScriptCeiling.silent());
        assertThat(ExportFixtures.export(snapshot, XiniExport.flatXini().withOrigins(true)).text())
                .isEqualTo("#xini 1\n\nr: int = 1 # mem:/app.xini:3\nk1: int = 1 # mem:/inc.xini:3\n");
    }

    @Test
    @DisplayName("a quoted key and a key that starts with a dollar sign are quoted")
    void quotedKeys() {
        assertThat(flat("#xini 1\n[s]\n\"a.b\" = 1\n\"$value\" = 2\n", XiniExport.flatXini()))
                .isEqualTo("#xini 1\n\n[s]\n\"a.b\": int = 1\n\"$value\": int = 2\n");
    }

    @Test
    @DisplayName("a path and a URI are written as strings under their type")
    void pathsAndUris() {
        assertThat(flat("#xini 1\np: path = \"/etc/x\"\nu: uri = \"https://example.org/a\"\n", XiniExport.flatXini()))
                .isEqualTo("#xini 1\n\np: path = \"/etc/x\"\nu: uri = \"https://example.org/a\"\n");
    }

    @Test
    @DisplayName("an untyped unit-shaped value is a string")
    void untypedUnitShaped() {
        assertThat(flat("#xini 1\nraw = 40t\n", XiniExport.flatXini())).isEqualTo("#xini 1\n\nraw: string = \"40t\"\n");
    }

    @Test
    @DisplayName("a symbol reference is written as its constant, never as a script")
    void symbolReference() {
        assertThat(flat("#xini 1\n#define HOST \"example.org\"\n#define PORT 8080\nhost = ${HOST}\n"
                + "port: int = ${PORT}\n", XiniExport.flatXini()))
                .isEqualTo("#xini 1\n\nhost: string = \"example.org\"\nport: int = 8080\n");
    }

    @Test
    @DisplayName("a list of quantities is written under its declared type")
    void listOfQuantities() {
        assertThat(flat("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nl: List<Ticks> = [20t, 40t]\n",
                XiniExport.flatXini()))
                .isEqualTo("#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\n\nl: List<Ticks> = [20t, 40t]\n");
    }

    @Test
    @DisplayName("a deprecation message is escaped and round-trips")
    void deprecationMessage() {
        final String text = flat("#xini 1\ndeprecated(\"say \\\"hi\\\"\") k = 1\n", XiniExport.flatXini());
        assertThat(text).isEqualTo("#xini 1\n\ndeprecated(\"say \\\"hi\\\"\") k: int = 1\n");
        final XiniResolvedSnapshot reloaded = ExportFixtures.load(text);
        assertThat(reloaded.entries().getFirst().modifiers().deprecation()).isEqualTo("say \"hi\"");
    }

    @Test
    @DisplayName("modifiers are written in a fixed order and the layering modifiers are dropped")
    void modifierOrder() {
        assertThat(flat("#xini 1\nfinal required secret volatile read-only k = 1\n",
                XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL)))
                .isEqualTo("#xini 1\n\nrequired secret read-only volatile k: int = 1\n");
    }

    @Test
    @DisplayName("the exported text of a fixture without scripts loads to the same paths, types and values")
    void roundTrip() {
        final XiniResolvedSnapshot original = ExportFixtures.load(FIXTURE, ScriptMode.ALLOW);
        final String text = ExportFixtures.export(original,
                XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL)).text();
        final XiniResolvedSnapshot reloaded = ExportFixtures.load(text, ScriptMode.ALLOW);
        assertEquivalent(original, reloaded);
    }

    @Test
    @DisplayName("a second export of the reloaded file is byte-identical")
    void exportIsAFixedPoint() {
        final String once = flat(FIXTURE, XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL));
        final String twice = flat(once, XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL));
        assertThat(twice).isEqualTo(once);
    }

    @Test
    @DisplayName("an export keeps the unit a quantity or size was written in")
    void writtenUnitsAreKept() {
        final String source = """
                #xini 1
                unit Length: long { nm = 1, um = 1000nm, mm = 1000um, cm = 10mm, m = 1000mm, inch = 25400000nm,
                    ft = 12inch }
                a: Length = 254mm
                b: Length = 3048mm
                c: Length = 10inch
                d: Length = 0.5inch
                l: List<Length> = [120inch, 254mm]
                s: size = 1024KB
                t: size = 1000KiB
                """;
        final String text = flat(source, XiniExport.flatXini());

        assertThat(text).contains("a: Length = 254mm\n", "b: Length = 3048mm\n", "c: Length = 10inch\n",
                "d: Length = 0.5inch\n", "l: List<Length> = [120inch, 254mm]\n", "s: size = 1024KB\n",
                "t: size = 1000KiB\n");
        assertEquivalent(ExportFixtures.load(source), ExportFixtures.load(text));
        assertThat(flat(text, XiniExport.flatXini())).isEqualTo(text);
    }

    @Test
    @DisplayName("the JSON export of a flat export that was loaded again is the JSON export of the file")
    void jsonIsStableOverAFlatRoundTrip() {
        final String source = """
                #xini 1
                unit Mass: long { mg = 1, g = 1000mg, kg = 1000g }
                unit Length: long { um = 1, inch = 25400um, m = 1000000um }
                a: Mass = 1kg0g2mg
                b: Mass = 0kg0g
                c: Mass = 1.5kg
                d: Mass = 1kg500g
                e: Mass = 1.2345kg
                f: Mass = 0.5kg
                g: Mass = 0kg500g
                h: Length = 1m1inch
                i: Length = 0m0inch
                l: List<Mass> = [1kg0g2mg, 0kg0g]
                s: size = 0MB
                t: size = 1_500kB
                u: size = 1.5KiB
                v: List<size> = [0kB, 1.50MB]
                """;
        final String json = ExportFixtures.text(source, XiniExport.json().withIndent(0));
        final String text = flat(source, XiniExport.flatXini());

        assertThat(json).contains("\"a\":{\"value\":1000002,\"unit\":\"mg\"}",
                "\"b\":{\"value\":0,\"unit\":\"g\"}", "\"d\":{\"value\":1.5,\"unit\":\"kg\"}",
                "\"g\":{\"value\":500,\"unit\":\"g\"}", "\"i\":{\"value\":0,\"unit\":\"inch\"}",
                "\"s\":{\"value\":0,\"unit\":\"MB\"}", "\"t\":{\"value\":1500,\"unit\":\"kB\"}",
                "\"v\":[{\"value\":0,\"unit\":\"kB\"},{\"value\":1.5,\"unit\":\"MB\"}]");
        assertThat(text).contains("a: Mass = 1kg2mg\n", "b: Mass = 0g\n", "g: Mass = 500g\n", "i: Length = 0inch\n",
                "s: size = 0MB\n", "t: size = 1500kB\n", "v: List<size> = [0kB, 1.5MB]\n");
        assertThat(ExportFixtures.text(text, XiniExport.json().withIndent(0))).isEqualTo(json);
        assertThat(flat(text, XiniExport.flatXini())).isEqualTo(text);
    }

    @Test
    @DisplayName("a duration is written in the largest unit that divides it, whatever unit it was written in")
    void durationsFollowTheirOwnRule() {
        final String text = flat("#xini 1\na: duration = 1.5h\nb: duration = 90s\nc: duration = 120s\n"
                + "d: size = 1.5KiB\n", XiniExport.flatXini());
        assertThat(text).isEqualTo("#xini 1\n\na: duration = 90min\nb: duration = 90s\nc: duration = 2min\n"
                + "d: size = 1.5KiB\n");
    }

    @Test
    @DisplayName("an empty value in a collection of quantities is read back")
    void emptyCollections() {
        final String text = flat("#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nl: List<Ticks> = []\n"
                + "m: Map<string, Ticks> = {}\n", XiniExport.flatXini());
        assertThat(text).isEqualTo("#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\n\n"
                + "l: List<Ticks> = []\nm: Map<string, Ticks> = {}\n");
    }

    @Test
    @DisplayName("the exported text of the quantity fixture loads to equal types")
    void quantityTypesRoundTrip() {
        final String source = "#xini 1\nunit Ticks: long { t = 1, sec = 20t }\nd: Ticks = 3sec\n"
                + "o: Ticks? = 40t\nm: Map<string, List<Ticks>> = {a = [20t]}\n";
        final XiniResolvedSnapshot original = ExportFixtures.load(source);
        final XiniResolvedSnapshot reloaded = ExportFixtures.load(
                ExportFixtures.export(original, XiniExport.flatXini()).text());
        assertEquivalent(original, reloaded);
    }

    /**
     * Compares paths, value types, Java values and kept modifiers; source spelling differs by design.
     */
    private static void assertEquivalent(@NotNull final XiniResolvedSnapshot original,
                                         @NotNull final XiniResolvedSnapshot reloaded) {
        final Map<String, ResolvedEntry> expected = byPath(original);
        final Map<String, ResolvedEntry> actual = byPath(reloaded);
        assertThat(actual.keySet()).containsExactlyInAnyOrderElementsOf(expected.keySet());
        final Set<XiniModifier> kept = Set.of(XiniModifier.READ_ONLY, XiniModifier.VOLATILE, XiniModifier.SECRET,
                XiniModifier.REQUIRED, XiniModifier.DEPRECATED);
        for (final Map.Entry<String, ResolvedEntry> item : expected.entrySet()) {
            final ResolvedEntry before = item.getValue();
            final ResolvedEntry after = actual.get(item.getKey());
            final XiniValue left = unwrap(before.value());
            final XiniValue right = unwrap(after.value());
            assertAll(item.getKey(),
                    () -> assertThat(right.type()).as("type").isEqualTo(left.type()),
                    () -> assertThat(right.toJava()).as("value").isEqualTo(left.toJava()),
                    () -> assertThat(after.modifiers().retain(kept).asSet()).as("modifiers")
                            .isEqualTo(before.modifiers().retain(kept).asSet()),
                    () -> assertThat(after.modifiers().deprecation()).as("deprecation")
                            .isEqualTo(before.modifiers().deprecation()));
        }
    }

    @NotNull
    private static Map<String, ResolvedEntry> byPath(@NotNull final XiniResolvedSnapshot snapshot) {
        final Map<String, ResolvedEntry> result = new LinkedHashMap<>();
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.put(entry.path().toString(), entry);
        }
        return result;
    }

    @NotNull
    private static XiniValue unwrap(@org.jetbrains.annotations.Nullable final XiniValue value) {
        java.util.Objects.requireNonNull(value, "value");
        return SecretValues.unmask(value);
    }

    @Test
    @DisplayName("a decimal with a large exponent is written with an exponent and loads as the same decimal")
    void largeDecimalsKeepTheirExponent() {
        final String text = flat("""
                #xini 1
                a: decimal = 1e999999999
                b: decimal = -12.50e-999999999
                c: decimal = 1e3
                d: decimal = 2.50
                l: List<decimal> = [12.50e30]
                m: Map<string, decimal> = {k = 1e-300}
                """, XiniExport.flatXini());

        assertAll(
                () -> assertThat(text).isEqualTo("""
                        #xini 1

                        a: decimal = 1E+999999999
                        b: decimal = -1.250E-999999998
                        c: decimal = 1E+3
                        d: decimal = 2.50
                        l: List<decimal> = [1.250E+31]
                        m: Map<string, decimal> = { k = 1E-300 }
                        """),
                () -> assertThat(flat(text, XiniExport.flatXini())).isEqualTo(text));
    }
}
