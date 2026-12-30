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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Turns a worker run that gave no answer into one trapped outcome per target of the request.
 *
 * <p>A budget the worker ran out of becomes the runtime code of the same limit, so a host sees the failure an
 * in-process run would give; a cancelled run becomes the runtime cancellation. Everything else is a failure of the
 * worker, coded {@code XINI6003} to {@code XINI6006}. The process framework's own code travels as a note, its
 * message never: a framework message may quote a process detail of the host machine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OutcomeMapping {

    /**
     * Not instantiable.
     */
    private OutcomeMapping() {
    }

    /**
     * Tells whether the host's program calls the script of one target secret.
     *
     * @param program the program
     * @param kind what the target names
     * @param target the target
     * @return whether outcomes of the target are secret
     * @since 0.2.0
     */
    public static boolean isSecret(@NotNull final ScriptProgram program, @NotNull final ExecutionRequest.Kind kind,
                                   @NotNull final XiniPath target) {
        if (kind == ExecutionRequest.Kind.CALL) {
            return program.isSecretFunction(target);
        }
        final CompiledScript script = kind == ExecutionRequest.Kind.CHECK
                ? program.check(target) : program.computed(target);
        return script != null && script.isSecret();
    }

    /**
     * Maps a run that did not complete.
     *
     * @param result the run's result, any kind but completed
     * @param request the request the run answered
     * @return one trapped outcome per target, in request order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code result} is completed
     */
    @NotNull
    public static List<ScriptOutcome> unanswered(@NotNull final IsolationResult<?> result,
                                                 @NotNull final ExecutionRequest request) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(request, "request");
        return switch (result) {
            case final IsolationResult.Completed<?> ignored ->
                    throw new IllegalArgumentException("a completed run has an answer");
            case final IsolationResult.GuestFailure<?> guest -> guest(request, guest.diagnostics().all());
            case final IsolationResult.BudgetExceeded<?> budget -> budget(request, budget);
            case final IsolationResult.LimitExceeded<?> limit -> limit(request, limit.limit(),
                    note(limit.toDiagnostics().all().isEmpty() ? null : limit.toDiagnostics().get(0)));
            case final IsolationResult.Cancelled<?> ignored -> perTarget(request,
                    path -> runtime(XiniRuntimeCodes.CANCELLED, Arg.text("path", path.toString())));
            case final IsolationResult.WorkerFailed<?> failed -> worker(request,
                    neverStarted(failed.failure()) ? XiniIsolationCodes.WORKER_NOT_STARTED
                            : XiniIsolationCodes.WORKER_ENDED,
                    note(failed.toDiagnostics().all().isEmpty() ? null : failed.toDiagnostics().get(0)));
        };
    }

    /**
     * Answers every target with one failure of the worker.
     *
     * @param request the request
     * @param code the isolation code, one without arguments
     * @param note a note that names no value, or {@code null}
     * @return one trapped outcome per target
     * @throws NullPointerException if {@code request} or {@code code} is {@code null}
     */
    @NotNull
    public static List<ScriptOutcome> worker(@NotNull final ExecutionRequest request,
                                             @NotNull final XiniIsolationCodes code, @Nullable final String note) {
        Objects.requireNonNull(code, "code");
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message());
        final Diagnostic.Builder noted = note == null ? builder : builder.note(note);
        final ScriptFailure failure = ScriptFailure.of(code, noted.build());
        return perTarget(request, ignored -> failure);
    }

    /**
     * Answers every target with a hard limit the worker exceeded.
     *
     * @param request the request
     * @param limit the limit
     * @param note the framework's code as a note, or {@code null}
     * @return one trapped outcome per target
     */
    @NotNull
    public static List<ScriptOutcome> limit(@NotNull final ExecutionRequest request, @NotNull final HardLimit limit,
                                            @Nullable final String note) {
        final XiniIsolationCodes code = XiniIsolationCodes.WORKER_LIMIT;
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message(Arg.text("limit", label(limit))));
        final Diagnostic.Builder noted = note == null ? builder : builder.note(note);
        final ScriptFailure failure = ScriptFailure.of(code, noted.build());
        return perTarget(request, ignored -> failure);
    }

    /**
     * Names a hard limit the way the process framework's diagnostics do.
     *
     * @param limit the limit
     * @return its display text
     */
    @NotNull
    static String label(@NotNull final HardLimit limit) {
        return switch (limit) {
            case WALL_TIME -> "wall-clock time";
            case HEAP -> "heap";
            case METASPACE -> "metaspace";
            case FRAME_SIZE -> "message size";
            case SOURCE_SIZE -> "source size";
            default -> "process";
        };
    }

    /**
     * Tells whether a worker failure happened before the worker took the task.
     *
     * @param failure the failure
     * @return whether the worker never started the task
     */
    static boolean neverStarted(@NotNull final WorkerFailure failure) {
        return switch (failure) {
            case LAUNCH_FAILED, CLASS_NOT_FOUND, START_TIMEOUT, TASK_LOAD_FAILED -> true;
            default -> false;
        };
    }

    /**
     * Maps a budget the worker ran out of to the runtime code of the same limit.
     *
     * @param request the request, whose limits name the bound
     * @param budget the result
     * @return one trapped outcome per target
     */
    @NotNull
    private static List<ScriptOutcome> budget(@NotNull final ExecutionRequest request,
                                              @NotNull final IsolationResult.BudgetExceeded<?> budget) {
        final ScriptLimits limits = request.limits();
        return perTarget(request, path -> switch (budget.kind()) {
            case STEPS -> runtime(XiniRuntimeCodes.STEP_LIMIT, Arg.text("limit", Long.toString(limits.maxSteps())),
                    Arg.text("path", path.toString()));
            case CALL_DEPTH -> runtime(XiniRuntimeCodes.CALL_DEPTH_LIMIT,
                    Arg.text("limit", Integer.toString(limits.maxCallDepth())));
            case ALLOCATION -> runtime(XiniRuntimeCodes.ALLOCATION_LIMIT,
                    Arg.text("detail", "at most " + limits.maxAllocationUnits() + " units"));
            case OUTPUT -> runtime(XiniRuntimeCodes.OUTPUT_LIMIT,
                    Arg.text("limit", Integer.toString(limits.maxLength())));
            default -> ScriptFailure.of(XiniIsolationCodes.WORKER_LIMIT, Diagnostic.builder(
                    XiniIsolationCodes.WORKER_LIMIT,
                    XiniIsolationCodes.WORKER_LIMIT.message(Arg.text("limit", "script budget"))).build());
        });
    }

    /**
     * Creates a failure with a runtime code.
     *
     * @param code the runtime code
     * @param args its message arguments
     * @return the failure
     */
    @NotNull
    private static ScriptFailure runtime(@NotNull final XiniRuntimeCodes code, @NotNull final Arg... args) {
        return ScriptFailure.of(code, Diagnostic.builder(code, code.message(args)).build());
    }

    /**
     * Answers every target with the failure a function gives for its path.
     *
     * @param request the request
     * @param failure the failure of one target
     * @return one trapped outcome per target, in request order
     * @throws NullPointerException if the request is {@code null}
     */
    @NotNull
    private static List<ScriptOutcome> perTarget(@NotNull final ExecutionRequest request,
                                                 @NotNull final Function<XiniPath, ScriptFailure> failure) {
        Objects.requireNonNull(request, "request");
        final List<ScriptOutcome> outcomes = new ArrayList<>(request.targets().size());
        for (final XiniPath target : request.targets()) {
            outcomes.add(ScriptOutcome.trapped(failure.apply(target), ScriptStats.none()));
        }
        return List.copyOf(outcomes);
    }

    /**
     * Names the code of a framework diagnostic, never its message.
     *
     * @param diagnostic the diagnostic, or {@code null}
     * @return a note naming its code, or {@code null}
     */
    @Nullable
    private static String note(@Nullable final Diagnostic diagnostic) {
        if (diagnostic == null || diagnostic.code() == null) {
            return null;
        }
        return "the process framework reported " + diagnostic.code().id();
    }

    /**
     * Names the first diagnostic of a failed worker run by a code of the host's own table, never by its text.
     *
     * <p>Whatever a worker writes is guest text: its message, its notes and even the string it gives as a code. Only
     * a code that is one of this protocol's declarations is named, with the host's own summary of it; any other
     * diagnostic is reported as an unnamed failure.
     *
     * @param diagnostic the first diagnostic of the failed run
     * @return the host's code for it, or {@code null} if the table does not hold its code
     */
    @Nullable
    private static XiniIsolationCodes known(@NotNull final Diagnostic diagnostic) {
        if (diagnostic.code() == null) {
            return null;
        }
        for (final XiniIsolationCodes code : XiniIsolationCodes.values()) {
            if (code.spec().id().equals(diagnostic.code().id())) {
                return code;
            }
        }
        return null;
    }

    /**
     * Maps a failed worker run to the host's own diagnostic.
     *
     * <p>A worker that says its modes cannot be applied answers with {@link XiniIsolationCodes#MODES_NOT_APPLICABLE};
     * every other failure is a rejected answer, noted with the host's summary of the worker's code when the code is
     * one of this protocol's.
     *
     * @param request the request
     * @param diagnostics the diagnostics of the failed run
     * @return one trapped outcome per target
     */
    @NotNull
    private static List<ScriptOutcome> guest(@NotNull final ExecutionRequest request,
                                             @NotNull final List<Diagnostic> diagnostics) {
        final XiniIsolationCodes code = diagnostics.isEmpty() ? null : known(diagnostics.get(0));
        if (code == XiniIsolationCodes.MODES_NOT_APPLICABLE) {
            return worker(request, code, null);
        }
        return worker(request, XiniIsolationCodes.ANSWER_REJECTED,
                code == null ? "the worker reported a failure"
                        : "the worker reported " + code.spec().id() + ": " + code.spec().summary());
    }
}
