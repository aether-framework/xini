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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Tests how a run without an answer becomes outcomes, one per target.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutcomeMappingTest {

    /**
     * A request with two targets and small limits.
     */
    private static final ExecutionRequest REQUEST = ExecutionRequest.evaluate(List.of(XiniPath.parse("s.a"),
            XiniPath.parse("s.b"))).withLimits(ScriptLimits.defaults().withMaxSteps(77L));

    /**
     * Each budget becomes the runtime's limit code.
     */
    @Test
    void budgetsBecomeRuntimeCodes() {
        assertThat(codes(new IsolationResult.BudgetExceeded<>(BudgetKind.STEPS, DiagnosticList.empty())))
                .containsExactly("XINI3011", "XINI3011");
        assertThat(codes(new IsolationResult.BudgetExceeded<>(BudgetKind.CALL_DEPTH, DiagnosticList.empty())))
                .containsExactly("XINI3012", "XINI3012");
        assertThat(codes(new IsolationResult.BudgetExceeded<>(BudgetKind.ALLOCATION, DiagnosticList.empty())))
                .containsExactly("XINI3013", "XINI3013");
        assertThat(first(new IsolationResult.BudgetExceeded<>(BudgetKind.STEPS, DiagnosticList.empty()))
                .failure().diagnostic().message().toPlainString()).contains("77");
    }

    /**
     * A cancelled run answers the runtime's cancellation.
     */
    @Test
    void cancelledIsCancelled() {
        assertThat(codes(new IsolationResult.Cancelled<>())).containsExactly("XINI3016", "XINI3016");
    }

    /**
     * A hard limit is {@code XINI6005} and names the limit.
     */
    @Test
    void hardLimitNamesTheLimit() {
        final ScriptOutcome.Trapped heap = first(new IsolationResult.LimitExceeded<>(HardLimit.HEAP, "x"));

        assertThat(heap.failure().code().id()).isEqualTo("XINI6005");
        assertThat(heap.failure().diagnostic().message().toPlainString()).contains("heap");
        assertThat(OutcomeMapping.label(HardLimit.WALL_TIME)).isEqualTo("wall-clock time");
        assertThat(OutcomeMapping.label(HardLimit.METASPACE)).isEqualTo("metaspace");
        assertThat(OutcomeMapping.label(HardLimit.FRAME_SIZE)).isEqualTo("message size");
        assertThat(OutcomeMapping.label(HardLimit.SOURCE_SIZE)).isEqualTo("source size");
    }

    /**
     * A worker that never ran is {@code XINI6003}; one that ended is {@code XINI6004}.
     *
     * @param failure the failure
     */
    @ParameterizedTest
    @EnumSource(WorkerFailure.class)
    void workerFailures(@NotNull final WorkerFailure failure) {
        final boolean never = switch (failure) {
            case LAUNCH_FAILED, CLASS_NOT_FOUND, START_TIMEOUT, TASK_LOAD_FAILED -> true;
            default -> false;
        };

        assertThat(codes(new IsolationResult.WorkerFailed<>(failure, "detail", "secret tail")))
                .containsOnly(never ? "XINI6003" : "XINI6004");
        assertThat(first(new IsolationResult.WorkerFailed<>(failure, "detail", "secret tail")).failure()
                .diagnostic().toString()).doesNotContain("secret tail");
    }

    /**
     * A failed guest is {@code XINI6006}; the worker's code is named by the host's own summary, its text never.
     */
    @Test
    void guestFailureKeepsOnlyOwnText() {
        final Diagnostic own = Diagnostic.builder(XiniIsolationCodes.ANSWER_REJECTED,
                XiniIsolationCodes.ANSWER_REJECTED.message()).note("setting 'syntax.maxNesting'").build();
        final ScriptOutcome.Trapped trapped = first(new IsolationResult.GuestFailure<>(DiagnosticList.of(
                List.of(own))));

        assertThat(trapped.failure().code().id()).isEqualTo("XINI6006");
        assertThat(trapped.failure().diagnostic().notes()).extracting(note -> note.message().toPlainString())
                .anySatisfy(text -> assertThat(text).contains("XINI6006")
                        .contains(XiniIsolationCodes.ANSWER_REJECTED.spec().summary()).doesNotContain("syntax"));
    }

    /**
     * A guest diagnostic with a foreign code or a code that spells a message is reported without any of its text.
     */
    @Test
    void guestForeignTextNeverAppears() {
        final Diagnostic foreign = Diagnostic.builder(Severity.ERROR, Message.text("hunter2 leaked"))
                .note("hunter2 again").build();
        final ScriptOutcome.Trapped trapped = first(new IsolationResult.GuestFailure<>(DiagnosticList.of(
                List.of(foreign))));

        assertThat(trapped.failure().code().id()).isEqualTo("XINI6006");
        assertThat(trapped.failure().diagnostic().toString()).doesNotContain("hunter2");
        assertThat(trapped.failure().diagnostic().notes()).extracting(note -> note.message().toPlainString())
                .noneSatisfy(text -> assertThat(text).contains("hunter2"));
    }

    /**
     * A worker that cannot apply a file's mode is reported as {@code XINI6008}.
     */
    @Test
    void guestModesMismatchIsReportedAsSuch() {
        final Diagnostic modes = Diagnostic.builder(XiniIsolationCodes.MODES_NOT_APPLICABLE,
                XiniIsolationCodes.MODES_NOT_APPLICABLE.message()).note("hunter2").build();
        final ScriptOutcome.Trapped trapped = first(new IsolationResult.GuestFailure<>(DiagnosticList.of(
                List.of(modes))));

        assertThat(trapped.failure().code().id()).isEqualTo("XINI6008");
        assertThat(trapped.failure().diagnostic().notes()).isEmpty();
    }

    /**
     * A completed run has an answer and is refused.
     */
    @Test
    void completedIsRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> OutcomeMapping.unanswered(
                new IsolationResult.Completed<>("x", DiagnosticList.empty()), REQUEST));
    }

    /**
     * Maps a result and returns the codes of the outcomes.
     *
     * @param result the result
     * @return the codes, one per target
     */
    @NotNull
    private static List<String> codes(@NotNull final IsolationResult<?> result) {
        return OutcomeMapping.unanswered(result, REQUEST).stream()
                .map(outcome -> ((ScriptOutcome.Trapped) outcome).failure().code().id())
                .toList();
    }

    /**
     * Maps a result and returns the first outcome.
     *
     * @param result the result
     * @return the first outcome
     */
    @NotNull
    private static ScriptOutcome.Trapped first(@NotNull final IsolationResult<?> result) {
        return (ScriptOutcome.Trapped) OutcomeMapping.unanswered(result, REQUEST).getFirst();
    }
}
