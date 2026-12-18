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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that every execution kind is computed once per registered tier and that two tiers must agree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExecutionTierTest {

    /**
     * File with one computed key whose value is {@code 2}.
     */
    private static final String FILE = "#xini 1\n#scripts allow\n[a]\nx: int = ${ 2 }\n";

    /**
     * Tier whose executor answers {@code 1} after 99 steps for every key, whatever the file says.
     */
    private static final ExecutionTier FAKE = new ExecutionTier("fake", true, input -> new FakeExecutor());

    /**
     * Tier whose executor answers like {@link #FAKE} and whose scripts do not run on the cells of the harness.
     */
    private static final ExecutionTier FAKE_REMOTE = new ExecutionTier("fake-remote", false,
            input -> new FakeExecutor());

    /**
     * The registered tiers are the in-process closure tier and the isolated tier.
     */
    @Test
    @DisplayName("the registered tiers are the closure tier and the isolated tier")
    void registered() {
        assertThat(ExecutionTier.registered()).extracting(ExecutionTier::name)
                .containsExactly("closure", "isolated");
        assertThat(ExecutionTier.registered()).extracting(ExecutionTier::hostCells).containsExactly(true, false);
        assertThatThrownBy(() -> new ExecutionTier("Closure", true, ExecutionTier.CLOSURE.executor()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("tier name 'Closure' is not lower-case");
    }

    /**
     * Equal tiers give the text of the first one.
     */
    @Test
    @DisplayName("two tiers that agree give the text of the first one")
    void agreeingTiers() {
        assertThat(execution(ExecutionSnapshots.RESULTS, FILE, List.of(ExecutionTier.CLOSURE, ExecutionTier.CLOSURE)))
                .isEqualTo("a.x = int 2\n");
        assertThat(execution(ExecutionSnapshots.RESULTS, FILE, List.of(FAKE))).isEqualTo("a.x = int 1\n");
    }

    /**
     * A tier that answers differently fails the case and names both tiers.
     */
    @Test
    @DisplayName("a second tier that answers 1 for every key fails the case naming both tiers")
    void differingTiersFail() {
        for (final String kind : List.of(ExecutionSnapshots.RESULTS, ExecutionSnapshots.COUNTS,
                ExecutionSnapshots.MEMO)) {
            assertThatThrownBy(() -> execution(kind, FILE, List.of(ExecutionTier.CLOSURE, FAKE)))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageStartingWith("tiers closure and fake differ in " + kind);
            assertThatThrownBy(() -> execution(kind, FILE, List.of(ExecutionTier.CLOSURE, FAKE_REMOTE)))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageStartingWith("tiers closure and fake-remote differ in " + kind);
        }
    }

    /**
     * The isolated tier, whose scripts run in a worker, agrees on every kind; the memo text keeps the counters of the
     * closure tier.
     */
    @Test
    @Timeout(120)
    @DisplayName("the isolated tier agrees on every kind and the memo text keeps the closure counters")
    void isolatedTierAgrees() {
        assertThat(execution(ExecutionSnapshots.RESULTS, FILE, ExecutionTier.registered())).isEqualTo("a.x = int 2\n");
        final String memo = "evaluations total=0\nread a.x\na.x = int 2\nevaluations a.x=1\nhits\n"
                + "read a.x\na.x = int 2\nevaluations a.x=1\nhits a.x=1\n";
        assertThat(execution(ExecutionSnapshots.MEMO, FILE, ExecutionTier.registered()))
                .isEqualTo(memo);
    }

    /**
     * An execution kind refuses a load with errors.
     */
    @Test
    @DisplayName("an execution kind on a load with errors fails")
    void errorsFail() {
        assertThatThrownBy(() -> execution(ExecutionSnapshots.RESULTS,
                "#xini 1\n#scripts allow\n[a]\nx: int = ${ \"text\" }\n", ExecutionTier.registered()))
                .isInstanceOf(AssertionError.class)
                .hasMessage("execution kind on a load with errors");
    }

    /**
     * Computes one execution kind of a corpus file over the given tiers.
     *
     * @param kind execution kind
     * @param text file text
     * @param tiers tiers to compare
     * @return the text of the first tier
     */
    @NotNull
    private static String execution(@NotNull final String kind, @NotNull final String text,
                                    @NotNull final List<ExecutionTier> tiers) {
        return ExecutionSnapshots.execution(kind, Map.of(ScriptLoad.CORPUS_FILE,
                text.getBytes(StandardCharsets.UTF_8)), ScriptLoad.CORPUS_FILE, XiniProfile.INI_1,
                ScriptLoad.CORPUS_HOST, tiers);
    }

    /**
     * Executor that answers every target with the value {@code 1} after 99 steps.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeExecutor implements ScriptExecutor {

        /**
         * Answers every target with the value {@code 1} and 99 steps.
         *
         * @param request the request
         * @return one value per target
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            final List<ScriptOutcome> outcomes = new ArrayList<>();
            for (int index = 0; index < request.targets().size(); index++) {
                outcomes.add(ScriptOutcome.value(XiniValue.of(1), ScriptStats.of(99L, 1, 99L, 0L, Duration.ZERO)));
            }
            return ExecutionResponse.of(outcomes);
        }

        /**
         * Holds nothing to release.
         */
        @Override
        public void close() {
        }
    }
}
