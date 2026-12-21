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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the group {@code prelude}: which meaning a name has that a file shares with the library.
 *
 * <p>The corpora and directory cases have the form of those below {@code script}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreludeConformanceTest {

    /**
     * Kinds of the group.
     */
    private static final Set<String> KINDS =
            Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS, ScriptSnapshots.TYPES);

    /**
     * Start of the secret values in the inputs.
     */
    private static final String MARKER = "HUSH-";

    @TestFactory
    @DisplayName("the corpora match their snapshots")
    @NotNull
    Stream<DynamicNode> corpora() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.corpora(root()));
    }

    @TestFactory
    @DisplayName("the directory cases match their snapshots")
    @NotNull
    Stream<DynamicNode> directories() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.directories(root()));
    }

    @Test
    @DisplayName("the groups hold their corpora and their directory cases and skip none")
    void layout() {
        assertThat(ScriptGroups.layout(root().resolve("names"), 67, 22, KINDS)).isEmpty();
        assertThat(ScriptGroups.layout(root().resolve("units"), 2, 2, KINDS)).isEmpty();
        assertThat(SkippedCases.below(root())).isEmpty();
    }

    @Test
    @DisplayName("secret values are in the inputs and in no expectation")
    void secretsStayMasked() {
        final ScriptGroups.MarkerScan scan = ScriptGroups.scanMarker(root(), MARKER);

        assertThat(scan.sources()).hasSize(2);
        assertThat(scan.leaks()).isEmpty();
    }

    /**
     * Returns the directory of the group.
     *
     * @return the resolved directory
     */
    @NotNull
    private static Path root() {
        return ConformanceLayout.resolved().resolve("prelude");
    }
}
