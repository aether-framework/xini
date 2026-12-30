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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests computed keys in the views beside the getters: entries, maps and trees, lenient reads, binding, codecs, schema
 * validation and export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedViewsTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Two keys whose scripts divide by zero, the first in listing order before the second.
     */
    private static final String TRAPS = ALLOW + "[s]\nz: int = 0\nok: int = ${ 2 + 3 }\n"
            + "q: int = ${ 1 / self.z }\nr: int = ${ 2 / self.z }\n";

    @Test
    @DisplayName("entries evaluates nothing; an entry's value evaluates against the state it was taken from")
    void entriesEvaluateNothing() {
        final XiniConfig config = load(ALLOW + "[s]\nb: int = 1\na: int = ${ self.b + 1 }\n");

        final PublishedState taken = state(config);
        final List<XiniEntry> entries = config.section("s").entries();
        final long before = taken.scripts().log().total();
        config.set("s.b", 10);
        final XiniEntry computed = entries.get(1);

        assertAll(
                () -> assertThat(before).isZero(),
                () -> assertThat(computed.isComputed()).isTrue(),
                () -> assertThat(computed.value()).isEqualTo(XiniValue.of(2)),
                () -> assertThat(taken.scripts().log().evaluations(XiniPath.parse("s.a"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("an entry whose script fails throws the script failure")
    void entryValueFails() {
        final XiniEntry entry = load(TRAPS).section("s").entries().get(2);

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class, entry::value);

        assertAll(
                () -> assertThat(failed.code()).isEqualTo("XINI3002"),
                () -> assertThat(failed.path()).isEqualTo(XiniPath.parse("s.q")));
    }

    @Test
    @DisplayName("toMap and toTree evaluate every computed key; secrets show as their wrapper")
    void mapAndTreeEvaluate() {
        final XiniConfig config = load(ALLOW + "[s]\np = 3\na: int = ${ 1 + 1 }\n"
                + "secret pw: string = ${ \"hun\" + \"ter2\" }\nsecret t = \"plain\"\n[s.inner]\nc: int = ${ 7 }\n");

        final Map<String, Object> map = config.section("s").toMap();
        final Map<String, Object> tree = config.section("s").toTree();

        assertAll(
                () -> assertThat(map).containsEntry("p", 3).containsEntry("a", 2).containsEntry("inner.c", 7),
                () -> assertThat(map.get("pw")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(map.get("t")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(map.toString()).doesNotContain("hunter2").doesNotContain("plain"),
                () -> assertThat(tree).containsEntry("a", 2).containsEntry("inner", Map.of("c", 7)),
                () -> assertThat(tree.get("pw")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.pw"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("toMap and toTree throw the failure of the first failing key in listing order")
    void mapAndTreeFail() {
        final XiniSection section = load(TRAPS).section("s");

        final XiniScriptFailedException map = assertThrows(XiniScriptFailedException.class, section::toMap);
        final XiniScriptFailedException tree = assertThrows(XiniScriptFailedException.class, section::toTree);

        assertAll(
                () -> assertThat(map.code()).isEqualTo("XINI3002"),
                () -> assertThat(map.path()).isEqualTo(XiniPath.parse("s.q")),
                () -> assertThat(tree.path()).isEqualTo(XiniPath.parse("s.q")));
    }

    @Test
    @DisplayName("a computed key whose result is None is left out of the map")
    void noneIsLeftOut() {
        final Map<String, Object> map = load(ALLOW + "[s]\nn: int? = ${ None }\np = 1\n").section("s").toMap();

        assertThat(map).containsExactly(Map.entry("p", 1));
    }

    @Test
    @DisplayName("a lenient read parses the string view of the result")
    void lenientParsesTheResult() {
        final XiniSection section = load(ALLOW + "[s]\np: string = ${ \"8080\" }\n").section("s");

        assertThat(section.lenient().getInt("p")).isEqualTo(8080);
    }

    @Test
    @DisplayName("codec getters and typed keys evaluate the script")
    void codecsEvaluate() {
        final XiniConfig config = load(ALLOW + "[s]\na: int = ${ 40 + 2 }\n");

        assertAll(
                () -> assertThat(config.get("s.a", XiniCodecs.INT)).isEqualTo(42),
                () -> assertThat(config.get(XiniKey.ofInt("s.a"))).isEqualTo(42),
                () -> assertThat(config.section("s").get(XiniKey.ofInt("a"))).isEqualTo(42));
    }

    @Test
    @DisplayName("a codec getter on a failing key throws the script failure")
    void codecFails() {
        final XiniConfig config = load(TRAPS);

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> config.get("s.q", XiniCodecs.INT));

        assertThat(failed.path()).isEqualTo(XiniPath.parse("s.q"));
    }

    @Test
    @DisplayName("binding evaluates computed components, a node included")
    void bindEvaluates() {
        final XiniConfig config = load(ALLOW + "[s]\np = 3\na: int = ${ 1 + 1 }\nn: int = ${ 5 }\n");

        final Computed bound = config.section("s").bind(Computed.class, BindOptions.defaults().ignoreUnknownKeys());
        final WithCodec coded = config.section("s").bind(WithCodec.class, BindOptions.defaults().ignoreUnknownKeys()
                .withCodec(Doubled.class, XiniCodecs.INT.map(value -> new Doubled(value * 2), Doubled::value)));

        assertAll(
                () -> assertThat(bound).isEqualTo(new Computed(3, 2)),
                () -> assertThat(coded.n()).isEqualTo(new Doubled(10)));
    }

    @Test
    @DisplayName("a failing component becomes one collected diagnostic in bind and tryBind")
    void bindCollectsTheFailure() {
        final XiniSection section = load(ALLOW + "[f]\nz: int = 0\nok: int = ${ 2 + 3 }\nq: int = ${ 1 / self.z }\n")
                .section("f");

        final XiniBindException failed = assertThrows(XiniBindException.class, () -> section.bind(Failing.class));
        final XiniResult<Failing> result = section.tryBind(Failing.class);

        assertAll(
                () -> assertThat(failed.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI3002"),
                () -> assertThat(result.codes()).containsExactly("XINI3002"),
                () -> assertThat(result.valueOrNull()).isNull());
    }

    @Test
    @DisplayName("schema validation at load evaluates no script")
    void schemaDoesNotEvaluate() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).schema(XiniSchema.of(XiniKey.ofInt("s.a")))
                .load(XiniSource.text("app.xini", ALLOW + "[s]\na: int = ${ 1 + 1 }\n"));

        assertAll(
                () -> assertThat(state(config).scripts().log().total()).isZero(),
                () -> assertThat(config.getInt("s.a")).isEqualTo(2));
    }

    @Test
    @DisplayName("an export that evaluates writes the result and leaves a masked secret unevaluated")
    void exportEvaluates() {
        final XiniConfig config = load(ALLOW + "[s]\na: int = ${ 40 + 2 }\nsecret pw: string = ${ \"x\" + \"y\" }\n");

        final String json = config.snapshot().export(XiniExport.json().withComputed(XiniExport.Computed.EVALUATE));

        assertAll(
                () -> assertThat(json).contains("42").doesNotContain("xy"),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.a"))).isEqualTo(1L),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.pw"))).isZero());
    }

    @Test
    @DisplayName("an export that evaluates a failing key throws the script failure unchanged")
    void exportFails() {
        final XiniConfig config = load(TRAPS);

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> config.snapshot().export(XiniExport.json().withComputed(XiniExport.Computed.EVALUATE)));

        assertAll(
                () -> assertThat(failed.code()).isEqualTo("XINI3002"),
                () -> assertThat(failed.path()).isEqualTo(XiniPath.parse("s.q")));
    }

    /**
     * Loads a text with scripts granted.
     *
     * @param text the file
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text));
    }

    /**
     * Returns the published state of a configuration.
     *
     * @param config the configuration
     * @return its current state
     */
    @NotNull
    private static PublishedState state(@NotNull final XiniConfig config) {
        return ((LiveConfig) config).state();
    }

    /**
     * A record with a plain and a computed component.
     *
     * @param p plain key
     * @param a computed key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Computed(int p, int a) {
    }

    /**
     * A value read through a codec.
     *
     * @param value the doubled integer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Doubled(int value) {
    }

    /**
     * A record that reads a computed key through a codec.
     *
     * @param p plain key
     * @param a computed key
     * @param n computed key read through the codec
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WithCodec(int p, int a, @NotNull Doubled n) {
    }

    /**
     * A record with a component whose script fails.
     *
     * @param z divisor
     * @param ok computed key that succeeds
     * @param q computed key that fails
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Failing(int z, int ok, int q) {
    }
}
