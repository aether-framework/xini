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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents either one non-null operation value or one captured XINI exception.
 *
 * <p>A success may retain warning and note diagnostics. A failure retains the exact exception instance raised by the
 * corresponding throwing form; {@link #valueOrThrow()} rethrows that same instance. The result never prints or
 * otherwise exposes its value in diagnostic views or {@link #toString()}. Instances are immutable and thread-safe.
 *
 * <h2>Non-throwing typed read</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeTryGet :
 * final XiniResult<Integer> workers = config.tryGet("server.workers", Integer.class);
 * return workers.hasErrors() ? 4 : workers.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * @param <T> successful value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniResult<T> {

    static {
        ReadResults.register(new ReadResultCalls());
    }

    /**
     * Successful value, or {@code null} on failure.
     */
    @Nullable
    private final T value;

    /**
     * Captured failure, or {@code null} on success.
     */
    @Nullable
    private final XiniException failure;

    /**
     * Public diagnostics on either result branch.
     */
    @NotNull
    private final List<XiniDiagnostic> diagnostics;

    /**
     * One code entry per diagnostic.
     */
    @NotNull
    private final List<String> codes;

    /**
     * Live rendering plan for successful diagnostics, or the failure's plan.
     */
    @Nullable
    private final RenderPlan plan;

    /**
     * Whether stored diagnostic blocks use human-layout separation.
     */
    private final boolean humanBlocks;

    /**
     * Stores exactly one of a successful value and a failure.
     *
     * @param value successful value, or {@code null}
     * @param failure captured failure, or {@code null}
     * @throws IllegalArgumentException if both or neither arguments are {@code null}
     */
    XiniResult(@Nullable final T value, @Nullable final XiniException failure) {
        this(value, failure, failure == null ? List.of() : failure.diagnostics(),
                failure == null ? null : Exceptions.plan(failure), failure != null && Exceptions.humanBlocks(failure));
    }

    /**
     * Stores one validated result and its safe diagnostic rendering state.
     *
     * @param value successful value, or {@code null}
     * @param failure captured failure, or {@code null}
     * @param diagnostics safe public diagnostics
     * @param plan live rendering plan, or {@code null}
     * @param humanBlocks whether stored blocks use human separators
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if both or neither result branches are present
     */
    private XiniResult(@Nullable final T value, @Nullable final XiniException failure,
                       @NotNull final List<XiniDiagnostic> diagnostics, @Nullable final RenderPlan plan,
                       final boolean humanBlocks) {
        if ((value == null) == (failure == null)) {
            throw new IllegalArgumentException("a result must contain exactly one of value and failure");
        }
        this.value = value;
        this.failure = failure;
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.plan = plan;
        this.humanBlocks = humanBlocks;
        final List<String> identifiers = new ArrayList<>(this.diagnostics.size());
        for (final XiniDiagnostic diagnostic : this.diagnostics) {
            identifiers.add(diagnostic.code());
        }
        this.codes = List.copyOf(identifiers);
    }

    /**
     * Creates a successful result with no diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @return a new successful result
     * @throws NullPointerException if {@code value} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <T> XiniResult<T> success(@NotNull final T value) {
        return succeeded(value);
    }

    /**
     * Creates a successful result with no diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @return a new successful result
     * @throws NullPointerException if {@code value} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static <T> XiniResult<T> succeeded(@NotNull final T value) {
        return new XiniResult<>(Objects.requireNonNull(value, "value"), null);
    }

    /**
     * Creates a successful result with warning and note diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @param warnings safe warning and note diagnostics
     * @param plan live rendering plan
     * @return a new successful result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code warnings} contains an error or bug
     */
    @NotNull
    static <T> XiniResult<T> success(@NotNull final T value, @NotNull final List<XiniDiagnostic> warnings,
                                     @NotNull final RenderPlan plan) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(warnings, "warnings");
        Objects.requireNonNull(plan, "plan");
        for (final XiniDiagnostic diagnostic : warnings) {
            final XiniDiagnostic.Severity severity = Objects.requireNonNull(diagnostic, "warning").severity();
            if (severity == XiniDiagnostic.Severity.ERROR || severity == XiniDiagnostic.Severity.BUG) {
                throw new IllegalArgumentException("a successful result cannot contain an error");
            }
        }
        return new XiniResult<>(value, null, warnings, plan, plan.mode() == RenderPlan.Mode.HUMAN);
    }

    /**
     * Creates a failed result retaining an exception instance.
     *
     * @param <T> unavailable value type
     * @param failure captured XINI exception
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <T> XiniResult<T> failure(@NotNull final XiniException failure) {
        return failed(failure);
    }

    /**
     * Creates a failed result retaining an exception instance.
     *
     * @param <T> unavailable value type
     * @param failure captured XINI exception
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static <T> XiniResult<T> failed(@NotNull final XiniException failure) {
        return new XiniResult<>(null, Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether the operation captured an error.
     *
     * @return {@code true} on failure; warnings on success do not count as errors
     */
    public boolean hasErrors() {
        return this.failure != null;
    }

    /**
     * Returns all diagnostics on either result branch.
     *
     * @return immutable diagnostics in report order
     */
    @NotNull
    @Unmodifiable
    public List<XiniDiagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns one code for every diagnostic.
     *
     * @return immutable code sequence, including duplicate identifiers
     */
    @NotNull
    @Unmodifiable
    public List<String> codes() {
        return this.codes;
    }

    /**
     * Renders diagnostics with deterministic plain options.
     *
     * @return safe rendering, or an empty string when there are no diagnostics
     */
    @NotNull
    public String render() {
        return this.render(XiniRender.plain());
    }

    /**
     * Renders a bounded diagnostic prefix with the requested presentation.
     *
     * <p>A result is bounded as a whole: a rendering longer than 8192 UTF-16 units is cut and ends with
     * {@code " ..."}. {@link XiniException#render(XiniRender)} is bounded only by
     * {@link XiniRender#maxDiagnostics()}; use {@link #diagnostics()} to see every diagnostic of a long report.
     *
     * @param options immutable rendering options
     * @return safe rendering, or an empty string when there are no diagnostics
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    public String render(@NotNull final XiniRender options) {
        final String rendered = DiagnosticView.render(this.diagnostics, this.plan, this.humanBlocks,
                Objects.requireNonNull(options, "options"));
        if (rendered.length() <= Failure.MAX_MESSAGE_LENGTH) {
            return rendered;
        }
        final int end = Failure.MAX_MESSAGE_LENGTH - 4;
        final int safeEnd = end > 0 && Character.isHighSurrogate(rendered.charAt(end - 1)) ? end - 1 : end;
        return rendered.substring(0, safeEnd) + " ...";
    }

    /**
     * Returns the successful value without throwing.
     *
     * @return value, or {@code null} on failure
     */
    @Nullable
    public T valueOrNull() {
        return this.value;
    }

    /**
     * Returns the successful value or rethrows the captured exception instance.
     *
     * <p>A failed result holds one exception, and every call, from any thread, throws that same instance. Its stack
     * trace therefore records where the failed operation ran, not where the result was unwrapped.
     *
     * @return non-null successful value
     * @throws XiniException the exact captured instance on failure
     */
    @NotNull
    public T valueOrThrow() {
        if (this.value != null) {
            return this.value;
        }
        throw Objects.requireNonNull(this.failure, "failure");
    }

    /**
     * Returns status and diagnostic count without the successful value.
     *
     * @return stable content-free result summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.failure != null) {
            return "XiniResult[failed, " + this.diagnostics.size() + " diagnostics]";
        }
        return this.diagnostics.isEmpty()
                ? "XiniResult[success]" : "XiniResult[success, " + this.diagnostics.size() + " diagnostics]";
    }
}
