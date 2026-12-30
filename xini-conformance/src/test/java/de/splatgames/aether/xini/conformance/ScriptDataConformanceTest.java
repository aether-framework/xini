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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script groups {@code script/data}, {@code script/expressions} and {@code script/match}.
 *
 * <p>The snapshots of the groups run in {@link ScriptHarnessConformanceTest}; their expectations are read against the
 * data types, expressions and patterns of the script language. This runner checks the layout of each group, that
 * none of them skips a case, and that a match the exhaustiveness corpus accepts without a diagnostic also runs: an
 * empty listing alone would hold for a check that never looked at the match.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptDataConformanceTest {

    /**
     * Kinds of the three groups.
     */
    private static final Set<String> KINDS = Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS);

    @Test
    @DisplayName("the data group holds its corpora")
    void dataLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("data"), 20, 0, KINDS)).isEmpty();
    }

    @Test
    @DisplayName("the expression group holds its corpora")
    void expressionsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("expressions"), 15, 0, KINDS)).isEmpty();
    }

    @Test
    @DisplayName("the match group holds its corpora and its witness case")
    void matchLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("match"), 20, 1, KINDS)).isEmpty();
    }

    @Test
    @DisplayName("the data, expression and match groups have no skipped case")
    void noSkippedCase() {
        for (final String group : List.of("data", "expressions", "match")) {
            assertThat(SkippedCases.below(ScriptGroups.root().resolve(group))).as(group).isEmpty();
        }
    }

    @Test
    @DisplayName("every match the exhaustiveness corpus accepts without a diagnostic runs to a value")
    void cleanMatchesRun() {
        final List<SkippedCases.Skipped> clean = SkippedCases.every(ScriptGroups.root().resolve("match")).stream()
                .filter(one -> one.file().equals("exhaustiveness.diagnostics.corpus"))
                .filter(one -> one.expected().isEmpty())
                .toList();

        assertThat(clean).extracting(SkippedCases.Skipped::name)
                .containsExactly("enum-exhaustive", "u8-ranges-exhaustive", "bool-pairs-exhaustive",
                        "value-with-catch-all", "value-catch-all-silenced");
        for (final SkippedCases.Skipped one : clean) {
            assertThat(ExecutionSnapshots.single(ExecutionSnapshots.RESULTS, one.input() + "\n"))
                    .as(one.name()).startsWith("a.v = ").doesNotContain(" ! ");
        }
    }
}
