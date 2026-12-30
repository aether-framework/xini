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

package de.splatgames.aether.xini.call;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.access.CallResults;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the outcome of one {@link XiniFunction#tryCall(Object...)}: a value, nothing, or an error.
 *
 * <p>A call that delivered a value has {@link #hasValue()} true. A call that delivered nothing - a unit result,
 * {@code Ok(())} or {@code None} - has neither a value nor errors. A failed call retains the exact
 * {@link XiniException} the throwing form raises: {@link #orThrow()} and {@link #valueOrThrow()} rethrow that
 * instance. {@link #failure()} is the script failure of a trap, a limit, a failed check or a returned {@code Err},
 * and {@code null} for a call refused before anything ran; {@link #errorOrNull()} is the error value of a returned
 * {@code Err} only. Values of a secret function are {@link XiniValue.Secret}; no rendering and no string
 * representation includes a value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniCallResult {

    static {
        CallResults.register(new CallResultCalls());
    }

    /**
     * Captured exception of a failed call, or {@code null}.
     */
    @Nullable
    private final XiniException thrown;

    /**
     * Script failure of a failed run, or {@code null}.
     */
    @Nullable
    private final ScriptFailure failure;

    /**
     * Delivered value, or {@code null} when the call delivered none or failed.
     */
    @Nullable
    private final XiniValue value;

    /**
     * Work the run used.
     */
    @NotNull
    private final ScriptStats stats;

    /**
     * Keys the call wrote, in first-write order.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> writtenPaths;

    /**
     * Creates a result.
     *
     * @param thrown captured exception, or {@code null} on success
     * @param failure script failure, or {@code null}
     * @param value delivered value, or {@code null}
     * @param stats work the run used
     * @param writtenPaths keys the call wrote
     * @throws NullPointerException if {@code stats} or {@code writtenPaths} is {@code null}
     */
    private XiniCallResult(@Nullable final XiniException thrown, @Nullable final ScriptFailure failure,
                           @Nullable final XiniValue value, @NotNull final ScriptStats stats,
                           @NotNull final List<XiniPath> writtenPaths) {
        this.thrown = thrown;
        this.failure = failure;
        this.value = value;
        this.stats = Objects.requireNonNull(stats, "stats");
        this.writtenPaths = List.copyOf(Objects.requireNonNull(writtenPaths, "writtenPaths"));
    }

    /**
     * Creates the result of a call that completed.
     *
     * @param value delivered value, or {@code null} for none
     * @param stats work the run used
     * @param writtenPaths keys the call wrote
     * @return the result
     * @throws NullPointerException if {@code stats} or {@code writtenPaths} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static XiniCallResult success(@Nullable final XiniValue value, @NotNull final ScriptStats stats,
                                  @NotNull final List<XiniPath> writtenPaths) {
        return completed(value, stats, writtenPaths);
    }

    /**
     * Creates the result of a call that completed.
     *
     * @param value delivered value, or {@code null} for none
     * @param stats work the run used
     * @param writtenPaths keys the call wrote
     * @return the result
     * @throws NullPointerException if {@code stats} or {@code writtenPaths} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniCallResult completed(@Nullable final XiniValue value, @NotNull final ScriptStats stats,
                                  @NotNull final List<XiniPath> writtenPaths) {
        return new XiniCallResult(null, null, value, stats, writtenPaths);
    }

    /**
     * Creates the result of a call that failed or was refused.
     *
     * @param thrown the exception the throwing form raises
     * @param stats work the run used, {@link ScriptStats#none()} for a refused call
     * @return the result
     * @throws NullPointerException if an argument is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static XiniCallResult failure(@NotNull final XiniException thrown, @NotNull final ScriptStats stats) {
        return failed(thrown, stats);
    }

    /**
     * Creates the result of a call that failed or was refused.
     *
     * @param thrown the exception the throwing form raises
     * @param stats work the run used, {@link ScriptStats#none()} for a refused call
     * @return the result
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniCallResult failed(@NotNull final XiniException thrown, @NotNull final ScriptStats stats) {
        Objects.requireNonNull(thrown, "thrown");
        final ScriptFailure failure = thrown instanceof final XiniScriptFailedException failed
                ? failed.failure() : null;
        return new XiniCallResult(thrown, failure, null, stats, List.of());
    }

    /**
     * Reports whether the call failed or was refused.
     *
     * @return {@code true} on failure
     */
    public boolean hasErrors() {
        return this.thrown != null;
    }

    /**
     * Returns the diagnostics of the call.
     *
     * @return immutable diagnostics, empty for a call that completed
     */
    @NotNull
    @Unmodifiable
    public List<XiniDiagnostic> diagnostics() {
        final XiniException captured = this.thrown;
        return captured == null ? List.of() : captured.diagnostics();
    }

    /**
     * Renders the diagnostics of the call with deterministic plain options.
     *
     * @return safe rendering, or an empty string for a call that completed
     */
    @NotNull
    public String render() {
        final XiniException captured = this.thrown;
        return captured == null ? "" : captured.render();
    }

    /**
     * Reports whether the call delivered a value.
     *
     * @return {@code true} for a plain value, {@code Ok(v)} and {@code Some(v)}
     */
    public boolean hasValue() {
        return this.value != null;
    }

    /**
     * Returns the delivered value.
     *
     * @return the value, or {@code null} when the call delivered none or failed
     */
    @Nullable
    public XiniValue valueOrNull() {
        return this.value;
    }

    /**
     * Returns the delivered value or rethrows the failure.
     *
     * @return the value
     * @throws XiniException the captured failure instance
     * @throws IllegalStateException if the call completed without a value
     */
    @NotNull
    public XiniValue valueOrThrow() {
        this.orThrow();
        final XiniValue delivered = this.value;
        if (delivered == null) {
            throw new IllegalStateException("the call delivered no value");
        }
        return delivered;
    }

    /**
     * Returns the error value of a returned {@code Err}.
     *
     * @return the error value, masked for a secret function, or {@code null} for every other outcome
     */
    @Nullable
    public XiniValue errorOrNull() {
        final ScriptFailure captured = this.failure;
        return captured == null ? null : captured.errorValue();
    }

    /**
     * Rethrows the captured failure, or returns after a call that completed.
     *
     * @throws XiniException the captured failure instance
     */
    public void orThrow() {
        final XiniException captured = this.thrown;
        if (captured != null) {
            throw captured;
        }
    }

    /**
     * Returns the script failure of a run that failed.
     *
     * @return the failure, or {@code null} for a call that completed or was refused before anything ran
     */
    @Nullable
    public ScriptFailure failure() {
        return this.failure;
    }

    /**
     * Returns the work the run used.
     *
     * @return the statistics, {@link ScriptStats#none()} for a call refused before anything ran
     */
    @NotNull
    public ScriptStats stats() {
        return this.stats;
    }

    /**
     * Returns the keys the call wrote.
     *
     * @return immutable absolute paths in first-write order; empty for a function that writes nothing
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> writtenPaths() {
        return this.writtenPaths;
    }

    /**
     * Returns the outcome without any value.
     *
     * @return a bounded, value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        final XiniException captured = this.thrown;
        if (captured != null) {
            return "XiniCallResult[" + captured.code() + ", failed]";
        }
        return this.value == null ? "XiniCallResult[no value]" : "XiniCallResult[value]";
    }
}
