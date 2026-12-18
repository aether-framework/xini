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
 * Checks the layout of the host and override groups and keeps the secret marker out of their expectations.
 *
 * <p>The directory cases of {@code script/host} and {@code script/overrides} run with every script group. The host
 * group covers {@code extern fn} declarations against the functions a host grants, the values a host function passes
 * back, failing and erring host functions, volatile host results, and the clock, random and environment
 * capabilities. The override group covers which script forms may override which, that checks only accumulate, and
 * that a secret stays secret across an override.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptHostConformanceTest {

    /**
     * Kinds the groups may use.
     */
    private static final Set<String> KINDS = Set.of(ScriptSnapshots.DIAGNOSTICS, ExecutionSnapshots.RESULTS);

    /**
     * Requires the host group to hold its directory cases.
     */
    @Test
    @DisplayName("the host group holds its directory cases")
    void hostLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("host"), 0, 11, KINDS)).isEmpty();
    }

    /**
     * Requires the override group to hold its directory cases.
     */
    @Test
    @DisplayName("the override group holds its directory cases")
    void overridesLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("overrides"), 0, 11, KINDS)).isEmpty();
    }

    /**
     * Keeps the marker out of every expectation, and requires both groups to carry it in a source.
     */
    @Test
    @DisplayName("no expectation of the host and override groups shows the secret marker their sources hold")
    void secretsStayMasked() {
        for (final String group : new String[] {"host", "overrides"}) {
            final ScriptGroups.MarkerScan scan = ScriptGroups.scanMarker(ScriptGroups.root().resolve(group),
                    AuditLeaks.MARKER);
            assertThat(scan.leaks()).as(group).isEmpty();
            assertThat(scan.sources()).as(group).isNotEmpty();
        }
    }
}
