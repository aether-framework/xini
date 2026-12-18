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
import de.splatgames.aether.xini.internal.state.CommitChecks;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the search on generated rules, in which a key can have an unsaved and a volatile change at once.
 *
 * <p>A budget bounds the number of applied changes and each check bounds a sum of weights. Some weights are negative,
 * so that a change can also repair a check, and a check can end without a verdict.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ReplaySearchTest {

    /**
     * Number of generated cases.
     */
    private static final int SEEDS = 3_000;

    /**
     * Number of checks of each case.
     */
    private static final int CHECKS = 3;

    /**
     * The result is an accepted attempt or the files alone, and every change is in it or reported.
     */
    @Test
    @DisplayName("the result is an accepted attempt, and every change is in it or reported")
    void resultIsAnAcceptedAttempt() {
        final PublishedState onto = ((LiveConfig) Xini.parse("#xini 1\na = 1\n")).state();
        int budget = 0;
        int both = 0;
        int kept = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            final Rules rules = new Rules(new Random(seed), onto);

            final LiveReplay.Result result = new ReplaySearch(rules::attempt, rules.changes, onto).run();

            final Set<ReplaySearch.Change> applied = rules.accepted.get(result.layer());
            assertThat(applied).as("seed %s: the published attempt was accepted", seed).isNotNull();
            assertThat(rules.attempts).as("seed %s: attempts", seed).isLessThanOrEqualTo(2 + 64);
            for (final ReplaySearch.Change change : rules.changes) {
                final List<LiveReplay.Drop> drops = result.drops().stream()
                        .filter(drop -> drop.path().equals(change.path())).toList();
                assertThat(applied.contains(change) || !drops.isEmpty())
                        .as("seed %s: %s is kept or reported", seed, change).isTrue();
                assertThat(applied.contains(change) && drops.stream().anyMatch(LiveReplay.Drop::byCheck))
                        .as("seed %s: %s is kept although a check dropped it", seed, change).isFalse();
                both += change.persistent()
                        && rules.changes.contains(new ReplaySearch.Change(change.path(), false)) ? 1 : 0;
            }
            budget += (int) result.drops().stream().filter(drop -> !drop.byCheck()).count();
            kept += applied.size();
        }
        assertThat(budget).as("changes the budget dropped").isGreaterThan(1_000);
        assertThat(both).as("keys with both changes").isGreaterThan(1_000);
        assertThat(kept).as("kept changes").isGreaterThan(5_000);
    }

    /**
     * Generated changes with the rules that accept them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Rules {

        /**
         * The choices.
         */
        @NotNull
        private final Random random;

        /**
         * State without changes.
         */
        @NotNull
        private final PublishedState onto;

        /**
         * The changes.
         */
        @NotNull
        private final List<ReplaySearch.Change> changes = new ArrayList<>();

        /**
         * Weight of every change for each check.
         */
        @NotNull
        private final Map<ReplaySearch.Change, int[]> weights = new LinkedHashMap<>();

        /**
         * Accepted attempts with the changes they applied.
         */
        @NotNull
        private final Map<LiveLayer, Set<ReplaySearch.Change>> accepted = new IdentityHashMap<>();

        /**
         * Greatest number of applied changes.
         */
        private final int budget;

        /**
         * Whether the failed checks name the changes they read.
         */
        private final boolean reports;

        /**
         * Number of attempts.
         */
        private int attempts;

        /**
         * Generates one case.
         *
         * @param random the choices
         * @param onto state without changes
         */
        Rules(@NotNull final Random random, @NotNull final PublishedState onto) {
            this.random = random;
            this.onto = onto;
            this.budget = 2 + random.nextInt(12);
            this.reports = random.nextInt(4) == 0;
            final int keys = 1 + random.nextInt(9);
            for (int key = 0; key < keys; key++) {
                final int kinds = 1 + random.nextInt(3);
                for (final boolean persistent : new boolean[] {true, false}) {
                    if ((kinds & (persistent ? 1 : 2)) != 0) {
                        final var change = new ReplaySearch.Change(XiniPath.parse("k" + key), persistent);
                        this.changes.add(change);
                        this.weights.put(change, random.ints(CHECKS, -4, 8).toArray());
                    }
                }
            }
            this.accepted.put(LiveLayer.empty(), Set.of());
        }

        /**
         * Applies the changes that are not left out and judges them.
         *
         * @param without changes to leave out
         * @return the attempt
         */
        @NotNull
        ReplaySearch.Attempt attempt(@NotNull final Map<ReplaySearch.Change, LiveReplay.Drop> without) {
            this.attempts++;
            final Map<ReplaySearch.Change, LiveReplay.Drop> refused = new LinkedHashMap<>();
            final Set<ReplaySearch.Change> applied = new HashSet<>();
            final int[] sums = new int[CHECKS];
            LiveLayer layer = LiveLayer.empty();
            for (final ReplaySearch.Change change : this.changes) {
                if (without.containsKey(change)) {
                    continue;
                }
                if (applied.size() == this.budget) {
                    refused.put(change, new LiveReplay.Drop(change.path(), "budget", false));
                    continue;
                }
                applied.add(change);
                layer = layer.withOverlay(change.path(), new LiveLayer.Overlay(null, change.persistent()));
                for (int check = 0; check < CHECKS; check++) {
                    sums[check] += this.weights.get(change)[check];
                }
            }
            final List<XiniPath> failed = new ArrayList<>();
            final boolean lost = !applied.isEmpty() && this.random.nextInt(20) == 0;
            for (int check = 0; check < CHECKS; check++) {
                if (!applied.isEmpty() && sums[check] > 6 || lost && check == 0) {
                    failed.add(XiniPath.parse("check" + check));
                }
            }
            if (failed.isEmpty()) {
                this.accepted.put(layer, applied);
                return new ReplaySearch.Attempt(layer, refused,
                        new CommitChecks.Verdict(this.onto, null, List.of(), Set.of(), false));
            }
            final Set<XiniPath> reads = this.reports ? Set.of(layer.paths().getLast()) : Set.of();
            return new ReplaySearch.Attempt(layer, refused,
                    new CommitChecks.Verdict(null, null, failed, reads, lost));
        }
    }
}
