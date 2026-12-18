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

import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Tests the scripts of a load end to end, over the production queries: memoisation and invalidation, recursion, the
 * compilation of each definition once, and reads of overridden definitions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadScriptsTest {

    /**
     * The pool of the memoisation table.
     */
    private static final String POOL = LoadFixture.ALLOW + "\n[pool]\ncurrent: int = %d\nmax: int = 64\n"
            + "free: int = ${ self.max - self.current }\ncheck enough = self.max > self.current\n";

    @Test
    @DisplayName("the pool table: evaluate, answer from the memo, invalidate on a change, evaluate again")
    void followsThePoolTable() {
        try (LoadFixture first = LoadFixture.of("app.xini", POOL.formatted(0))) {
            assertThat(first.errors()).isEmpty();
            assertThat(first.cells.log().total()).as("nothing runs before the first read").isZero();

            final ScriptOutcome evaluated = first.read("pool.free");
            assertThat(show(evaluated)).isEqualTo("64");
            assertThat(evaluated.reads()).containsExactlyInAnyOrder(path("pool.max"), path("pool.current"));
            assertThat(show(first.read("pool.free"))).isEqualTo("64");
            assertThat(first.cells.log().evaluations(path("pool.free"))).isEqualTo(1L);
            assertThat(first.cells.log().hits(path("pool.free"))).isEqualTo(1L);

            try (LoadFixture second = first.next(List.of("pool.current"), "app.xini", POOL.formatted(10))) {
                assertThat(second.cells.isSettled(path("pool.free"))).isFalse();
                assertThat(second.cells.log().evaluations(path("pool.free"))).as("invalidation runs nothing")
                        .isEqualTo(1L);
                assertThat(show(second.read("pool.free"))).isEqualTo("54");
                assertThat(second.cells.log().evaluations(path("pool.free"))).isEqualTo(2L);
            }
        }
    }

    @Test
    @DisplayName("a check of a section runs over the production queries")
    void runsChecks() {
        try (LoadFixture load = LoadFixture.of("app.xini", POOL.formatted(0))) {
            final ScriptOutcome outcome = load.run(ExecutionRequest.check(List.of(path("pool.enough"))));

            assertThat(show(outcome)).isEqualTo("true");
            assertThat(outcome.reads()).containsExactlyInAnyOrder(path("pool.max"), path("pool.current"));
        }
    }

    @Test
    @DisplayName("a recursive function is no cycle: the value that calls it loads and evaluates")
    void recursionIsNoCycle() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n fn fact(n: long) -> long { if n <= 1 { 1 } else { n * fact(n - 1) } }\n}\n"
                + "[s]\nx: long = ${ fact(5) }\n")) {
            assertThat(load.errors()).isEmpty();
            assertThat(show(load.read("s.x"))).isEqualTo("120");
        }
    }

    @Test
    @DisplayName("a dynamic cycle loads and traps with XINI3010 and its chain, and the trap is kept")
    void trapsDynamicCycles() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                a: long = ${ match root.get("a") { Some(Value::Int(v)) => v, _ => 0L } }
                r: long = ${ match root.get("s") { Some(Value::Int(v)) => v, _ => 0L } }
                s: long = ${ match root.get("r") { Some(Value::Int(v)) => v, _ => 0L } }
                """)) {
            assertThat(load.errors()).as("a dynamic cycle is no load error").isEmpty();

            assertThat(show(load.read("a"))).isEqualTo("XINI3010 `a` needs its own value: a -> a");
            assertThat(show(load.read("a"))).isEqualTo("XINI3010 `a` needs its own value: a -> a");
            assertThat(load.cells.log().evaluations(path("a"))).isEqualTo(1L);
            assertThat(load.cells.log().hits(path("a"))).isEqualTo(1L);
            assertThat(show(load.read("r"))).isEqualTo("XINI3010 `r` needs its own value: r -> s -> r");
        }
    }

    @Test
    @DisplayName("a key that cycles back into a volatile evaluation is volatile itself and is not kept")
    void cyclesIntoVolatileKeys() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).build();
        try (LoadFixture load = LoadFixture.withPolicy(policy, "app.xini", LoadFixture.ALLOW + """
                script {
                    extern clock;
                }
                r: long = ${ match root.get("v") { Some(Value::Int(v)) => v, _ => 0L } }
                v: long = ${ (match root.get("r") { Some(Value::Int(n)) => n, _ => 0L }) + clock::unix_millis() }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome volatileFirst = load.run(ExecutionRequest.evaluate(path("v")));
            assertThat(volatileFirst.isVolatile()).isTrue();
            assertThat(load.cells.isSettled(path("r"))).as("r read v while v was being evaluated").isFalse();
            final ScriptOutcome reader = load.run(ExecutionRequest.evaluate(path("r")));
            assertThat(show(reader)).isEqualTo("XINI3010 `r` needs its own value: r -> v -> r");
            assertThat(reader.isVolatile()).isTrue();
            assertThat(load.cells.isSettled(path("r"))).isFalse();
        }
    }

    @Test
    @DisplayName("a key whose cycle passes through a volatile evaluation is volatile itself and is not kept")
    void cyclesThroughVolatileKeys() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).build();
        try (LoadFixture load = LoadFixture.withPolicy(policy, "app.xini", LoadFixture.ALLOW + """
                script {
                    extern clock;
                }
                p: long = ${ match root.get("q") { Some(Value::Int(v)) => v, _ => 0L } }
                q: long = ${ match root.get("w") { Some(Value::Int(v)) => v, _ => 0L } }
                w: long = ${ (match root.get("p") { Some(Value::Int(n)) => n, _ => 0L }) + clock::unix_millis() }
                """)) {
            assertThat(load.errors()).isEmpty();

            assertThat(load.run(ExecutionRequest.evaluate(path("q"))).isVolatile()).isTrue();
            assertThat(load.cells.isSettled(path("p"))).as("p cycled through the volatile w").isFalse();
            final ScriptOutcome reader = load.run(ExecutionRequest.evaluate(path("p")));
            assertThat(show(reader)).isEqualTo("XINI3010 `p` needs its own value: p -> q -> w -> p");
            assertThat(reader.isVolatile()).isTrue();
        }
    }

    @Test
    @DisplayName("each definition is compiled once, whichever program of the load asks")
    void compilesEachDefinitionOnce() {
        try (LoadFixture load = LoadFixture.of("app.xini", POOL.formatted(0))) {
            final CompiledScript script = load.program.computed(path("pool.free"));
            assertThat(script).isNotNull();
            final QueryStatistics before = load.queries.statistics();

            final CompiledScript again = load.program.computed(path("pool.free"));
            final CompiledScript other = load.scripts.program(load.queries, load.cells).computed(path("pool.free"));
            final QueryStatistics after = load.queries.statistics();

            assertThat(again).isSameAs(script);
            assertThat(other).isSameAs(script);
            assertThat(after.executions()).isEqualTo(before.executions());
            assertThat(after.memoHits()).isEqualTo(before.memoHits() + 2L);
            assertThat(load.program.computed(path("pool.max"))).as("a data key has no script").isNull();
            assertThat(load.program.computed(path("pool.nope"))).isNull();
        }
    }

    @Test
    @DisplayName("a read of an overridden computed definition evaluates that definition in its own cell")
    void readsOverriddenDefinitions() {
        try (LoadFixture load = LoadFixture.of(
                "root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\noverride port = ${ base::port + 1 }\n",
                "base.xini", "#xini 1\n#module base\n#scripts allow\nopen port = ${ 1 }\n")) {
            assertThat(load.errors()).isEmpty();
            final CompiledScript own = load.program.computed(path("port"));
            final CompiledScript replaced = load.program.computed(path("port"), load.resource("base.xini"));
            assertThat(own).isNotNull();
            assertThat(replaced).isNotNull().isNotSameAs(own);

            assertThat(show(load.read("port"))).isEqualTo("2");
            assertThat(load.cells.log().evaluations(path("port"))).as("both definitions ran").isEqualTo(2L);
            assertThat(show(load.read("port"))).isEqualTo("2");
            assertThat(load.cells.log().evaluations(path("port"))).isEqualTo(2L);
        }
    }

    @Test
    @DisplayName("the view of a state describes the winners and the definitions they replace")
    void describesTheState() {
        try (LoadFixture load = LoadFixture.of(
                "root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\noverride port = ${ base::port + 1 }\n"
                        + "[s]\nsecret pw = \"hunter2\"\nname = \"a\"\n[s.t]\nu = 1\n",
                "base.xini", "#xini 1\n#module base\n#scripts allow\nopen port = ${ 1 }\n")) {
            final ConfigurationView view = load.cells.view();

            assertThat(view.entry(path("port"))).isNotNull()
                    .satisfies(entry -> assertThat(entry.file()).isEqualTo(load.resource("root.xini")))
                    .satisfies(entry -> assertThat(entry.isComputed()).isTrue())
                    .satisfies(entry -> assertThat(entry.value()).isNull());
            assertThat(view.entry(path("port"), load.resource("base.xini"))).isNotNull()
                    .satisfies(entry -> assertThat(entry.file()).isEqualTo(load.resource("base.xini")));
            assertThat(view.entry(path("s.pw"))).isNotNull()
                    .satisfies(entry -> assertThat(entry.secret()).isTrue())
                    .satisfies(entry -> assertThat(entry.value()).isInstanceOf(XiniValue.Secret.class))
                    .satisfies(entry -> assertThat(String.valueOf(entry.value())).doesNotContain("hunter2"))
                    .satisfies(entry -> assertThat(entry.toString()).doesNotContain("hunter2"));
            assertThat(view.keys(path("s"))).containsExactly("pw", "name");
            assertThat(view.sections(path("s"))).containsExactly("t");
            assertThat(view.isSection(path("s.t"))).isTrue();
            assertThat(view.isSection(path("s.name"))).isFalse();
            assertThat(view.entry(path("s.nope"))).isNull();
        }
    }

    /**
     * Describes an outcome by its value or the id of its code.
     *
     * @param outcome outcome
     * @return the canonical text of the value, {@code nothing} or the code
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
