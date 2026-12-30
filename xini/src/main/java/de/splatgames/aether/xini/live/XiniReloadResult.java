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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReloadResults;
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
 * Describes what a reload changed, and which changes of the application it did not keep.
 *
 * <p>A failed reload changed nothing, so every list of paths is empty. Its first diagnostic is the note
 * {@code XINI4060}, followed by those of the files. A failed result retains the exact {@link XiniLoadException} that
 * the throwing operation raises.
 *
 * <p>The diagnostics of a successful reload are the warnings and notes of the new files, {@code XINI4061} for unsaved
 * changes that were not kept, and one {@code XINI4062} for every kept change that no longer applies. No rendering,
 * diagnostic or string representation holds a configuration value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig#tryReload(ReloadOptions)
 */
public final class XiniReloadResult {

    static {
        ReloadResults.register(new ReloadResultCalls());
    }

    /**
     * Captured failure, or null on success.
     */
    @Nullable
    private final XiniLoadException failure;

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
     * What the reload published and left behind.
     */
    @NotNull
    private final Outcome outcome;

    /**
     * Stores one fully projected result.
     *
     * @param failure captured failure or null
     * @param diagnostics public diagnostics
     * @param plan live rendering plan or null
     * @param humanBlocks whether blocks use human separation
     * @param outcome what the reload published and left behind
     * @throws NullPointerException if a required argument or an element is {@code null}
     */
    private XiniReloadResult(@Nullable final XiniLoadException failure,
                             @NotNull final List<XiniDiagnostic> diagnostics, @Nullable final RenderPlan plan,
                             final boolean humanBlocks, @NotNull final Outcome outcome) {
        this.failure = failure;
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.plan = plan;
        this.humanBlocks = humanBlocks;
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        final List<String> identifiers = new ArrayList<>(this.diagnostics.size());
        for (final XiniDiagnostic diagnostic : this.diagnostics) {
            identifiers.add(diagnostic.code());
        }
        this.codes = List.copyOf(identifiers);
    }

    /**
     * Creates a successful result.
     *
     * @param changed whether a new state was published
     * @param changedPaths paths that read differently
     * @param discarded unsaved changes that were not to be kept
     * @param dropped kept changes that no longer apply
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan of the new files
     * @return a new successful result
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if {@code diagnostics} contains an error
     */
    @NotNull
    static XiniReloadResult success(final boolean changed, @NotNull final List<XiniPath> changedPaths,
                                    @NotNull final List<XiniPath> discarded, @NotNull final List<XiniPath> dropped,
                                    @NotNull final List<Diagnostic> diagnostics, @NotNull final RenderPlan plan) {
        final Outcome outcome = new Outcome(changed, changedPaths, discarded, dropped);
        Objects.requireNonNull(plan, "plan");
        final DiagnosticList list = DiagnosticList.of(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (list.hasErrors()) {
            throw new IllegalArgumentException("a successful reload cannot contain an error");
        }
        return new XiniReloadResult(null, DiagnosticView.views(plan.show(list)), plan,
                plan.mode() == RenderPlan.Mode.HUMAN, outcome);
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured load failure
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniReloadResult failure(@NotNull final XiniLoadException failure) {
        return failed(failure);
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured load failure
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniReloadResult failed(@NotNull final XiniLoadException failure) {
        final XiniLoadException checked = Objects.requireNonNull(failure, "failure");
        return new XiniReloadResult(checked, checked.diagnostics(), Exceptions.plan(checked),
                Exceptions.humanBlocks(checked),
                new Outcome(false, List.of(), List.of(), List.of()));
    }

    /**
     * Reports whether the files could not be loaded.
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
     * Reports whether the reload replaced the state of the configuration.
     *
     * <p>That is also the case when only a comment changed in a file; {@link #changedPaths()} is empty then.
     *
     * @return {@code false} when the files and the kept changes were the same as before, and after a failure
     */
    public boolean changed() {
        return this.outcome.changed();
    }

    /**
     * Returns the keys whose value or declaration differs from the state before the reload.
     *
     * @return immutable absolute paths in file order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> changedPaths() {
        return this.outcome.changedPaths();
    }

    /**
     * Returns the unsaved changes that were removed because the options did not keep them.
     *
     * @return immutable absolute paths in first-change order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> discardedChanges() {
        return this.outcome.discarded();
    }

    /**
     * Returns the kept changes that the new files do not accept.
     *
     * <p>A change is not listed when nothing is left of it to do: the file holds the same value now, or a key to be
     * removed is gone.
     *
     * @return immutable absolute paths of unsaved and volatile changes in first-change order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> droppedChanges() {
        return this.outcome.dropped();
    }

    /**
     * Rethrows the captured exception or returns after success.
     *
     * @throws XiniLoadException the exact captured failure instance
     */
    public void orThrow() {
        if (this.failure != null) {
            throw this.failure;
        }
    }

    /**
     * Returns path counts or the failure code without configuration values.
     *
     * @return a bounded value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.failure != null) {
            return "XiniReloadResult[" + this.failure.code() + ", failed]";
        }
        return "XiniReloadResult[" + (this.changed() ? "changed" : "unchanged") + ", "
                + this.changedPaths().size() + " changed, " + this.discardedChanges().size() + " discarded, "
                + this.droppedChanges().size() + " dropped]";
    }

    /**
     * Holds what one reload did to the published state.
     *
     * @param changed whether a new state was published
     * @param changedPaths paths that read differently
     * @param discarded unsaved changes that were not to be kept
     * @param dropped kept changes that no longer apply
     * @author Erik Pförtner
     * @since 0.1.0
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0. The accessors of
     *     {@link XiniReloadResult} report the same facts
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public record Outcome(boolean changed, @NotNull List<XiniPath> changedPaths, @NotNull List<XiniPath> discarded,
                   @NotNull List<XiniPath> dropped) {

        /**
         * Copies the paths.
         *
         * @throws NullPointerException if a list or element is {@code null}
         */
        @ApiStatus.Internal
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            changedPaths = List.copyOf(Objects.requireNonNull(changedPaths, "changedPaths"));
            discarded = List.copyOf(Objects.requireNonNull(discarded, "discarded"));
            dropped = List.copyOf(Objects.requireNonNull(dropped, "dropped"));
        }
    }
}
