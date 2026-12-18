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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.io.FaultyFileStore;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the save invariants over deterministic generated inputs and every committed fuzz seed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SavePropertyTest {

    /**
     * Deterministic generator seed.
     */
    private static final long RANDOM_SEED = 0x5A7E_5EEDL;

    /**
     * Committed corpus resource prefix.
     */
    @NotNull
    private static final String SEED_PREFIX = "/de/splatgames/aether/xini/store/"
            + "SavePropertyFuzzTestInputs/savePreservesTheContract/";

    /**
     * Required committed seed names.
     */
    @NotNull
    private static final List<String> SEEDS = List.of("ini-basic", "xini-sections", "no-final-newline",
            "mixed-endings", "generated-1", "generated-2", "generated-3", "generated-4");

    @Test
    @DisplayName("three hundred bounded generated inputs preserve the save contract")
    void checksGeneratedInputs() {
        final Random random = new Random(RANDOM_SEED);
        for (int index = 0; index < 300; index++) {
            final byte[] input = new byte[random.nextInt(SaveCorpus.MAX_INPUT + 1)];
            random.nextBytes(input);
            check(input);
        }
    }

    @Test
    @DisplayName("every committed fuzz seed preserves the save contract")
    void checksCommittedSeeds() throws IOException {
        for (final String seed : SEEDS) {
            try (InputStream input = Objects.requireNonNull(
                    SavePropertyTest.class.getResourceAsStream(SEED_PREFIX + seed), seed)) {
                check(input.readNBytes(SaveCorpus.MAX_INPUT));
            }
        }
    }

    @Test
    @DisplayName("the corpus reaches multiple sections and mixed line endings")
    void corpusReachesSectionsAndMixedEndings() {
        final SaveCorpus.Sample sample = SaveCorpus.from(new byte[] {
                0, 0, 3, 0, 0, 1, 2, 1, 0, 1, 2, 0, 1, 2, 0, 1
        });
        final String text = new String(sample.bytes(), java.nio.charset.StandardCharsets.UTF_8);

        assertThat(text).contains("[s]", "[section1]").containsAnyOf("\r\n", "\r");
    }

    /**
     * Applies independent text, model, conflict and reversibility oracles to one generator input.
     *
     * @param input bounded generator input
     */
    static void check(@NotNull final byte[] input) {
        final SaveCorpus.Sample sample = SaveCorpus.from(Arrays.copyOf(input,
                Math.min(input.length, SaveCorpus.MAX_INPUT)));
        final SaveCorpus.State state = SaveCorpus.load(sample.bytes());
        final ResolvedEntry originalEntry = state.evaluator().get(XiniModelQueries.SNAPSHOT, state.load())
                .find(sample.path());
        final XiniValue original = Objects.requireNonNull(originalEntry, "generated path").value();
        final FaultyFileStore observed = new FaultyFileStore(state.store());
        final XiniStore observedStore = XiniStore.builder().fileStore(observed).paths(state::path).build();
        final SavePlan empty = observedStore.plan(state.evaluator(), state.load(), ChangeLog.empty());
        final SaveResult emptyResult = observedStore.save(empty, XiniSaveOptions.defaults());
        assertThat(empty.isEmpty()).isTrue();
        assertThat(emptyResult.changed()).isFalse();
        assertThat(observed.operations()).isEmpty();

        final PlanResult operation = state.planner().planSet(sample.path(), sample.replacement(), ChangeLog.empty());
        assertThat(operation.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
        final ChangeLog log = operation.applyTo(ChangeLog.empty());
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(), log);
        assertThat(plan.hasErrors()).isFalse();
        final SavePlan.FilePlan file = plan.root();
        final String independentlyEdited = apply(file.before().text().asString(), file.edits());
        assertThat(independentlyEdited).isEqualTo(file.after().text().asString());
        assertThat(file.after().charset()).isEqualTo(file.before().charset());
        assertThat(file.after().mark()).containsExactly(file.before().mark());

        final SaveResult saved = state.xiniStore().save(plan, XiniSaveOptions.defaults());
        assertThat(saved.isSuccess()).isTrue();
        final Path path = state.path(file.resource());
        final byte[] savedBytes = state.store().bytes(path);
        assertThat(savedBytes).containsExactly(file.bytes());

        final SaveCorpus.State reverse = SaveCorpus.load(savedBytes);
        final PlanResult reverseOperation = reverse.planner().planSet(sample.path(), original, ChangeLog.empty());
        assertThat(reverseOperation.outcome()).isEqualTo(PlanResult.Outcome.PLANNED);
        final SavePlan reversePlan = reverse.xiniStore().plan(reverse.evaluator(), reverse.load(),
                reverseOperation.applyTo(ChangeLog.empty()));
        final SaveResult reversed = reverse.xiniStore().save(reversePlan, XiniSaveOptions.defaults());
        assertThat(reversed.isSuccess()).isTrue();
        assertThat(reverse.store().bytes(reverse.path(reversePlan.root().resource())))
                .containsExactly(sample.bytes());

        final SaveCorpus.State conflictState = SaveCorpus.load(sample.bytes());
        final ChangeLog conflictLog = conflictState.planner().planSet(sample.path(), sample.replacement(),
                ChangeLog.empty()).applyTo(ChangeLog.empty());
        final SavePlan conflictPlan = conflictState.xiniStore().plan(
                conflictState.evaluator(), conflictState.load(), conflictLog);
        final Path conflictPath = conflictState.path(conflictPlan.root().resource());
        final byte[] external = Arrays.copyOf(sample.bytes(), sample.bytes().length + 1);
        external[external.length - 1] = (byte) '!';
        conflictState.store().put(conflictPath, external);
        final SaveResult conflict = conflictState.xiniStore().save(conflictPlan, XiniSaveOptions.defaults());
        assertThat(conflict.files().getFirst().status()).isEqualTo(SaveResult.Status.CONFLICT);
        assertThat(conflict.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).contains("XINI4031");
        assertThat(conflictState.store().bytes(conflictPath)).containsExactly(external);
    }

    /**
     * Applies public unmasked edits without using store edit helpers.
     *
     * @param oldText loaded text
     * @param edits public edits in ascending old-text order
     * @return independently edited text
     */
    @NotNull
    private static String apply(@NotNull final String oldText, @NotNull final List<SavePlan.Edit> edits) {
        final StringBuilder result = new StringBuilder();
        int cursor = 0;
        for (final SavePlan.Edit edit : edits) {
            assertThat(edit.isMasked()).isFalse();
            result.append(oldText, cursor, edit.offset());
            result.append(edit.replacement());
            cursor = edit.offset() + edit.length();
        }
        result.append(oldText, cursor, oldText.length());
        return result.toString();
    }
}
