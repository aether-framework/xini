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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies result invariants, refusal summaries, and centralized log coalescing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PlanResultTest {

    @Test
    @DisplayName("planned and reverted results update both log representations")
    void appliesCoalescingActions() {
        final PendingChange change = change("key", 2);
        final PlanResult planned = PlanResult.planned(change, List.of());
        final PlanResult reverted = PlanResult.withoutChange(PlanResult.Outcome.REVERTED, change.path(),
                XiniWritability.WRITABLE, List.of());
        final ChangeLog with = planned.applyTo(ChangeLog.empty());
        final ChangeLog.Builder builder = with.toBuilder();

        assertAll(
                () -> assertThat(planned.outcome()).isEqualTo(PlanResult.Outcome.PLANNED),
                () -> assertThat(planned.change()).isSameAs(change),
                () -> assertThat(planned.path()).isEqualTo(change.path()),
                () -> assertThat(planned.isRefused()).isFalse(),
                () -> assertThat(with.find(change.path())).isSameAs(change),
                () -> assertThat(reverted.applyTo(with).size()).isZero(),
                () -> assertThat(reverted.applyTo(builder)).isSameAs(builder),
                () -> assertThat(builder.build().size()).isZero());
    }

    @Test
    @DisplayName("non-changing outcomes preserve log identity")
    void leavesLogUnchangedForNonChangingOutcomes() {
        final ChangeLog log = ChangeLog.empty().with(change("existing", 1));
        for (final PlanResult.Outcome outcome : List.of(PlanResult.Outcome.UNCHANGED,
                PlanResult.Outcome.VOLATILE)) {
            final XiniWritability verdict = outcome == PlanResult.Outcome.VOLATILE
                    ? XiniWritability.VOLATILE_ONLY : XiniWritability.WRITABLE;
            final PlanResult result = PlanResult.withoutChange(outcome, XiniPath.of("key"), verdict, List.of());
            assertThat(result.applyTo(log)).as(outcome.name()).isSameAs(log);
        }
    }

    @Test
    @DisplayName("refusal summaries name only code and path")
    void describesRefusalWithoutDiagnosticArguments() {
        final XiniPath path = XiniPath.of("password");
        final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.READ_ONLY,
                        XiniWriteCodes.READ_ONLY.message(Arg.code("path", "password")))
                .build();
        final PlanResult result = PlanResult.withoutChange(PlanResult.Outcome.REFUSED, path,
                XiniWritability.READ_ONLY, List.of(diagnostic));

        assertAll(
                () -> assertThat(result.isRefused()).isTrue(),
                () -> assertThat(result.diagnostics()).containsExactly(diagnostic),
                () -> assertThat(result).hasToString("PlanResult[REFUSED XINI4000 password]"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PlanResult(
                        PlanResult.Outcome.PLANNED, null, path, XiniWritability.WRITABLE, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PlanResult(
                        PlanResult.Outcome.PLANNED, change("other", 1), path,
                        XiniWritability.WRITABLE, List.of())));
    }

    /**
     * Creates one scalar insertion change.
     *
     * @param name one-segment path
     * @param value integer value
     * @return pending insertion
     */
    @NotNull
    private static PendingChange change(@NotNull final String name, final int value) {
        final XiniPath path = XiniPath.of(name);
        final InsertionPoint point = InsertionPoint.of(ResourceId.parse("mem:/app.xini"), XiniPath.root(),
                InsertionPoint.Kind.START_OF_BODY, null, 0, false, null, 0, "\n");
        return new PendingChange(XiniWriteRequest.Kind.INSERT, path, XiniValue.of(value),
                List.of(WriteTarget.insertion(point)), name + " = " + value, null, List.of(), false);
    }
}
