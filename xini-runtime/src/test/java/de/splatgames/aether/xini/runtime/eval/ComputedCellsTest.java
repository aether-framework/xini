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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.Program;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static de.splatgames.aether.xini.runtime.eval.CellsFixture.number;
import static de.splatgames.aether.xini.runtime.eval.CellsFixture.read;
import static de.splatgames.aether.xini.runtime.eval.CellsFixture.sum;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies what the memo cells of one state keep, answer and drop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ComputedCellsTest {

    /**
     * Program, cells and executor of the test.
     */
    @NotNull
    private final CellsFixture fixture = new CellsFixture();

    @AfterEach
    void close() {
        this.fixture.close();
    }

    @Test
    @DisplayName("nothing runs before the first read, and the first read evaluates once")
    void isLazy() {
        this.fixture.program.key("a", sum("x")).key("b", sum("x"));
        this.fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b"));

        assertThat(this.fixture.cells().log().total()).isZero();
        assertThat(this.fixture.program.opened()).isZero();
        assertThat(show(this.fixture.read("a"))).isEqualTo("1");
        assertThat(this.fixture.cells().log().total()).isEqualTo(1L);
        assertThat(this.fixture.settled("b")).isNull();
    }

    @Test
    @DisplayName("renewed cells start empty, keep the log of the configuration and memoise within their state")
    void renewsWithoutAnyCell() {
        this.fixture.program.key("a", sum("x")).key("b", sum("a"));
        final MapView view = new MapView().data("x", XiniValue.of(1)).computed("a").computed("b");
        this.fixture.start(view);
        assertThat(show(this.fixture.read("b"))).isEqualTo("1");
        final ComputedCells before = this.fixture.cells();

        final ComputedCells next = before.renew(view.data("x", XiniValue.of(2)));
        this.fixture.program.cells(next);

        assertThat(next.settled(path("a"))).isNull();
        assertThat(next.settled(path("b"))).isNull();
        assertThat(before.settled(path("b"))).isNotNull();
        assertThat(next.log()).isSameAs(before.log());
        for (int read = 0; read < 2; read++) {
            assertThat(show(next.run(this.fixture.executor(), TestProgram.evaluate("b")).single())).isEqualTo("2");
        }
        assertThat(next.log().evaluations(path("b"))).isEqualTo(2L);
        assertThat(next.log().evaluations(path("a"))).isEqualTo(2L);
    }

    @Test
    @DisplayName("a save keeps every cell but those that listed a section whose order changed, and their readers")
    void carriesWhatASaveDoesNotReorder() {
        this.fixture.program.key("a", sum("s.x"))
                .key("n", (context, environment) -> XiniValue.of(environment.keys(context, path("s")).getFirst()))
                .key("r", (context, environment) -> Objects.requireNonNull(read(context, environment, "n"), "n"));
        this.fixture.start(new MapView().data("s.x", XiniValue.of(1)).data("s.y", XiniValue.of(2)).computed("a")
                .computed("n").computed("r"));
        this.fixture.read("a");
        assertThat(show(this.fixture.read("r"))).contains("x");

        final ComputedCells same = this.fixture.cells().carry(new MapView().data("s.x", XiniValue.of(1))
                .data("s.y", XiniValue.of(2)).computed("r").computed("n").computed("a"));
        final ComputedCells reordered = this.fixture.cells().carry(new MapView().data("s.y", XiniValue.of(2))
                .data("s.x", XiniValue.of(1)).computed("a").computed("n").computed("r"));

        for (final String key : List.of("a", "n", "r")) {
            assertThat(same.settled(path(key))).as(key).isNotNull();
        }
        assertThat(reordered.settled(path("a"))).isNotNull();
        assertThat(reordered.settled(path("n"))).isNull();
        assertThat(reordered.settled(path("r"))).isNull();
    }

    @Test
    @DisplayName("the pool table: evaluate, answer from the cell, invalidate on set, evaluate again")
    void followsThePoolTable() {
        this.fixture.program.key("pool.free", (context, environment) -> XiniValue.of(
                number(read(context, environment, "pool.max")) - number(read(context, environment, "pool.current"))));
        final MapView pool = new MapView().data("pool.current", XiniValue.of(0)).data("pool.max", XiniValue.of(64))
                .computed("pool.free");
        this.fixture.start(pool);

        final ScriptOutcome first = this.fixture.read("pool.free");
        assertThat(show(first)).isEqualTo("64");
        assertThat(first.reads()).containsExactly(path("pool.current"), path("pool.max"));
        final ScriptOutcome second = this.fixture.read("pool.free");
        assertThat(show(second)).isEqualTo("64");
        assertThat(second.reads()).containsExactly(path("pool.current"), path("pool.max"));
        assertThat(this.fixture.evaluations("pool.free")).isEqualTo(1L);
        assertThat(this.fixture.hits("pool.free")).isEqualTo(1L);

        this.fixture.change(pool.data("pool.current", XiniValue.of(10)), "pool.current");
        assertThat(this.fixture.settled("pool.free")).isNull();
        assertThat(this.fixture.evaluations("pool.free")).as("invalidation runs nothing").isEqualTo(1L);
        assertThat(show(this.fixture.read("pool.free"))).isEqualTo("54");
        assertThat(this.fixture.evaluations("pool.free")).isEqualTo(2L);
    }

    @Test
    @DisplayName("a change drops the readers of the changed key transitively and keeps an unrelated cell")
    void invalidatesTransitively() {
        this.fixture.program.key("b", sum("a")).key("c", sum("b")).key("d", sum("e"));
        final MapView view = new MapView().data("a", XiniValue.of(1)).data("e", XiniValue.of(7)).computed("b")
                .computed("c").computed("d");
        this.fixture.start(view);
        assertThat(show(this.fixture.read("c"))).isEqualTo("1");
        assertThat(show(this.fixture.read("d"))).isEqualTo("7");
        assertThat(this.fixture.settled("b")).isNotNull();

        this.fixture.change(view.data("a", XiniValue.of(2)), "a");

        assertThat(this.fixture.settled("b")).isNull();
        assertThat(this.fixture.settled("c")).isNull();
        assertThat(this.fixture.settled("d")).isNotNull();
        assertThat(show(this.fixture.read("c"))).isEqualTo("2");
        assertThat(this.fixture.evaluations("d")).isEqualTo(1L);
    }

    @Test
    @DisplayName("readersOf names the settled cells that read a changed path, transitively, and drops nothing")
    void namesTheReaders() {
        this.fixture.program.key("b", sum("a")).key("c", sum("b")).key("d", sum("e"));
        final MapView view = new MapView().data("a", XiniValue.of(1)).data("e", XiniValue.of(7)).computed("b")
                .computed("c").computed("d");
        this.fixture.start(view);
        assertThat(show(this.fixture.read("c"))).isEqualTo("1");
        assertThat(show(this.fixture.read("d"))).isEqualTo("7");

        assertThat(this.fixture.cells().readersOf(List.of(path("a")))).containsExactlyInAnyOrder(path("b"),
                path("c"));
        assertThat(this.fixture.cells().readersOf(List.of(path("e")))).containsExactly(path("d"));
        assertThat(this.fixture.cells().readersOf(List.of(path("x")))).isEmpty();
        assertThat(this.fixture.cells().readersOf(List.of())).isEmpty();
        assertThat(this.fixture.settled("b")).isNotNull();
        assertThat(this.fixture.settled("c")).isNotNull();
    }

    @Test
    @DisplayName("the dependants of a path are its transitive readers, and nothing is dropped by asking")
    void listsDependants() {
        this.fixture.program.key("b", sum("a")).key("c", sum("b")).key("d", sum("e"));
        this.fixture.start(new MapView().data("a", XiniValue.of(1)).data("e", XiniValue.of(7)).computed("b")
                .computed("c").computed("d"));
        assertThat(show(this.fixture.read("c"))).isEqualTo("1");
        assertThat(show(this.fixture.read("d"))).isEqualTo("7");

        assertThat(this.fixture.cells().dependants(List.of(path("a"))))
                .extracting(ComputedCells.CellKey::path).containsExactlyInAnyOrder(path("b"), path("c"));
        assertThat(this.fixture.cells().dependants(List.of(path("x")))).isEmpty();
        assertThat(this.fixture.settled("b")).isNotNull();
    }

    @Test
    @DisplayName("a cell records the cell it read, not that cell's inputs")
    void recordsCellsNotInputs() {
        this.fixture.program.key("b", sum("a")).key("c", sum("b"));
        this.fixture.start(new MapView().data("a", XiniValue.of(1)).computed("b").computed("c"));

        assertThat(this.fixture.read("c").reads()).containsExactly(path("b"));
        assertThat(Objects.requireNonNull(this.fixture.settled("c")).reads()).containsExactly(path("b"));
        assertThat(Objects.requireNonNull(this.fixture.settled("b")).reads()).containsExactly(path("a"));
    }

    @Test
    @DisplayName("a value trap is kept, read again without evaluation, and evaluated again after its input changes")
    void storesValueTraps() {
        this.fixture.program.key("a", (context, environment) -> {
            read(context, environment, "x");
            throw XiniTrap.of(context, XiniRuntimeCodes.DIVISION_BY_ZERO);
        });
        final MapView view = new MapView().data("x", XiniValue.of(1)).computed("a");
        this.fixture.start(view);

        assertThat(show(this.fixture.read("a"))).isEqualTo("XINI3002");
        final ScriptOutcome again = this.fixture.read("a");
        assertThat(show(again)).isEqualTo("XINI3002");
        assertThat(again.reads()).containsExactly(path("x"));
        assertThat(this.fixture.evaluations("a")).isEqualTo(1L);

        this.fixture.change(view.data("x", XiniValue.of(2)), "x");
        assertThat(show(this.fixture.read("a"))).isEqualTo("XINI3002");
        assertThat(this.fixture.evaluations("a")).isEqualTo(2L);
    }

    @Test
    @DisplayName("a nested value trap is kept in the raising cell and in every reader, each with its own chain")
    void storesNestedTraps() {
        this.fixture.program.key("a", sum("b")).key("b", sum("c")).key("c", (context, environment) -> {
            read(context, environment, "x");
            throw XiniTrap.of(context, XiniRuntimeCodes.DIVISION_BY_ZERO);
        });
        this.fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b").computed("c"));

        assertThat(failure(this.fixture.read("a")).keyChain()).containsExactly(path("a"), path("b"), path("c"));
        final ComputedCell.Failed c = (ComputedCell.Failed) Objects.requireNonNull(this.fixture.settled("c"));
        final ComputedCell.Failed b = (ComputedCell.Failed) Objects.requireNonNull(this.fixture.settled("b"));
        final ComputedCell.Failed a = (ComputedCell.Failed) Objects.requireNonNull(this.fixture.settled("a"));
        assertThat(c.outcome().failure().keyChain()).containsExactly(path("c"));
        assertThat(c.reads()).containsExactly(path("x"));
        assertThat(c.trap()).isNotNull();
        assertThat(b.outcome().failure().keyChain()).containsExactly(path("b"), path("c"));
        assertThat(b.reads()).containsExactly(path("c"));
        assertThat(a.outcome().failure().keyChain()).containsExactly(path("a"), path("b"), path("c"));
        assertThat(a.reads()).containsExactly(path("b"));
        assertThat(a.trap()).as("a host request keeps no trap").isNull();

        final ScriptOutcome hostReadOfB = this.fixture.read("b");
        assertThat(failure(hostReadOfB).keyChain()).containsExactly(path("b"), path("c"));
        assertThat(this.fixture.evaluations("b")).isEqualTo(1L);
        assertThat(this.fixture.evaluations("c")).isEqualTo(1L);
    }

    @ParameterizedTest
    @DisplayName("a limit trap is never kept, not even in the outermost cell; finished nested cells stay")
    @EnumSource(Limit.class)
    void storesNoLimitTrap(@NotNull final Limit limit) {
        this.fixture.program.key("d", (_, _) -> XiniValue.of(1)).key("a", sum("d", "b")).key("b", sum("c"))
                .key("c", limit.body);
        MapView view = new MapView().computed("a").computed("b").computed("c").computed("d");
        for (int index = 0; index < 20; index++) {
            this.fixture.program.key("e" + index, sum("e" + (index + 1)));
            view = view.computed("e" + index);
        }
        this.fixture.start(view.data("e20", XiniValue.of(1)));
        final ExecutionRequest request = TestProgram.evaluate("a").withLimits(limit.limits);

        assertThat(show(this.fixture.run(request))).isEqualTo(limit.code);
        assertThat(this.fixture.settled("a")).isNull();
        assertThat(this.fixture.settled("b")).isNull();
        assertThat(this.fixture.settled("c")).isNull();
        assertThat(this.fixture.settled("d")).isInstanceOf(ComputedCell.Value.class);

        assertThat(show(this.fixture.run(request))).isEqualTo(limit.code);
        assertThat(this.fixture.evaluations("a")).isEqualTo(2L);
        assertThat(this.fixture.evaluations("c")).isEqualTo(2L);
        assertThat(this.fixture.evaluations("d")).as("a finished nested cell is served").isEqualTo(1L);
    }

    @Test
    @DisplayName("a nested read of a host request's failure evaluates again, one of a kept trap throws it again")
    void rereadsTopLevelFailures() {
        this.fixture.program.key("b", (context, _) -> {
            throw XiniTrap.of(context, XiniRuntimeCodes.DIVISION_BY_ZERO);
        }).key("a", sum("b")).key("z", sum("b"));
        this.fixture.start(new MapView().computed("a").computed("b").computed("z"));

        assertThat(show(this.fixture.read("b"))).isEqualTo("XINI3002");
        assertThat(((ComputedCell.Failed) Objects.requireNonNull(this.fixture.settled("b"))).trap()).isNull();
        assertThat(failure(this.fixture.read("a")).keyChain()).containsExactly(path("a"), path("b"));
        assertThat(this.fixture.evaluations("b")).isEqualTo(2L);
        assertThat(((ComputedCell.Failed) Objects.requireNonNull(this.fixture.settled("b"))).trap()).isNotNull();

        assertThat(failure(this.fixture.read("z")).keyChain()).containsExactly(path("z"), path("b"));
        assertThat(this.fixture.evaluations("b")).isEqualTo(2L);
    }

    @ParameterizedTest
    @DisplayName("machine-dependent aborts and volatile results are never kept, a host function failure is")
    @EnumSource(Abort.class)
    void neverStoresMachineAborts(@NotNull final Abort abort) {
        final CancellationSource source = CancellationSource.create();
        this.fixture.program.key("a", new TestProgram.HandWritten((context, environment) -> {
            read(context, environment, "x");
            return abort.body.run(context, source);
        }, false, abort == Abort.VOLATILE));
        this.fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a"));
        final ExecutionRequest request = TestProgram.evaluate("a").withLimits(ScriptLimits.defaults()
                .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofMillis(200))).withCancellation(source.token());

        assertThat(show(this.fixture.run(request))).isEqualTo(abort.code);
        assertThat(this.fixture.settled("a") != null).isEqualTo(abort.stored);
        this.fixture.run(TestProgram.evaluate("a").withLimits(request.limits()));
        assertThat(this.fixture.evaluations("a")).isEqualTo(abort.stored ? 1L : 2L);
    }

    @Test
    @DisplayName("a cancelled nested evaluation keeps no cell for the nested key, and the next read evaluates it")
    void keepsNothingOfCancelledNestedEvaluations() {
        final CancellationSource source = CancellationSource.create();
        this.fixture.program.key("b", (context, _) -> {
            source.cancel();
            while (true) {
                context.step();
            }
        }).key("a", sum("b"));
        this.fixture.start(new MapView().computed("a").computed("b"));
        final ExecutionRequest request = TestProgram.evaluate("a").withLimits(ScriptLimits.defaults()
                .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofSeconds(30))).withCancellation(source.token());

        assertThat(show(this.fixture.run(request))).isEqualTo("XINI3016");
        assertThat(this.fixture.settled("b")).isNull();
        assertThat(this.fixture.settled("a")).isNull();
    }

    @Test
    @DisplayName("a volatile body is evaluated on every read, and so is every key that read it")
    void propagatesVolatility() {
        this.fixture.program.key("v", new TestProgram.HandWritten((_, _) -> XiniValue.of(1), false, true))
                .key("a", sum("v")).key("b", sum("a"));
        this.fixture.start(new MapView().computed("v").computed("a").computed("b"));

        final ScriptOutcome first = this.fixture.read("b");
        assertThat(show(first)).isEqualTo("1");
        assertThat(first.isVolatile()).isTrue();
        assertThat(first.isMemoisable()).isFalse();
        assertThat(this.fixture.read("a").isVolatile()).isTrue();
        this.fixture.read("b");

        assertThat(this.fixture.settled("a")).isNull();
        assertThat(this.fixture.settled("b")).isNull();
        assertThat(this.fixture.evaluations("b")).isEqualTo(2L);
        assertThat(this.fixture.evaluations("a")).isEqualTo(3L);
        assertThat(this.fixture.evaluations("v")).isEqualTo(3L);
    }

    @Test
    @DisplayName("a key that reads itself dynamically traps with XINI3010 and the chain, and the trap is kept")
    void trapsDynamicCycles() {
        this.fixture.program.key("a", sum("a")).key("r", sum("s")).key("s", sum("r"));
        this.fixture.start(new MapView().computed("a").computed("r").computed("s"));

        final ScriptOutcome self = this.fixture.read("a");
        assertThat(show(self)).isEqualTo("XINI3010");
        assertThat(failure(self).message()).isEqualTo("`a` needs its own value: a -> a");
        this.fixture.read("a");
        assertThat(this.fixture.evaluations("a")).isEqualTo(1L);

        final ScriptOutcome ring = this.fixture.read("r");
        assertThat(failure(ring).message()).isEqualTo("`r` needs its own value: r -> s -> r");
        assertThat(failure(ring).keyChain()).containsExactly(path("r"), path("s"));
    }

    @Test
    @DisplayName("a computed key of a file whose scripts do not run traps with XINI3019, its data keys read fine")
    void trapsDeniedScripts() {
        this.fixture.program.key("a", sum("denied")).key("b", sum("plain")).key("denied", sum("plain"));
        this.fixture.start(new MapView().denied("denied").data("plain", XiniValue.of(3)).computed("a")
                .computed("b"));

        final ScriptOutcome denied = this.fixture.read("a");
        assertThat(show(denied)).isEqualTo("XINI3019");
        assertThat(failure(denied).message()).isEqualTo("`denied` is a script in a file where scripts do not run");
        assertThat(show(this.fixture.read("b"))).isEqualTo("3");
        assertThat(this.fixture.evaluations("denied")).isZero();
    }

    @Test
    @DisplayName("a request with an overlay settles nothing, nested reads included")
    void overlayRunsSettleNothing() {
        this.fixture.program.key("a", sum("b")).key("b", sum("x"));
        this.fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b"));

        final ScriptOutcome overlaid = this.fixture.run(TestProgram.evaluate("a")
                .withOverlay(Map.of(path("x"), XiniValue.of(5))));

        assertThat(show(overlaid)).isEqualTo("5");
        assertThat(this.fixture.settled("a")).isNull();
        assertThat(this.fixture.settled("b")).isNull();
        assertThat(show(this.fixture.read("a"))).isEqualTo("1");
    }

    @Test
    @DisplayName("a request with an overlay skips every kept cell that read an overlaid key, also through other cells")
    void overlayRunsSkipStaleCells() {
        this.fixture.program.key("a", sum("b")).key("b", sum("x")).check("ok", new TestProgram.HandWritten(
                sum("a"), false, false));
        this.fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b"));
        assertThat(show(this.fixture.read("a"))).isEqualTo("1");
        assertThat(this.fixture.settled("b")).isNotNull();
        final Map<XiniPath, XiniValue> overlay = Map.of(path("x"), XiniValue.of(5));

        assertThat(show(this.fixture.run(TestProgram.evaluate("a").withOverlay(overlay)))).isEqualTo("5");
        assertThat(show(this.fixture.run(TestProgram.evaluate("b").withOverlay(overlay)))).isEqualTo("5");
        assertThat(show(this.fixture.run(ExecutionRequest.check(List.of(path("ok"))).withOverlay(overlay))))
                .isEqualTo("5");
        assertThat(show(this.fixture.read("a"))).isEqualTo("1");
    }

    @ParameterizedTest
    @DisplayName("a key removed after the check makes the reading key trap with XINI3007 in the new state")
    @ValueSource(booleans = {false, true})
    void trapsReadsOfRemovedKeys(final boolean settledBefore) {
        final Program keys = Program.withKeys("", """
                max: int = 5
                limit: int = ${ self.max }
                """);
        final CompiledScript limit = ClosureBackend.create(keys).compileBody(keys.key("limit"), "limit", false, false);
        this.fixture.program.key("limit", limit);
        final MapView view = new MapView().data("max", XiniValue.of(5)).computed("limit");
        this.fixture.start(view);
        if (settledBefore) {
            assertThat(show(this.fixture.read("limit"))).isEqualTo("5");
        }

        this.fixture.change(view.without("max"), "max");

        final ScriptOutcome removed = this.fixture.read("limit");
        assertThat(show(removed)).isEqualTo("XINI3007");
        assertThat(failure(removed).message()).isEqualTo("the read of the key `max` on an absent value");
        assertThat(removed.reads()).containsExactly(path("max"));
        this.fixture.change(view, "max");
        assertThat(show(this.fixture.read("limit"))).isEqualTo("5");
    }

    /**
     * Limit traps and the body that runs into each.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Limit {

        /**
         * Steps.
         */
        STEPS("XINI3011", ScriptLimits.defaults().withMaxSteps(1_000L), (context, _) -> {
            while (true) {
                context.step();
            }
        }),

        /**
         * Call depth, by a chain of twenty nested reads.
         */
        DEPTH("XINI3012", ScriptLimits.defaults().withMaxCallDepth(8), sum("e0")),

        /**
         * Allocation units.
         */
        ALLOCATION("XINI3013", ScriptLimits.defaults().withMaxAllocationUnits(1_000L), (context, _) -> {
            context.allocate(10_000L);
            return XiniValue.of(1);
        });

        /**
         * Expected code.
         */
        @NotNull
        private final String code;

        /**
         * Limits of the request.
         */
        @NotNull
        private final ScriptLimits limits;

        /**
         * Body of the innermost key.
         */
        @NotNull
        private final TestProgram.Body body;

        /**
         * Creates a row.
         *
         * @param code expected code
         * @param limits limits of the request
         * @param body body of the innermost key
         */
        Limit(@NotNull final String code, @NotNull final ScriptLimits limits, @NotNull final TestProgram.Body body) {
            this.code = code;
            this.limits = limits;
            this.body = body;
        }
    }

    /**
     * Ends of a run that are kept or not.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Abort {

        /**
         * Deadline.
         */
        DEADLINE("XINI3015", false, (context, _) -> {
            while (true) {
                context.step();
            }
        }),

        /**
         * Cancellation of the request in the middle of the run.
         */
        CANCELLATION("XINI3016", false, (context, source) -> {
            source.cancel();
            while (true) {
                context.step();
            }
        }),

        /**
         * The nesting bound of the native stack.
         */
        NESTING("XINI3017", false, (context, _) -> {
            throw new NestingLimitExceeded(ClosureBackend.MAX_ACTIVE_LEVELS, context.captureStackTrace());
        }),

        /**
         * A defect of the program.
         */
        INTERNAL("XINI3026", false, (_, _) -> {
            throw new IllegalStateException("a defect");
        }),

        /**
         * An error of a host.
         */
        HOST_ERROR("XINI3026", false, (_, _) -> {
            throw new AssertionError("a host error");
        }),

        /**
         * A volatile result.
         */
        VOLATILE("1", false, (_, _) -> XiniValue.of(1)),

        /**
         * A failed host function, which is deterministic like a value trap.
         */
        HOST_FUNCTION("XINI3018", true, (context, _) -> {
            throw XiniTrap.of(context, XiniRuntimeCodes.HOST_FUNCTION_FAILED, Arg.code("name", "env::get"),
                    Arg.text("reason", "it threw java.lang.IllegalStateException"));
        });

        /**
         * Expected outcome.
         */
        @NotNull
        private final String code;

        /**
         * Whether the result is kept.
         */
        private final boolean stored;

        /**
         * Body after the read of {@code x}.
         */
        @NotNull
        private final Ending body;

        /**
         * Creates a row.
         *
         * @param code expected outcome
         * @param stored whether it is kept
         * @param body body after the read
         */
        Abort(@NotNull final String code, final boolean stored, @NotNull final Ending body) {
            this.code = code;
            this.stored = stored;
            this.body = body;
        }
    }

    /**
     * End of a body that may cancel its own request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Ending {

        /**
         * Ends the body.
         *
         * @param context context
         * @param source cancellation of the request
         * @return the value
         */
        @NotNull
        XiniValue run(@NotNull final ExecutionContext context, @NotNull final CancellationSource source);
    }
}
