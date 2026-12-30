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

package de.splatgames.aether.xini.edit;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes whether a live write published a state and which diagnostics it produced.
 *
 * <p>A successful result can retain warning and note diagnostics. A failed result retains the exact
 * {@link XiniException} raised by the corresponding throwing operation; {@link #orThrow()} rethrows that instance.
 * Changed paths are absolute and keep first-change order. A change that a check of the configuration refuses fails
 * with {@link XiniCheckFailedException}, and {@link #failedChecks()} names the checks that failed. No rendering or
 * string representation includes configuration values.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The changed-path and diagnostic collections are immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniEditResult {

    static {
        EditResults.register(new EditResultCalls());
    }

    /**
     * Captured failure, or null on success.
     */
    @Nullable
    private final XiniException failure;

    /**
     * Public diagnostics on either branch.
     */
    @NotNull
    private final @Unmodifiable List<XiniDiagnostic> diagnostics;

    /**
     * One code for every diagnostic.
     */
    @NotNull
    private final @Unmodifiable List<String> codes;

    /**
     * Safe live rendering plan for successful diagnostics, or the failure plan.
     */
    @Nullable
    private final RenderPlan plan;

    /**
     * Whether retained diagnostic blocks use human-layout separation.
     */
    private final boolean humanBlocks;

    /**
     * Paths changed by the published state.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> changedPaths;

    /**
     * Stores one fully projected result.
     *
     * @param failure captured failure or null
     * @param diagnostics public diagnostics
     * @param plan live rendering plan or null
     * @param humanBlocks whether blocks use human separation
     * @param changedPaths published changed paths
     * @throws NullPointerException if a collection or one of its elements is {@code null}
     * @throws IllegalArgumentException if a failure and changed paths are both present
     */
    private XiniEditResult(@Nullable final XiniException failure,
                           @NotNull final List<XiniDiagnostic> diagnostics,
                           @Nullable final RenderPlan plan, final boolean humanBlocks,
                           @NotNull final List<XiniPath> changedPaths) {
        this.failure = failure;
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.plan = plan;
        this.humanBlocks = humanBlocks;
        this.changedPaths = List.copyOf(Objects.requireNonNull(changedPaths, "changedPaths"));
        if (failure != null && !this.changedPaths.isEmpty()) {
            throw new IllegalArgumentException("a failed edit cannot publish changed paths");
        }
        final List<String> identifiers = new ArrayList<>(this.diagnostics.size());
        for (final XiniDiagnostic diagnostic : this.diagnostics) {
            identifiers.add(Objects.requireNonNull(diagnostic, "diagnostic").code());
        }
        this.codes = List.copyOf(identifiers);
    }

    /**
     * Creates a successful result from safe planner diagnostics.
     *
     * @param changedPaths absolute changed paths, empty when no state was published
     * @param diagnostics warning and note diagnostics in planning order
     * @param plan safe rendering plan
     * @return a new successful result
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if {@code diagnostics} contains an error
     */
    @NotNull
    static XiniEditResult success(@NotNull final List<XiniPath> changedPaths,
                                  @NotNull final List<Diagnostic> diagnostics,
                                  @NotNull final RenderPlan plan) {
        Objects.requireNonNull(changedPaths, "changedPaths");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(plan, "plan");
        final DiagnosticList list = DiagnosticList.of(diagnostics);
        if (list.hasErrors()) {
            throw new IllegalArgumentException("a successful edit cannot contain an error");
        }
        return new XiniEditResult(null, DiagnosticView.views(plan.show(list)), plan,
                plan.mode() == RenderPlan.Mode.HUMAN, changedPaths);
    }

    /**
     * Creates a successful result without diagnostics.
     *
     * @param changedPaths absolute changed paths, empty when no state was published
     * @param plan safe rendering plan
     * @return a new successful result
     * @throws NullPointerException if an argument or collection element is {@code null}
     */
    @NotNull
    static XiniEditResult success(@NotNull final List<XiniPath> changedPaths, @NotNull final RenderPlan plan) {
        return success(changedPaths, List.of(), plan);
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured configuration failure
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniEditResult failure(@NotNull final XiniException failure) {
        return failed(failure);
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured configuration failure
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniEditResult failed(@NotNull final XiniException failure) {
        final XiniException checked = Objects.requireNonNull(failure, "failure");
        return new XiniEditResult(checked, checked.diagnostics(), Exceptions.plan(checked),
                Exceptions.humanBlocks(checked), List.of());
    }

    /**
     * Reports whether the operation captured an error.
     *
     * @return {@code true} on failure; warnings do not count as errors
     */
    public boolean hasErrors() {
        return this.failure != null;
    }

    /**
     * Returns every diagnostic produced by the operation.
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
     * @return safe rendering, or an empty string without diagnostics
     */
    @NotNull
    public String render() {
        return this.render(XiniRender.plain());
    }

    /**
     * Renders a bounded diagnostic prefix with the requested presentation.
     *
     * @param options immutable rendering options
     * @return safe rendering, or an empty string without diagnostics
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
     * Reports whether the operation published a new state.
     *
     * @return whether a new state was published
     */
    public boolean changed() {
        return !this.changedPaths.isEmpty();
    }

    /**
     * Returns the paths changed by the published state.
     *
     * @return immutable absolute paths in first-change order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> changedPaths() {
        return this.changedPaths;
    }

    /**
     * Returns checks that refused the commit.
     *
     * @return the checks that failed after the refused change, in the order of the files; empty for a success and for
     *         every other failure
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> failedChecks() {
        return this.failure instanceof final XiniCheckFailedException refused ? refused.failedChecks() : List.of();
    }

    /**
     * Rethrows the captured exception or returns after success.
     *
     * @throws XiniException the exact captured failure instance
     */
    public void orThrow() {
        if (this.failure != null) {
            throw this.failure;
        }
    }

    /**
     * Returns status, path count, or failure code without configuration values.
     *
     * @return a bounded value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.failure != null) {
            return "XiniEditResult[" + this.failure.code() + ", failed]";
        }
        if (this.changedPaths.isEmpty()) {
            return "XiniEditResult[unchanged]";
        }
        return "XiniEditResult[changed, " + this.changedPaths.size()
                + (this.changedPaths.size() == 1 ? " path]" : " paths]");
    }
}
