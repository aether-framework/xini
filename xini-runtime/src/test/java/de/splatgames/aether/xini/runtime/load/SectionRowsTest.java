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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.CellProbe;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the methods of a {@code Section} value end to end, over the production queries: the rows of the language,
 * what each method records, how a change reaches its reader, and secret and denied keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionRowsTest {

    /**
     * A configuration with a server section, a probe section that looks keys up and a section of three data keys.
     */
    private static final String APP = LoadFixture.ALLOW + """

            [server]
            port: int = 8080
            name = "edge"
            fn twice(x: int) -> int = x * 2
            [server.tls]
            on: boolean = true
            [three]
            a: int = 1
            b: int = 2
            c: int = 3
            fn f() -> int = 1
            check count = self.keys().len() == 3
            check order = self.keys() == ["a", "b", "c"]
            [probe]
            port: long = ${ match root.get("server.port") { Some(Value::Int(p)) => p, _ => 0L } }
            nope: boolean = ${ root.has("server.nope") }
            none: boolean = ${ match root.get("server.nope") { None => true, _ => false } }
            here: boolean = ${ root.has("server.port") }
            other: boolean = ${ root.has("server.twice") || root.has("server.tls") || root.has("server") }
            far: boolean = ${ root.has("zone.inner.key") }
            bad: boolean = ${ root.has("server..port") || root.has("") }
            text: string = ${ match root.server.get("name") { Some(Value::Text(t)) => t, _ => "" } }
            subs: int = ${ root.server.sections().len() }
            own: int = ${ self.keys().len() }
            """;

    @Test
    @DisplayName("the rows of the language: keys without functions and checks, get, has and None")
    void followsTheRows() {
        try (LoadFixture load = LoadFixture.of("app.xini", APP)) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.run(ExecutionRequest.check(List.of(path("three.count")))))).isEqualTo("true");
            assertThat(show(load.run(ExecutionRequest.check(List.of(path("three.order")))))).isEqualTo("true");
            assertThat(show(load.read("probe.port"))).isEqualTo("8080");
            assertThat(show(load.read("probe.nope"))).isEqualTo("false");
            assertThat(show(load.read("probe.none"))).isEqualTo("true");
            assertThat(show(load.read("probe.here"))).isEqualTo("true");
            assertThat(show(load.read("probe.other"))).as("a function and a section are no readable keys")
                    .isEqualTo("false");
            assertThat(show(load.read("probe.far"))).isEqualTo("false");
            assertThat(show(load.read("probe.bad"))).as("a malformed path is no key and no trap").isEqualTo("false");
            assertThat(show(load.read("probe.text"))).isEqualTo("edge");
            assertThat(show(load.read("probe.subs"))).isEqualTo("1");
            assertThat(show(load.read("probe.own"))).as("the computed keys of the section are keys").isEqualTo("10");
        }
    }

    @Test
    @DisplayName("each method records its path, an absent path its nearest section and a listing its section")
    void recordsReads() {
        try (LoadFixture load = LoadFixture.of("app.xini", APP)) {
            assertThat(load.read("probe.port").reads()).containsExactly(path("server.port"));
            assertThat(load.read("probe.nope").reads()).containsExactly(path("server"));
            assertThat(load.read("probe.none").reads()).containsExactly(path("server"));
            assertThat(load.read("probe.far").reads()).containsExactly(XiniPath.root());
            assertThat(load.read("probe.subs").reads()).containsExactly(path("server"));
            assertThat(load.run(ExecutionRequest.check(List.of(path("three.count")))).reads())
                    .containsExactly(path("three"));
        }
    }

    @Test
    @DisplayName("a change of the recorded section drops the reader of an absent key, and the next read sees the key")
    void invalidatesThroughSections() {
        try (LoadFixture first = LoadFixture.of("app.xini", APP)) {
            assertThat(show(first.read("probe.nope"))).isEqualTo("false");

            try (LoadFixture second = first.next(List.of("server"), "app.xini",
                    APP.replace("name = \"edge\"", "name = \"edge\"\nnope = 1"))) {
                assertThat(CellProbe.settled(second.cells, path("probe.nope"))).isNull();
                assertThat(show(second.read("probe.nope"))).isEqualTo("true");
            }
        }
    }

    @Test
    @DisplayName("names of secret keys are no secret, their values are: has and keys answer, get traps with XINI3020")
    void guardsSecrets() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                [db]
                secret pw = "hunter2"
                user = "app"
                [probe]
                hasPw: boolean = ${ root.has("db.pw") }
                names: boolean = ${ root.db.keys() == ["pw", "user"] }
                getPw: string = ${ match root.get("db.pw") { Some(Value::Text(t)) => t, _ => "" } }
                secret real: string = ${ match root.get("db.pw") { Some(Value::Text(t)) => t, _ => "" } }
                """)) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.read("probe.hasPw"))).isEqualTo("true");
            assertThat(show(load.read("probe.names"))).isEqualTo("true");
            final ScriptOutcome refused = load.read("probe.getPw");
            assertThat(show(refused))
                    .isEqualTo("XINI3020 `db.pw` is secret and cannot be read from a value that is not `secret`");
            assertThat(refused.toString()).doesNotContain("hunter2");
            final ScriptOutcome real = load.read("probe.real");
            assertThat(show(real)).isEqualTo("hunter2");
            assertThat(real.isSecret()).isTrue();
        }
    }

    @Test
    @DisplayName("get of a computed key of a file whose scripts do not run traps with XINI3019")
    void trapsDeniedScripts() {
        try (LoadFixture load = LoadFixture.of(
                "root.xini", LoadFixture.ALLOW + "#include 'base.xini'\n"
                        + "r: long = ${ match root.get(\"k\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "h: boolean = ${ root.has(\"k\") }\n",
                "base.xini", "#xini 1\nk: int = ${ 1 }\n")) {
            assertThat(show(load.read("r"))).startsWith("XINI3019 ");
            assertThat(show(load.read("h"))).as("has evaluates nothing").isEqualTo("true");
        }
    }

    /**
     * Describes an outcome by its value or the id of its code.
     *
     * @param outcome outcome
     * @return the canonical text of the value, {@code nothing} or the code and message
     */
    @NotNull
    private static String show(@NotNull final ScriptOutcome outcome) {
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().text();
            case ScriptOutcome.Nothing _ -> "nothing";
            case ScriptOutcome.ReturnedError error -> "error " + error.error().text();
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id() + " " + trapped.failure().message();
        };
    }

    /**
     * Parses a path.
     *
     * @param text dotted path
     * @return the path
     */
    @NotNull
    private static XiniPath path(@NotNull final String text) {
        return XiniPath.parse(text);
    }
}
