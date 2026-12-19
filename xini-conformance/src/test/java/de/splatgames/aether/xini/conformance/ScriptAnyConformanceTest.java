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

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script group {@code script/any}, the methods that every value has since version 1.1.
 *
 * <p>The snapshots of the group run in {@link ScriptHarnessConformanceTest}. This runner checks the layout of the group
 * and that it skips no case.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptAnyConformanceTest {

    /**
     * Kinds of the group.
     */
    private static final Set<String> KINDS = Set.of(ExecutionSnapshots.RESULTS, ExecutionSnapshots.COUNTS,
            ScriptSnapshots.DIAGNOSTICS);

    @Test
    @DisplayName("the group holds its corpora and its directory cases")
    void layout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("any"), 15, 13, KINDS)).isEmpty();
    }

    @Test
    @DisplayName("the group has no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("any"))).isEmpty();
    }
}
