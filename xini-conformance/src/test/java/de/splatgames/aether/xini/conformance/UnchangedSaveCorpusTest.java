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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every input of the conformance corpus saves unchanged byte for byte.
 *
 * <p>The inputs are those of {@link CorpusInputs}: every configuration file with its case or directory neighbours,
 * and every input of a {@code .corpus} file alone. An unchanged save that would write other bytes fails; a load that
 * does not complete and a root the store refuses to write are counted against committed bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnchangedSaveCorpusTest {

    /**
     * Committed lower bound of {@code .ini} and {@code .xini} files, so an empty or moved root cannot pass.
     */
    private static final int MINIMUM_FILES = 1_015;

    /**
     * Committed lower bound of corpus inputs.
     */
    private static final int MINIMUM_CORPUS_INPUTS = 1_234;

    /**
     * Committed upper bound of loads that do not complete, measured on the current corpus.
     */
    private static final int MAXIMUM_NOT_LOADED = 11;

    /**
     * Committed upper bound of roots the store refuses to write, measured on the current corpus.
     */
    private static final int MAXIMUM_NOT_WRITABLE = 0;

    @Test
    @DisplayName("every corpus file and corpus input saves unchanged, and refusals stay within committed bounds")
    void everyInputSavesUnchanged() {
        final Path root = ConformanceLayout.resolved();
        final Tally tally = new Tally();
        for (final CorpusInputs.Input input : CorpusInputs.every(root)) {
            if (input.fromCorpus()) {
                tally.corpusInputs++;
            } else {
                tally.files++;
            }
            classify(input, tally);
        }
        assertThat(tally.different).as("inputs whose unchanged save differs (%d files, %d corpus inputs, "
                        + "%d not loaded, %d not writable)", tally.files, tally.corpusInputs, tally.notLoaded,
                tally.notWritable).isEmpty();
        assertThat(tally.files).isGreaterThanOrEqualTo(MINIMUM_FILES);
        assertThat(tally.corpusInputs).isGreaterThanOrEqualTo(MINIMUM_CORPUS_INPUTS);
        assertThat(tally.notLoaded).as("loads that do not complete").isLessThanOrEqualTo(MAXIMUM_NOT_LOADED);
        assertThat(tally.notWritable).as("roots the store refuses").isLessThanOrEqualTo(MAXIMUM_NOT_WRITABLE);
    }

    /**
     * Loads one input and records the outcome of its unchanged save.
     *
     * @param input input with its files and load options
     * @param tally counts to update
     */
    private static void classify(@NotNull final CorpusInputs.Input input, @NotNull final Tally tally) {
        final UnchangedSave.Outcome outcome;
        try {
            outcome = UnchangedSave.classify(UnchangedSave.load(input.files(), input.rootName(), input.configure()),
                    input.root());
        } catch (final RuntimeException | AssertionError failure) {
            tally.different.add(input.label() + " threw " + failure);
            return;
        }
        switch (outcome.kind()) {
            case EQUAL -> {
            }
            case NOT_LOADED -> tally.notLoaded++;
            case NOT_WRITABLE -> tally.notWritable++;
            case DIFFERENT -> tally.different.add(input.label() + (outcome.code() == null ? "" : " " + outcome.code()));
        }
    }

    /**
     * Collects the outcomes of one sweep.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Tally {

        /**
         * Inputs whose save differs or whose load threw, with their reason.
         */
        @NotNull
        private final List<String> different = new ArrayList<>();

        /**
         * Number of input files.
         */
        private int files;

        /**
         * Number of corpus inputs.
         */
        private int corpusInputs;

        /**
         * Number of loads that did not complete.
         */
        private int notLoaded;

        /**
         * Number of roots the store refused to write.
         */
        private int notWritable;
    }
}
