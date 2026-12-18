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

package de.splatgames.aether.xini.model.header;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the complete request-and-grant script-mode lattice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EffectiveScriptModeTest {

    @Test
    @DisplayName("all reachable request and grant rows derive literal modes and reasons")
    void derivesCompleteLattice() {
        assertMode(ScriptMode.DENY, false, ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_SILENT, false, false, false);
        assertMode(ScriptMode.DENY, false, ScriptMode.TEXT, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_SILENT, false, false, false);
        assertMode(ScriptMode.DENY, false, ScriptMode.ALLOW, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_SILENT, false, false, false);
        assertMode(ScriptMode.DENY, true, ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY, false, false, false);
        assertMode(ScriptMode.DENY, true, ScriptMode.TEXT, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY, false, false, false);
        assertMode(ScriptMode.DENY, true, ScriptMode.ALLOW, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY, false, false, false);
        assertMode(ScriptMode.TEXT, true, ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HOST_GRANTS_DENY, true, false, false);
        assertMode(ScriptMode.TEXT, true, ScriptMode.TEXT, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_TEXT, false, false, true);
        assertMode(ScriptMode.TEXT, true, ScriptMode.ALLOW, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_TEXT, false, false, true);
        assertMode(ScriptMode.ALLOW, true, ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HOST_GRANTS_DENY, true, false, false);
        assertMode(ScriptMode.ALLOW, true, ScriptMode.TEXT, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HOST_GRANTS_TEXT, true, false, true);
        assertMode(ScriptMode.ALLOW, true, ScriptMode.ALLOW, ScriptMode.ALLOW,
                EffectiveScriptMode.Reason.ALLOWED, false, true, true);
    }

    @Test
    @DisplayName("contradictory silent requests and nulls are rejected")
    void rejectsContradictoryAndNullInputs() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EffectiveScriptMode.of(ScriptMode.TEXT, false, ScriptMode.ALLOW))
                        .withMessage("a silent header requests deny"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EffectiveScriptMode.of(null, false, ScriptMode.DENY))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EffectiveScriptMode.of(ScriptMode.DENY, false, null))
                        .withMessage("grant"));
    }

    @Test
    @DisplayName("effective modes have structural equality, spread hashes and bounded strings")
    void valueSemantics() {
        final EffectiveScriptMode reduced = EffectiveScriptMode.of(
                ScriptMode.ALLOW, true, ScriptMode.TEXT);
        final EffectiveScriptMode equal = EffectiveScriptMode.of(
                ScriptMode.ALLOW, true, ScriptMode.TEXT);
        final EffectiveScriptMode silent = EffectiveScriptMode.of(
                ScriptMode.DENY, false, ScriptMode.ALLOW);
        final Set<Integer> hashes = new HashSet<>();
        for (final ScriptMode grant : ScriptMode.values()) {
            hashes.add(EffectiveScriptMode.of(ScriptMode.DENY, false, grant).hashCode());
            hashes.add(EffectiveScriptMode.of(ScriptMode.DENY, true, grant).hashCode());
            hashes.add(EffectiveScriptMode.of(ScriptMode.TEXT, true, grant).hashCode());
            hashes.add(EffectiveScriptMode.of(ScriptMode.ALLOW, true, grant).hashCode());
        }

        assertAll(
                () -> assertThat(reduced).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(reduced).hasToString(
                        "EffectiveScriptMode[request=allow, grant=text, effective=text, HOST_GRANTS_TEXT]"),
                () -> assertThat(silent).hasToString(
                        "EffectiveScriptMode[request=none, grant=allow, effective=deny, HEADER_SILENT]"),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(10));
    }

    /**
     * Compares every derived fact of one literal lattice row.
     *
     * @param request file request
     * @param requested explicit-request flag
     * @param grant host grant
     * @param effective expected effective mode
     * @param reason expected reason
     * @param below expected reduction flag
     * @param runs expected execution flag
     * @param retains expected source-retention flag
     */
    private static void assertMode(@NotNull final ScriptMode request, final boolean requested,
                                   @NotNull final ScriptMode grant, @NotNull final ScriptMode effective,
                                   @NotNull final EffectiveScriptMode.Reason reason, final boolean below,
                                   final boolean runs, final boolean retains) {
        final EffectiveScriptMode actual = EffectiveScriptMode.of(request, requested, grant);
        assertAll(
                () -> assertThat(actual.request()).isEqualTo(request),
                () -> assertThat(actual.isRequested()).isEqualTo(requested),
                () -> assertThat(actual.grant()).isEqualTo(grant),
                () -> assertThat(actual.effective()).isEqualTo(effective),
                () -> assertThat(actual.reason()).isEqualTo(reason),
                () -> assertThat(actual.isBelowRequest()).isEqualTo(below),
                () -> assertThat(actual.runsScripts()).isEqualTo(runs),
                () -> assertThat(actual.retainsScriptText()).isEqualTo(retains));
    }
}
