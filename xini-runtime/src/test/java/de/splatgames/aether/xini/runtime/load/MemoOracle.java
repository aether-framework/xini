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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.CellProbe;
import de.splatgames.aether.xini.runtime.eval.ComputedCell;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads every computed key of a generated configuration through the memo cells of a sequence of states and compares
 * each outcome with a fresh evaluation of the same state, whose cells are empty.
 *
 * <p>The oracle is "memoised equals fresh": the same value, the same code and message of a trap, the same secret and
 * volatile flags. One difference is allowed and nothing else. A limit depends on the budget, and a memoised read
 * spends less of it than a fresh one, and a limit trap is never kept: a memoised read that ends at a limit needs a
 * fresh read that ends at a limit too, and a memoised read that succeeds where the fresh one ends at a limit equals a
 * fresh read with the default limits.
 *
 * <p>Every outcome, failure and settled cell is checked against every secret value the configuration had, and a trap
 * is accepted only with a code that a feature of the configuration raises.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoOracle {

    /**
     * Limits of every read: small enough that deep recursion ends at a limit.
     */
    @NotNull
    static final ScriptLimits LIMITS = ScriptLimits.defaults().withMaxSteps(3_000L).withMaxCallDepth(64)
            .withDeadline(Duration.ofSeconds(30L));

    /**
     * Limits of a read that meets them early: a changed key under it must not leave a trap behind.
     */
    @NotNull
    private static final ScriptLimits TIGHT = ScriptLimits.defaults().withMaxSteps(400L).withMaxCallDepth(16)
            .withDeadline(Duration.ofSeconds(30L));

    /**
     * Grants of the host: a fixed clock, so that a volatile key gives the same value in both reads.
     */
    @NotNull
    private static final ScriptPolicy POLICY = ScriptPolicy.allow()
            .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).build();

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private MemoOracle() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks a configuration over a number of states.
     *
     * <p>Each state reads every computed key in an order the choices give, and then a few of them again. Each state
     * after the first sets data keys and derives its cells from the state before.
     *
     * @param configuration the configuration, changed in place by each step
     * @param choices source of the order and of the changes
     * @param states number of states
     * @param label what produced the configuration, for the messages
     * @return what the memoised reads reached
     */
    @NotNull
    static Set<Reached> check(@NotNull final MemoConfiguration configuration,
                              @NotNull final MemoConfiguration.Choices choices, final int states,
                              @NotNull final String label) {
        final Set<Reached> reached = EnumSet.noneOf(Reached.class);
        LoadFixture state = LoadFixture.withPolicy(POLICY, "app.xini", configuration.text());
        try {
            for (int step = 0; step < states; step++) {
                if (step > 0) {
                    final List<String> changed = configuration.set(choices);
                    final LoadFixture next = state.next(changed, "app.xini", configuration.text());
                    state.close();
                    state = next;
                    for (final String path : configuration.computedPaths()) {
                        if (CellProbe.settled(state.cells, XiniPath.parse(path)) != null) {
                            reached.add(Reached.KEPT);
                        }
                    }
                }
                final String where = label + ", state " + step + ":\n" + configuration.text();
                assertThat(state.errors()).as("errors of %s", where).isEmpty();
                masksTheView(state, configuration, where);
                final List<String> paths = configuration.computedPaths();
                final List<String> order = new ArrayList<>(paths);
                for (int index = order.size() - 1; index > 0; index--) {
                    final int other = choices.consumeInt(0, index);
                    order.set(other, order.set(index, order.get(other)));
                }
                final int again = choices.consumeInt(0, paths.size());
                for (int index = 0; index < again; index++) {
                    order.add(paths.get(choices.consumeInt(0, paths.size() - 1)));
                }
                for (final String path : order) {
                    read(state, configuration, choices, path, reached, where);
                }
                final MemoConfiguration.Feature focus = configuration.focus();
                if (step == 0 && focus != null) {
                    assertThat(reached).as("the focus of %s", where).contains(Reached.valueOf(focus.name()));
                }
            }
        } finally {
            state.close();
        }
        return reached;
    }

    /**
     * Reads one key through the cells and fresh, and compares the two outcomes.
     *
     * @param state the state
     * @param configuration its configuration
     * @param choices source of the limits and of the overlay of the read
     * @param text dotted path of the key
     * @param reached what the memoised reads reached, added to
     * @param where description for the messages
     */
    private static void read(@NotNull final LoadFixture state, @NotNull final MemoConfiguration configuration,
                             @NotNull final MemoConfiguration.Choices choices, @NotNull final String text,
                             @NotNull final Set<Reached> reached, @NotNull final String where) {
        final XiniPath path = XiniPath.parse(text);
        final String what = "read of " + text + " in " + where;
        final long hits = state.cells.log().hits(path);
        final ScriptLimits limits = switch (choices.consumeInt(0, 3)) {
            case 0 -> TIGHT;
            case 1 -> ScriptLimits.defaults();
            default -> LIMITS;
        };
        final ExecutionRequest request = ExecutionRequest.evaluate(path).withLimits(limits);
        final boolean settledBefore = CellProbe.settled(state.cells, path) != null;
        final ScriptOutcome memo = state.run(request);
        if (state.cells.log().hits(path) > hits) {
            reached.add(Reached.HIT);
        }
        final ScriptOutcome fresh = state.fresh(request);
        masks(memo, configuration, what);
        masks(fresh, configuration, what);
        final ComputedCell cell = CellProbe.settled(state.cells, path);
        if (cell != null) {
            masks(cell.toString(), configuration, what);
        }
        if (memo.isVolatile()) {
            assertThat(cell).as("a volatile result is not kept: %s", what).isNull();
        }
        if (isLimit(memo)) {
            assertThat(cell).as("a limit trap is never kept: %s", what).isNull();
            assertThat(settledBefore).as("a settled key is served under any limits: %s", what).isFalse();
        }
        if (isLimit(memo) || isLimit(fresh)) {
            assertThat(isLimit(fresh)).as("a limit of the memoised read limits the fresh read: %s\n%s\n%s",
                    describe(memo), describe(fresh), what).isTrue();
            if (!isLimit(memo)) {
                assertThat(describe(memo)).as("value under the default limits: %s", what)
                        .isEqualTo(describe(state.fresh(ExecutionRequest.evaluate(path))));
            }
        } else {
            assertThat(describe(memo)).as("memoised equals fresh: %s", what).isEqualTo(describe(fresh));
        }
        if (choices.consumeInt(0, 4) == 0) {
            overlaid(state, configuration, choices, path, reached, what);
        }
        final Reached kind = classify(memo);
        assertThat(kind.raisedBy() == null || configuration.features().contains(kind.raisedBy()))
                .as("%s needs a feature that raises it: %s", describe(memo), what).isTrue();
        reached.add(kind);
    }

    /**
     * Reads a key under an overlay of one data key, which keeps and settles nothing, and compares it with a fresh read.
     *
     * @param state the state
     * @param configuration its configuration
     * @param choices source of the overlay
     * @param path path of the key
     * @param reached what the reads reached, added to
     * @param what description for the messages
     */
    private static void overlaid(@NotNull final LoadFixture state, @NotNull final MemoConfiguration configuration,
                                 @NotNull final MemoConfiguration.Choices choices, @NotNull final XiniPath path,
                                 @NotNull final Set<Reached> reached, @NotNull final String what) {
        final MemoConfiguration.Overlay overlay = configuration.overlay(choices);
        final ExecutionRequest request = ExecutionRequest.evaluate(path).withLimits(LIMITS)
                .withOverlay(Map.of(XiniPath.parse(overlay.path()), XiniValue.of(overlay.value())));
        final boolean before = CellProbe.settled(state.cells, path) != null;
        final ScriptOutcome memo = state.run(request);
        final ScriptOutcome fresh = state.fresh(request);
        masks(memo, configuration, what);
        assertThat(CellProbe.settled(state.cells, path) != null).as("an overlay settles nothing: %s", what)
                .isEqualTo(before);
        if (!isLimit(memo) && !isLimit(fresh)) {
            assertThat(describe(memo)).as("overlaid memoised equals fresh: %s", what).isEqualTo(describe(fresh));
        }
        reached.add(Reached.OVERLAID);
    }

    /**
     * Checks the views of a state's secret data keys and of its settled cells.
     *
     * @param state the state
     * @param configuration its configuration
     * @param where description for the messages
     */
    private static void masksTheView(@NotNull final LoadFixture state,
                                     @NotNull final MemoConfiguration configuration, @NotNull final String where) {
        final ConfigurationView view = state.cells.view();
        for (int index = 0; ; index++) {
            final ConfigurationView.Entry entry = view.entry(XiniPath.parse("m.s" + index));
            if (entry == null) {
                break;
            }
            masks(entry.toString(), configuration, where);
        }
        for (final String path : configuration.computedPaths()) {
            final ComputedCell cell = CellProbe.settled(state.cells, XiniPath.parse(path));
            if (cell != null) {
                masks(cell.toString(), configuration, where);
            }
        }
    }

    /**
     * Checks that an outcome, its failure and the failure's diagnostic show no secret value.
     *
     * @param outcome the outcome
     * @param configuration its configuration
     * @param where description for the messages
     */
    private static void masks(@NotNull final ScriptOutcome outcome, @NotNull final MemoConfiguration configuration,
                              @NotNull final String where) {
        masks(outcome.toString(), configuration, where);
        if (outcome instanceof final ScriptOutcome.Trapped trapped) {
            masks(trapped.failure().toString(), configuration, where);
            masks(trapped.failure().message(), configuration, where);
            masks(trapped.failure().diagnostic().message().toPlainString(), configuration, where);
        }
    }

    /**
     * Checks that a text shows no secret value.
     *
     * @param text the text
     * @param configuration the configuration whose secret values are checked
     * @param where description for the messages
     */
    private static void masks(@NotNull final String text, @NotNull final MemoConfiguration configuration,
                              @NotNull final String where) {
        for (final String secret : configuration.secretTexts()) {
            assertThat(text).as("no secret in a view: %s", where).doesNotContain(secret);
        }
    }

    /**
     * Reports whether an outcome ended at a limit of the budget.
     *
     * @param outcome the outcome
     * @return {@code true} for {@code XINI3011} and {@code XINI3012}
     */
    private static boolean isLimit(@NotNull final ScriptOutcome outcome) {
        return outcome instanceof final ScriptOutcome.Trapped trapped
                && Set.of("XINI3011", "XINI3012", "XINI3013", "XINI3014").contains(trapped.failure().code().id());
    }

    /**
     * Describes an outcome for the comparison.
     *
     * @param outcome the outcome
     * @return the value or the code and message, and the flags; only the code of a cycle
     */
    @NotNull
    private static String describe(@NotNull final ScriptOutcome outcome) {
        final String flags = (outcome.isSecret() ? " secret" : "") + (outcome.isVolatile() ? " volatile" : "");
        return switch (outcome) {
            case final ScriptOutcome.Value value -> "value " + value.value().text() + flags;
            case final ScriptOutcome.Nothing _ -> "nothing" + flags;
            case final ScriptOutcome.ReturnedError error -> "error " + error.error().text() + flags;
            case final ScriptOutcome.Trapped trapped ->
                    trapped.failure().code().id() + " " + trapped.failure().message() + flags;
        };
    }

    /**
     * Classifies the outcome of a memoised read.
     *
     * @param outcome the outcome
     * @return what it reached
     * @throws AssertionError for an outcome that no configuration raises
     */
    @NotNull
    private static Reached classify(@NotNull final ScriptOutcome outcome) {
        if (outcome instanceof final ScriptOutcome.Trapped trapped) {
            return switch (trapped.failure().code().id()) {
                case "XINI3002" -> Reached.DIVISION;
                case "XINI3010" -> Reached.CYCLE;
                case "XINI3011", "XINI3012", "XINI3013", "XINI3014" -> Reached.LIMIT;
                case "XINI3020" -> Reached.SECRET_READ;
                case "XINI3007" -> Reached.ABSENT;
                default -> throw new AssertionError("no generated feature raises " + describe(outcome));
            };
        }
        if (!(outcome instanceof ScriptOutcome.Value)) {
            throw new AssertionError("a computed long key gives a value: " + describe(outcome));
        }
        return outcome.isVolatile() ? Reached.VOLATILE : Reached.VALUE;
    }

    /**
     * What the memoised reads of a configuration reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Reached {

        /**
         * A value that is not volatile.
         */
        VALUE(null),

        /**
         * A read answered from a cell.
         */
        HIT(null),

        /**
         * An absent value, {@code XINI3007}, of a key that was removed.
         */
        ABSENT(null),

        /**
         * A read under an overlay.
         */
        OVERLAID(null),

        /**
         * A cell that a derived state kept.
         */
        KEPT(null),

        /**
         * A value trap, {@code XINI3002}.
         */
        DIVISION(MemoConfiguration.Feature.DIVISION),

        /**
         * A limit trap, {@code XINI3011} or {@code XINI3012}.
         */
        LIMIT(MemoConfiguration.Feature.LIMIT),

        /**
         * A dynamic cycle, {@code XINI3010}.
         */
        CYCLE(MemoConfiguration.Feature.CYCLE),

        /**
         * A volatile value.
         */
        VOLATILE(MemoConfiguration.Feature.VOLATILE),

        /**
         * A secret read from a non-secret key, {@code XINI3020}.
         */
        SECRET_READ(MemoConfiguration.Feature.SECRET_READ);

        /**
         * Feature that raises it, or {@code null} for what every configuration reaches.
         */
        @Nullable
        private final MemoConfiguration.Feature raisedBy;

        /**
         * Creates a constant.
         *
         * @param raisedBy feature that raises it, or {@code null}
         */
        Reached(@Nullable final MemoConfiguration.Feature raisedBy) {
            this.raisedBy = raisedBy;
        }

        /**
         * Returns the feature that raises it.
         *
         * @return the feature, or {@code null}
         */
        @Nullable
        MemoConfiguration.Feature raisedBy() {
            return this.raisedBy;
        }
    }
}
