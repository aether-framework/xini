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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.DeadlineExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns everything that ends a script without a result into the failure the host sees.
 *
 * <p>The texts name script constructs, limits and methods of the API, never a class or a message of an exception. The
 * failures are not redacted yet. Every failure carries a key chain that starts with its target, the key, check or
 * function whose evaluation it ended; a trap adds the keys it passed on its way out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Failures {

    /**
     * Prevents construction of the mapping.
     *
     * @throws AssertionError always
     */
    private Failures() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes a trap with the code, message, place, calls and cause it was raised with, and the keys it passed.
     *
     * <p>The key chain of the failure is {@code target} followed by the trap's own chain, at most
     * {@link XiniTrap#MAX_KEY_CHAIN} keys; a longer one loses its innermost keys.
     *
     * @param trap caught trap
     * @param target key, check or function whose evaluation the trap ended
     * @return its failure, whose {@link ScriptFailure#cause()} is the cause of the trap
     */
    @NotNull
    static ScriptFailure trap(@NotNull final XiniTrap trap, @NotNull final XiniPath target) {
        final List<XiniPath> inner = trap.keyChain();
        final List<XiniPath> chain = new ArrayList<>(Math.min(inner.size() + 1, XiniTrap.MAX_KEY_CHAIN));
        chain.add(target);
        chain.addAll(inner.subList(0, Math.min(inner.size(), XiniTrap.MAX_KEY_CHAIN - 1)));
        return described(trap).withKeyChain(chain);
    }

    /**
     * Describes a trap with the code, message, place, calls and cause it was raised with.
     *
     * @param trap caught trap
     * @return its failure, without a key chain
     */
    @NotNull
    private static ScriptFailure described(@NotNull final XiniTrap trap) {
        Diagnostic.Builder builder = Diagnostic.builder(trap.code(), trap.trapMessage());
        final Span location = trap.location();
        if (location != null) {
            builder = builder.primary(location, null);
        }
        if (trap.code() == XiniRuntimeCodes.ALLOCATION_LIMIT) {
            builder = builder.help("the limits are set with `ScriptLimits.withMaxLength` and"
                    + " `ScriptLimits.withMaxAllocationUnits`");
        }
        // the cause of a failed host function is for the host; a secret script drops it when it is redacted
        final ScriptFailure failure = finished(trap.code(), builder, trap.guestStack()).withCause(trap.getCause());
        return trap.getCause() == null ? failure.withCauseType(trap.hostCauseType()) : failure;
    }

    /**
     * Describes calls that nest deeper than a script may.
     *
     * @param target path of the script
     * @param stop caught stop
     * @return its failure
     */
    @NotNull
    static ScriptFailure nesting(@NotNull final XiniPath target, @NotNull final NestingLimitExceeded stop) {
        final Diagnostic.Builder builder = builder(XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED, path(target))
                .note("the active calls of a script may nest " + stop.limit()
                        + " levels deep, counting the nested expressions of their bodies");
        return finished(XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED, builder, stop.guestStack())
                .withKeyChain(List.of(target));
    }

    /**
     * Describes a stop by the evaluator.
     *
     * @param target path of the script
     * @param abort reason of the stop
     * @return its failure
     */
    @NotNull
    static ScriptFailure abort(@NotNull final XiniPath target, @NotNull final EvaluationAbort abort) {
        final XiniRuntimeCodes code;
        final Diagnostic.Builder builder;
        switch (abort) {
            case final StepLimitExceeded steps -> {
                code = XiniRuntimeCodes.STEP_LIMIT;
                builder = builder(code, Arg.number("limit", steps.limit()), path(target))
                        .help("the limit is set with `ScriptLimits.withMaxSteps`");
            }
            case final CallDepthExceeded depth when depth.nativeStack() -> {
                code = XiniRuntimeCodes.NATIVE_STACK_EXHAUSTED;
                builder = builder(code, path(target)).note("the stack of the evaluating thread is used up");
            }
            case final CallDepthExceeded depth -> {
                code = XiniRuntimeCodes.CALL_DEPTH_LIMIT;
                builder = builder(code, Arg.number("limit", depth.limit()))
                        .help("the limit is set with `ScriptLimits.withMaxCallDepth`");
            }
            case final AllocationLimitExceeded units -> {
                code = XiniRuntimeCodes.ALLOCATION_LIMIT;
                builder = builder(code, Arg.text("detail", "a request for " + units.requested()
                        + " units exceeds what is left of the limit of " + units.limit() + " units"))
                        .help("the limit is set with `ScriptLimits.withMaxAllocationUnits`");
            }
            case final OutputLimitExceeded output -> {
                code = XiniRuntimeCodes.OUTPUT_LIMIT;
                builder = builder(code, Arg.number("limit", output.limit()))
                        .note("a script has no output, and no setting changes that");
            }
            case final DeadlineExceeded deadline -> {
                code = XiniRuntimeCodes.DEADLINE;
                builder = deadline(target, deadline.deadline());
            }
            case final EvaluationCancelled _ -> {
                code = XiniRuntimeCodes.CANCELLED;
                builder = builder(code, path(target));
            }
            default -> {
                return internal(target, abort);
            }
        }
        return finished(code, builder.note("the evaluator reports " + abort.toDiagnostic().code().id()),
                abort.guestStackTrace()).withKeyChain(List.of(target));
    }

    /**
     * Describes a target that waited for the evaluation lock of its configuration until its time was used up.
     *
     * @param target path of the target
     * @param deadline configured time
     * @return its failure
     */
    @NotNull
    static ScriptFailure lockWait(@NotNull final XiniPath target, @NotNull final Duration deadline) {
        return ScriptFailure.of(XiniRuntimeCodes.DEADLINE, deadline(target, deadline)
                .note("another evaluation of this configuration held the lock")
                .build()).withKeyChain(List.of(target));
    }

    /**
     * Describes a target that did not run, because another evaluation or change of its configuration did not end.
     *
     * @param target path of the target
     * @param waited how long the target waited
     * @return its failure, which blames no script
     */
    @NotNull
    static ScriptFailure heldUp(@NotNull final XiniPath target, @NotNull final Duration waited) {
        return ScriptFailure.of(XiniRuntimeCodes.HELD_UP, builder(XiniRuntimeCodes.HELD_UP, path(target),
                        Arg.code("duration", XiniValue.of(waited).text())).build())
                .withKeyChain(List.of(target));
    }

    /**
     * Describes a script that used up its time.
     *
     * @param target path of the script
     * @param deadline configured time
     * @return its failure
     */
    @NotNull
    static ScriptFailure overdue(@NotNull final XiniPath target, @NotNull final Duration deadline) {
        return ScriptFailure.of(XiniRuntimeCodes.DEADLINE, deadline(target, deadline).build())
                .withKeyChain(List.of(target));
    }

    /**
     * Describes a script that never ran, because all evaluation threads were busy for too long.
     *
     * @param target path of the script
     * @param deadline configured time, which also bounds the wait
     * @return its failure
     */
    @NotNull
    static ScriptFailure neverBegun(@NotNull final XiniPath target, @NotNull final Duration deadline) {
        return ScriptFailure.of(XiniRuntimeCodes.DEADLINE, deadline(target, deadline)
                .note("no evaluation thread became free within " + XiniValue.of(deadline).text())
                .build()).withKeyChain(List.of(target));
    }

    /**
     * Describes a script the caller does not want any more.
     *
     * @param target path of the script
     * @return its failure
     */
    @NotNull
    static ScriptFailure cancelled(@NotNull final XiniPath target) {
        return ScriptFailure.of(XiniRuntimeCodes.CANCELLED, builder(XiniRuntimeCodes.CANCELLED, path(target)).build())
                .withKeyChain(List.of(target));
    }

    /**
     * Describes a script whose thread was given up.
     *
     * @param target path of the script
     * @param grace time the script had to react to its stop
     * @return its failure
     */
    @NotNull
    static ScriptFailure unresponsive(@NotNull final XiniPath target, @NotNull final Duration grace) {
        return ScriptFailure.of(XiniRuntimeCodes.UNRESPONSIVE, builder(XiniRuntimeCodes.UNRESPONSIVE, path(target))
                .note("the script was still running " + XiniValue.of(grace).text() + " after it was told to stop")
                .build()).withKeyChain(List.of(target));
    }

    /**
     * Describes a call of a mutating function that the host does not let write a key.
     *
     * @param key the first key the host does not grant, or the function when it names no key
     * @return its failure, of kind {@link ScriptFailure.Kind#WRITE_NOT_GRANTED}
     */
    @NotNull
    static ScriptFailure writeNotGranted(@NotNull final XiniPath key) {
        return ScriptFailure.writeNotGranted(builder(XiniRuntimeCodes.WRITE_REFUSED, path(key),
                Arg.text("reason", "the host did not grant writing it"))
                .help("the host grants writes with `ScriptPolicy.allowWrites` or"
                        + " `ScriptPolicy.allowWritesBelow`").build());
    }

    /**
     * Describes a defect without quoting it.
     *
     * @param target path of the script
     * @param cause exception that reveals the defect, which only {@link ScriptFailure#cause()} gives
     * @return its failure
     */
    @NotNull
    static ScriptFailure internal(@NotNull final XiniPath target, @NotNull final Throwable cause) {
        return ScriptFailure.of(XiniRuntimeCodes.INTERNAL_FAILURE,
                builder(XiniRuntimeCodes.INTERNAL_FAILURE, path(target)).build()).withCause(cause)
                .withKeyChain(List.of(target));
    }

    /**
     * Begins the diagnostic of an exceeded deadline.
     *
     * @param target path of the script
     * @param deadline configured time
     * @return builder to finish
     */
    @NotNull
    private static Diagnostic.Builder deadline(@NotNull final XiniPath target, @NotNull final Duration deadline) {
        return builder(XiniRuntimeCodes.DEADLINE, Arg.code("duration", XiniValue.of(deadline).text()), path(target))
                .help("the limit is set with `ScriptLimits.withDeadline`");
    }

    /**
     * Begins a diagnostic.
     *
     * @param code code of the failure
     * @param arguments arguments of its message
     * @return builder to finish
     */
    @NotNull
    private static Diagnostic.Builder builder(@NotNull final XiniRuntimeCodes code, @NotNull final Arg... arguments) {
        return Diagnostic.builder(code, code.message(arguments));
    }

    /**
     * Returns the argument that names the script.
     *
     * @param target path of the script
     * @return message argument
     */
    @NotNull
    private static Arg path(@NotNull final XiniPath target) {
        return Arg.code("path", target.toString());
    }

    /**
     * Adds the active calls and builds the failure.
     *
     * @param code code of the failure
     * @param start begun diagnostic
     * @param stack calls that were active
     * @return the failure
     */
    @NotNull
    private static ScriptFailure finished(@NotNull final XiniRuntimeCodes code,
                                          @NotNull final Diagnostic.Builder start,
                                          @NotNull final GuestStackTrace stack) {
        Diagnostic.Builder builder = start;
        for (final TraceFrame frame : stack.toTraceFrames()) {
            builder = builder.trace(frame);
        }
        return ScriptFailure.of(code, builder.build());
    }
}
