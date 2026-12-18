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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.internal.view.TextModeStates;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests ordered section listings and their flat and tree projections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionListingsTest {

    @Test
    void deepAndOwnListingsUseRelativeCanonicalPaths() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                host = "0.0.0.0"
                port = 8080
                [server.tls]
                enabled = true
                cert = "cert.pem"
                [server.limits.upload]
                max_bytes = 10485760L
                """
        );
        final XiniSection server = config.section("server");
        assertAll(
                () -> assertThat(server.ownKeys()).containsExactly("host", "port"),
                () -> assertThat(server.keys()).containsExactly(
                        "host", "port", "tls.enabled", "tls.cert", "limits.upload.max_bytes"),
                () -> assertThat(server.sections()).extracting(XiniSection::name)
                        .containsExactly("tls", "limits"),
                () -> assertThat(server.entries()).extracting(XiniEntry::path).containsExactly(
                        XiniPath.of("server", "host"),
                        XiniPath.of("server", "port"),
                        XiniPath.of("server", "tls", "enabled"),
                        XiniPath.of("server", "tls", "cert"),
                        XiniPath.of("server", "limits", "upload", "max_bytes")),
                () -> assertThat(server.ownEntries()).hasSize(2));
    }

    @Test
    void treeRepresentsValuesAndSectionsWithoutReservedNameCollisions() {
        final XiniConfig ordinary = Xini.parse("#xini 1\nlog = true\nlog.level = \"info\"\n");
        final XiniConfig reversed = Xini.parse("#xini 1\na.b = 2\na = 1\n");
        final XiniConfig ini = Xini.load(XiniSource.text("a.ini", "a = 1\n[a]\n$value = 2\n"));
        final XiniConfig chain = Xini.parse("#xini 1\na = 1\na.b = 2\na.b.c = 3\n");
        assertAll(
                () -> assertThat(ordinary.toMap()).containsExactlyEntriesOf(
                        orderedEntries("log", true, "log.level", "info")),
                () -> assertThat(ordinary.toTree().toString()).isEqualTo("{log={$value=true, level=info}}"),
                () -> assertThat(reversed.toTree().toString()).isEqualTo("{a={$value=1, b=2}}"),
                () -> assertThat(ini.keys()).containsExactly("a", "a.\"$value\""),
                () -> assertThat(ini.toTree().toString()).isEqualTo("{a={$value=1, \"$value\"=2}}"),
                () -> assertThat(chain.toTree().toString())
                        .isEqualTo("{a={$value=1, b={$value=2, c=3}}}"));
    }

    @Test
    void reopenedSectionsAndDuplicatesKeepFirstDefinitionOrder() {
        final XiniConfig config = Xini.load(XiniSource.text("a.ini", """
                [a]
                x=1
                [b]
                y=2
                [a]
                z=3
                x=4
                [empty]
                """));
        assertAll(
                () -> assertThat(config.keys()).containsExactly("a.x", "b.y", "a.z"),
                () -> assertThat(config.toMap().toString()).isEqualTo("{a.x=4, b.y=2, a.z=3}"),
                () -> assertThat(config.section("a").keys()).containsExactly("x", "z"),
                () -> assertThat(config.sections()).extracting(XiniSection::name)
                        .containsExactly("a", "b", "empty"),
                () -> assertThat(config.section("empty").exists()).isTrue(),
                () -> assertThat(config.section("empty").isEmpty()).isTrue(),
                () -> assertThat(config.toTree().toString()).isEqualTo("{a={x=4, z=3}, b={y=2}}"));
    }

    @Test
    void iniLevelListingsHoldTheTextOfTheFileWhileGettersClassify() {
        final XiniConfig ini = Xini.load(XiniSource.text("a.ini", "port = 50\nflag = true\n[s]\nx = 1.5\n"));
        final XiniConfig xini = Xini.parse("#xini 1\nport = 50\n");
        assertAll(
                () -> assertThat(ini.toMap()).containsEntry("port", "50").containsEntry("flag", "true")
                        .containsEntry("s.x", "1.5"),
                () -> assertThat(ini.toTree().get("port")).isEqualTo("50"),
                () -> assertThat(((Map<?, ?>) ini.toTree().get("s")).get("x")).isEqualTo("1.5"),
                () -> assertThat(ini.getInt("port")).isEqualTo(50),
                () -> assertThat(xini.toMap().get("port")).isInstanceOf(Number.class));
    }

    @Test
    void noValueClassificationMatchesGetterPresence() {
        final XiniConfig ini = Xini.load(XiniSource.text("a.ini", "flag\nempty =\n"));
        final XiniConfig xini = Xini.parse("#xini 1\nlog: path?\nk = 1\n");
        final XiniConfig sectionOnly = Xini.parse("#xini 1\n[s]\nlog: path?\n");
        assertAll(
                () -> assertThat(ini.keys()).containsExactly("flag", "empty"),
                () -> assertThat(ini.toMap().toString()).isEqualTo("{flag=, empty=}"),
                () -> assertThat(xini.keys()).containsExactly("k"),
                () -> assertThat(xini.has("log")).isTrue(),
                () -> assertThat(xini.isEmpty()).isFalse(),
                () -> assertThat(sectionOnly.section("s").exists()).isTrue(),
                () -> assertThat(sectionOnly.section("s").isEmpty()).isTrue(),
                () -> assertThat(sectionOnly.isEmpty()).isTrue());
    }

    @Test
    void secretValuesRemainMaskedInEveryListingAndStringForm() {
        final String firstSecret = "hunter2";
        final String secondSecret = "t0k";
        final XiniConfig config = Xini.parse("#xini 1\nsecret pw = \"" + firstSecret
                + "\"\n[db]\nsecret token = \"" + secondSecret + "\"\nuser = \"u\"\n");
        final XiniSection database = config.section("db");
        final Map<String, Object> flat = config.toMap();
        assertAll(
                () -> assertThat(flat.get("pw")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(flat.get("db.token")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(flat.toString()).isEqualTo("{pw=***, db.token=***, db.user=u}"),
                () -> assertThat(config.toTree().toString()).isEqualTo("{pw=***, db={token=***, user=u}}"),
                () -> assertThat(database.getString("token")).isEqualTo(secondSecret),
                () -> assertThat(List.of(flat.toString(), config.toTree().toString(),
                                config.keys().toString(), config.ownKeys().toString(),
                                config.entries().toString(), config.ownEntries().toString(),
                                config.sections().toString(), database.entries().toString(),
                                config.entry("pw").toString(), database.toString(),
                                config.toString(), config.snapshot().toString()))
                        .allSatisfy(text -> assertThat(text)
                                .doesNotContain(firstSecret)
                                .doesNotContain(secondSecret)));
    }

    @Test
    void deniedComputedEntriesListButValueProjectionsAggregateFailures() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nx = ${ 1 + 2 }\n[s]\ny = ${ 2 }\n");
        final XiniScriptDeniedException flat = assertThrows(
                XiniScriptDeniedException.class, config::toMap);
        final XiniScriptDeniedException tree = assertThrows(
                XiniScriptDeniedException.class, config::toTree);
        final XiniScriptDeniedException section = assertThrows(
                XiniScriptDeniedException.class, () -> config.section("s").toMap());
        assertAll(
                () -> assertThat(config.keys()).containsExactly("a", "x", "s.y"),
                () -> assertThat(config.entries().get(1).isComputed()).isTrue(),
                () -> assertThatThrownBy(() -> config.entries().get(1).value())
                        .isInstanceOf(XiniScriptDeniedException.class),
                () -> assertThat(flat.code()).isEqualTo("XINI5004"),
                () -> assertThat(flat.path()).isEqualTo(XiniPath.of("x")),
                () -> assertThat(flat.getMessage()).contains("`x`").contains("`s.y`")
                        .contains("read by toMap()"),
                () -> assertThat(tree.code()).isEqualTo("XINI5004"),
                () -> assertThat(section.path()).isEqualTo(XiniPath.of("s", "y")),
                () -> assertThat(section.getMessage()).contains("read by toMap() on section `s`"),
                () -> assertThat(config.section("s").keys()).containsExactly("y"));
    }

    @Test
    void textModePreservesScriptTextWithoutEvaluation() {
        final String secretMarker = "TOP_SECRET";
        final XiniSnapshot snapshot = TextModeStates.text("app.xini",
                "#xini 1\n#scripts text\na = 1\nx = ${ 1 + 2 }\nsecret y = ${ " + secretMarker + " }\n");
        final ScriptText script = (ScriptText) snapshot.toMap().get("x");
        assertAll(
                () -> assertThat(script.line()).isEqualTo(4),
                () -> assertThat(script.column()).isEqualTo(7),
                () -> assertThat(script.source()).hasSize(7),
                () -> assertThat(script.toString()).isEqualTo("ScriptText[mem:/app.xini:4:7, 7 chars]"),
                () -> assertThat(snapshot.entries().get(1).value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(snapshot.toTree().get("x")).isSameAs(script),
                () -> assertThat(snapshot.toMap().get("y")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(snapshot.getValue("y")).isInstanceOfSatisfying(XiniValue.Secret.class,
                        secret -> assertThat(SecretPayloads.reveal(secret)).isInstanceOf(XiniValue.Script.class)),
                () -> assertThat(snapshot.findValue("y")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(snapshot.entries().get(2).value()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(List.of(snapshot.toMap(), snapshot.toTree(), snapshot.entries(),
                                snapshot.findValue("y"), snapshot.findEntry("y")))
                        .allSatisfy(value -> assertThat(value.toString()).doesNotContain(secretMarker)));
    }

    @Test
    void mapsUsePlainImmutableJavaValuesAndPreserveOrder() {
        final XiniConfig ini = Xini.load(XiniSource.text("a.ini", "port = 8080\ndebug = yes\nd = 30s\n"));
        final XiniConfig xini = Xini.parse(
                "#xini 1\nlong = 5L\nlist = [1, 2]\nmap = {a = 1}\nnested.value = 1\n");
        final Map<String, Object> flat = xini.toMap();
        @SuppressWarnings("unchecked")
        final Map<String, Object> nested = (Map<String, Object>) xini.toTree().get("nested");
        assertAll(
                () -> assertThat(ini.toMap()).containsEntry("port", "8080")
                        .containsEntry("debug", "yes")
                        .containsEntry("d", "30s"),
                () -> assertThat(xini.toMap()).containsEntry("long", 5L)
                        .containsEntry("list", List.of(1, 2))
                        .containsEntry("map", Map.of("a", 1)),
                () -> assertThat(flat.keySet()).containsExactlyElementsOf(xini.keys()),
                () -> assertThatThrownBy(() -> xini.keys().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> flat.put("x", 1))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> nested.put("x", 1))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    void everyListedKeyRoundTripsThroughTheSameView() {
        final XiniConfig config = Xini.load(XiniSource.text("a.ini",
                "[server.tls]\ncert = a.pem\n[a]\n$value = 2\n"));
        final List<XiniSection> views = new ArrayList<>();
        views.add(config);
        views.addAll(config.sections());
        for (final XiniSection view : views) {
            for (final String key : view.keys()) {
                assertAll(
                        () -> assertThat(view.has(key)).isTrue(),
                        () -> assertThat(view.entry(key).path()).isEqualTo(view.path().resolve(key)));
            }
        }
    }

    @Test
    void indexedListingsCoverLargeFilesWithoutRepeatedWholeStateScans() {
        final StringBuilder source = new StringBuilder(800_000);
        for (int section = 0; section < 1_000; section++) {
            source.append("[s").append(section).append("]\n");
            for (int key = 0; key < 100; key++) {
                source.append('k').append(key).append('=').append(key).append('\n');
            }
        }
        final XiniConfig config = Xini.load(XiniSource.text("large.ini", source.toString()));
        int total = 0;
        for (final XiniSection section : config.sections()) {
            total += section.keys().size();
        }
        assertThat(total).isEqualTo(100_000);
    }

    /**
     * Builds a small insertion-ordered map from alternating keys and values.
     *
     * @param values alternating string keys and values
     * @return insertion-ordered map
     */
    @NotNull
    private static Map<String, Object> orderedEntries(@NotNull final Object... values) {
        final Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], values[index + 1]);
        }
        return result;
    }
}
