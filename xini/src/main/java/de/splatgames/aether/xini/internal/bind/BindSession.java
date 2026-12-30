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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.internal.view.ReadView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Owns the bounded diagnostics, shape cache and safe cause of one binding operation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BindSession {

    /**
     * Captured immutable configuration state.
     */
    @NotNull
    private final PublishedState state;

    /**
     * Root facade view used to derive nested sections.
     */
    @NotNull
    private final ReadView root;

    /**
     * Accumulated diagnostics before one report-policy pass.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Shapes cached by class and option identity semantics.
     */
    @NotNull
    private final Map<ShapeKey, RecordShape> shapes;

    /**
     * Options of the bind that opened this session, whose unknown-key policy record codecs inherit.
     *
     * @since 0.2.0
     */
    @NotNull
    private final BindOptions options;

    /**
     * First throwable whose text is not secret-tainted.
     */
    @Nullable
    private Throwable cause;

    /**
     * Creates one fresh session.
     *
     * @param state captured state
     * @param root root facade view
     * @throws NullPointerException if an argument is {@code null}
     */
    BindSession(@NotNull final PublishedState state, @NotNull final ReadView root) {
        this(state, root, BindOptions.defaults());
    }

    /**
     * Creates one fresh session for a bind with explicit options.
     *
     * @param state captured state
     * @param root root facade view
     * @param options options of the bind that opens the session
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    BindSession(@NotNull final PublishedState state, @NotNull final ReadView root,
                @NotNull final BindOptions options) {
        this.state = Objects.requireNonNull(state, "state");
        this.root = Objects.requireNonNull(root, "root");
        this.options = Objects.requireNonNull(options, "options");
        this.diagnostics = new ArrayList<>();
        this.shapes = new HashMap<>();
    }

    /**
     * Applies the unknown-key policy of this session's bind to fresh options for a record codec.
     *
     * <p>A record codec binds its section with default options and its own lookup. Without this step a codec would
     * report an unknown key as an error even when the caller asked to ignore unknown keys or to warn about them.
     *
     * @param fresh fresh options of the codec
     * @return {@code fresh} with this session's unknown-key policy
     * @throws NullPointerException if {@code fresh} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    BindOptions inheritUnknownKeys(@NotNull final BindOptions fresh) {
        Objects.requireNonNull(fresh, "fresh");
        if (this.options.ignoresUnknownKeys()) {
            return fresh.ignoreUnknownKeys();
        }
        if (this.options.warnsUnknownKeys()) {
            return fresh.warnUnknownKeys();
        }
        return fresh.strict();
    }

    /**
     * Reports whether the bind that opened this session was given options other than the defaults.
     *
     * <p>The lookup does not count, because the overloads without options take one too. The help of an unknown-key
     * diagnostic names the option alone when the caller already passes options, and otherwise the overload that
     * takes them.
     *
     * @return {@code true} when the options differ from the defaults in more than the lookup
     * @since 0.2.0
     */
    boolean optionsGiven() {
        return !this.options.equals(BindOptions.defaults().withLookup(this.options.lookup()));
    }

    /**
     * Returns the captured state.
     *
     * @return published state
     */
    @NotNull
    PublishedState state() {
        return this.state;
    }

    /**
     * Returns the root facade view.
     *
     * @return root read view
     */
    @NotNull
    ReadView root() {
        return this.root;
    }

    /**
     * Resolves or reuses one record shape.
     *
     * @param type record candidate
     * @param options effective options
     * @return cached shape
     */
    @NotNull
    RecordShape shape(@NotNull final Class<?> type, @NotNull final BindOptions options) {
        final ShapeKey key = new ShapeKey(type, options);
        return this.shapes.computeIfAbsent(key,
                ignored -> RecordShape.of(type, options, this.state.quantityRecords()));
    }

    /**
     * Appends one diagnostic.
     *
     * @param diagnostic non-null problem
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    void report(@NotNull final Diagnostic diagnostic) {
        this.diagnostics.add(Objects.requireNonNull(diagnostic, "diagnostic"));
    }

    /**
     * Appends live source diagnostics from one facade exception.
     *
     * @param failure exception raised inside a codec or mapper
     * @return whether the exception belongs to this session's render plan
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    boolean merge(@NotNull final XiniException failure) {
        Objects.requireNonNull(failure, "failure");
        if (Exceptions.plan(failure) != this.state.plan()) {
            return false;
        }
        for (final XiniDiagnostic diagnostic : failure.diagnostics()) {
            if (diagnostic instanceof final DiagnosticView view) {
                final ShownDiagnostic shown = view.shown();
                if (shown != null) {
                    this.diagnostics.add(shown.source());
                }
            }
        }
        return true;
    }

    /**
     * Remembers the first untainted throwable as an exception cause.
     *
     * @param failure throwable from application code
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    void cause(@NotNull final Throwable failure) {
        if (this.cause == null) {
            this.cause = Objects.requireNonNull(failure, "failure");
        }
    }

    /**
     * Returns the first safe cause.
     *
     * @return cause, or {@code null}
     */
    @Nullable
    Throwable cause() {
        return this.cause;
    }

    /**
     * Adds diagnostics that a successful nested codec binding produced.
     *
     * <p>The caller invokes this only after verifying that the nested session contains no errors. Keeping warning
     * diagnostics preserves the outcome of a direct nested bind without letting an application catch suppress errors.
     *
     * @param nested successful nested binding session
     * @throws NullPointerException if {@code nested} is {@code null}
     */
    void mergeWarnings(@NotNull final BindSession nested) {
        this.diagnostics.addAll(Objects.requireNonNull(nested, "nested").diagnostics);
    }

    /**
     * Returns the current diagnostic count for frame-local failure checks.
     *
     * @return non-negative diagnostic count
     */
    int mark() {
        return this.diagnostics.size();
    }

    /**
     * Reports whether an error or bug was appended at or after a mark.
     *
     * @param mark prior diagnostic count
     * @return whether the suffix contains an error
     */
    boolean hasErrorsSince(final int mark) {
        for (int index = mark; index < this.diagnostics.size(); index++) {
            if (this.diagnostics.get(index).severity().isError()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Applies the report policy to every accumulated diagnostic.
     *
     * @return bounded ordered list
     */
    @NotNull
    DiagnosticList policyDiagnostics() {
        final List<Diagnostic> retained = new ArrayList<>(ReportPolicy.apply(this.diagnostics).all());
        final List<Diagnostic> traversalOrder = new ArrayList<>(retained.size());
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (retained.remove(diagnostic)) {
                traversalOrder.add(diagnostic);
            }
        }
        traversalOrder.addAll(retained);
        return DiagnosticList.of(traversalOrder);
    }

    /**
     * Builds a failure after at least one error was accumulated.
     *
     * @return safe failure
     */
    @NotNull
    Failure failure() {
        return Failure.of(this.policyDiagnostics(), this.state.plan());
    }

    /**
     * Returns safe warning projections after policy ordering and capping.
     *
     * @return immutable warning and note projections
     * @throws IllegalStateException if an error has been accumulated
     */
    @NotNull
    List<ShownDiagnostic> warnings() {
        final DiagnosticList policy = this.policyDiagnostics();
        if (policy.hasErrors()) {
            throw new IllegalStateException("warnings requested after a binding error");
        }
        return this.state.plan().show(policy);
    }

    /**
     * Pairs a class with one immutable option set for shape caching.
     *
     * @param type exact class
     * @param options effective binding options
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ShapeKey(@NotNull Class<?> type, @NotNull BindOptions options) {
    }

}
