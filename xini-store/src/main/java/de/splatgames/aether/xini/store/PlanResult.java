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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Reports the complete non-throwing outcome of one planned change.
 *
 * <p>Refusals carry diagnostics instead of exceptions. Applying a result centralizes change-log coalescing and has no
 * effect for unchanged, volatile, or refused outcomes. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class PlanResult {

    /**
     * Result category.
     */
    @NotNull
    private final Outcome outcome;
    /**
     * Newly planned change.
     */
    @Nullable
    private final PendingChange change;
    /**
     * Requested path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Effective write verdict.
     */
    @NotNull
    private final XiniWritability writability;
    /**
     * Errors, warnings, and notes in report order.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Stores and validates one complete result.
     *
     * @param outcome result category
     * @param change pending change only for a planned result
     * @param path requested path
     * @param writability effective verdict
     * @param diagnostics ordered diagnostics
     * @throws NullPointerException if a required argument or collection element is {@code null}
     * @throws IllegalArgumentException if the path, change, writability, or diagnostic shape contradicts the outcome
     */
    PlanResult(@NotNull final Outcome outcome, @Nullable final PendingChange change,
               @NotNull final XiniPath path, @NotNull final XiniWritability writability,
               @NotNull final List<Diagnostic> diagnostics) {
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.change = change;
        this.path = Objects.requireNonNull(path, "path");
        this.writability = Objects.requireNonNull(writability, "writability");
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if ((outcome == Outcome.PLANNED) != (change != null)) {
            throw new IllegalArgumentException("a change must be present exactly for PLANNED");
        }
        if (change != null && !change.path().equals(path)) {
            throw new IllegalArgumentException("a planned change must have the result path");
        }
        if (path.isRoot()) {
            throw new IllegalArgumentException("path must not be root");
        }
        final XiniWritability expected = switch (outcome) {
            case PLANNED, REVERTED, UNCHANGED -> XiniWritability.WRITABLE;
            case VOLATILE -> XiniWritability.VOLATILE_ONLY;
            case REFUSED -> null;
        };
        if (expected != null && writability != expected) {
            throw new IllegalArgumentException(outcome + " requires writability " + expected);
        }
        final long errors = this.diagnostics.stream()
                .filter(diagnostic -> diagnostic.severity().isError()).count();
        if (outcome == Outcome.REFUSED) {
            if (this.diagnostics.isEmpty() || this.diagnostics.getFirst().severity() != Severity.ERROR || errors != 1
                    || writability == XiniWritability.VOLATILE_ONLY) {
                throw new IllegalArgumentException("REFUSED requires one leading error and a refusing verdict");
            }
        } else if (errors != 0) {
            throw new IllegalArgumentException("a non-refused result cannot carry an error");
        }
    }

    /**
     * Creates a planned result.
     *
     * @param change pending change
     * @param diagnostics warning and note diagnostics
     * @return a new planned result
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if {@code diagnostics} contains an error
     */
    @NotNull
    static PlanResult planned(@NotNull final PendingChange change,
                              @NotNull final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(change, "change");
        return new PlanResult(Outcome.PLANNED, change, change.path(), XiniWritability.WRITABLE, diagnostics);
    }

    /**
     * Creates a result without a pending change.
     *
     * @param outcome non-planned category
     * @param path requested path
     * @param writability effective verdict
     * @param diagnostics ordered diagnostics
     * @return a new result
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if the result fields contradict {@code outcome}
     */
    @NotNull
    static PlanResult withoutChange(@NotNull final Outcome outcome, @NotNull final XiniPath path,
                                    @NotNull final XiniWritability writability,
                                    @NotNull final List<Diagnostic> diagnostics) {
        return new PlanResult(outcome, null, path, writability, diagnostics);
    }

    /**
     * Returns the result category.
     *
     * @return outcome
     */
    @NotNull
    @Contract(pure = true)
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Returns the newly planned change.
     *
     * @return change exactly for {@link Outcome#PLANNED}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public PendingChange change() {
        return this.change;
    }

    /**
     * Returns the requested path.
     *
     * @return non-root absolute path
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the effective verdict.
     *
     * @return write verdict
     */
    @NotNull
    @Contract(pure = true)
    public XiniWritability writability() {
        return this.writability;
    }

    /**
     * Returns ordered diagnostics.
     *
     * @return immutable error, warning, and note list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether planning was refused.
     *
     * @return whether the outcome is {@link Outcome#REFUSED}
     */
    @Contract(pure = true)
    public boolean isRefused() {
        return this.outcome == Outcome.REFUSED;
    }

    /**
     * Applies this result's coalescing action to an immutable log.
     *
     * @param log current change log
     * @return updated log for planned or reverted results, otherwise {@code log}
     * @throws NullPointerException if {@code log} is {@code null}
     */
    @NotNull
    public ChangeLog applyTo(@NotNull final ChangeLog log) {
        Objects.requireNonNull(log, "log");
        if (this.outcome == Outcome.PLANNED) {
            return log.with(Objects.requireNonNull(this.change, "change"));
        }
        return this.outcome == Outcome.REVERTED ? log.without(this.path) : log;
    }

    /**
     * Applies this result's coalescing action to a mutable builder.
     *
     * @param builder current change-log builder
     * @return the same builder after any applicable action
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    @NotNull
    public ChangeLog.Builder applyTo(@NotNull final ChangeLog.Builder builder) {
        Objects.requireNonNull(builder, "builder");
        if (this.outcome == Outcome.PLANNED) {
            final PendingChange planned = Objects.requireNonNull(this.change, "change");
            builder.record(planned);
        } else if (this.outcome == Outcome.REVERTED) {
            builder.remove(this.path);
        }
        return builder;
    }

    /**
     * Returns a bounded value-free result summary.
     *
     * @return outcome, first refusal code when present, and path
     */
    @NotNull
    @Override
    public String toString() {
        String codeText = "";
        if (this.outcome == Outcome.REFUSED && !this.diagnostics.isEmpty()) {
            final DiagnosticCode code = this.diagnostics.getFirst().code();
            if (code != null) {
                codeText = code.id() + ' ';
            }
        }
        return "PlanResult[" + this.outcome + ' ' + codeText + Bounded.path(this.path.toString()) + ']';
    }

    /**
     * Enumerates planning outcomes.
     *
     * <p>Constants are immutable and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Outcome {
        /**
         * A pending change was created.
         */
        PLANNED,
        /**
         * An earlier pending change was reverted to the loaded value.
         */
        REVERTED,
        /**
         * The requested state already holds.
         */
        UNCHANGED,
        /**
         * The live value may change without a persistent source edit.
         */
        VOLATILE,
        /**
         * Planning failed with a diagnostic.
         */
        REFUSED
    }
}
