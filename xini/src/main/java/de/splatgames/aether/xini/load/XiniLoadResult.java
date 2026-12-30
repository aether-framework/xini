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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents either one loaded configuration or a diagnostic load failure.
 *
 * <p>A result never contains a partial configuration. Diagnostics are immutable, in source order and safely rendered.
 * Calling {@link #configOrThrow()} on a failure creates a distinct {@link XiniLoadException} each time. Instances are
 * immutable and thread-safe.
 *
 * <h2>Non-throwing load</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeTryLoad :
 * final XiniLoadResult result = Xini.tryLoad(file);
 * if (result.hasErrors()) {
 *     return result.codes();
 * }
 * return List.of(result.config().getString("general.name"));
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniLoadResult {

    static {
        LoadResults.register(new LoadResultCalls());
    }

    /**
     * Loaded configuration, or {@code null} on failure.
     */
    @Nullable
    private final XiniConfig config;

    /**
     * Immutable facade diagnostics in report order.
     */
    @NotNull
    private final List<XiniDiagnostic> diagnostics;

    /**
     * One code entry per diagnostic in report order.
     */
    @NotNull
    private final List<String> codes;

    /**
     * Live rendering plan.
     */
    @Nullable
    private final RenderPlan plan;

    /**
     * Whether stored diagnostic blocks use the human renderer's blank-line separator.
     */
    private final boolean humanBlocks;

    /**
     * Failure template copied by each throwing access, or {@code null} on success.
     */
    @Nullable
    private final XiniLoadException failure;

    /**
     * Stores one complete immutable result.
     *
     * @param config loaded configuration, or {@code null}
     * @param diagnostics facade diagnostics
     * @param plan live rendering plan, or {@code null}
     * @param failure failure template, or {@code null}
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalArgumentException if success and failure state are inconsistent
     */
    XiniLoadResult(@Nullable final XiniConfig config,
                   @NotNull final List<XiniDiagnostic> diagnostics,
                   @Nullable final RenderPlan plan,
                   @Nullable final XiniLoadException failure) {
        this.config = config;
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.plan = plan;
        this.failure = failure;
        this.humanBlocks = plan != null ? plan.mode() == RenderPlan.Mode.HUMAN
                : failure != null && Exceptions.humanBlocks(failure);
        if ((config == null) != (failure != null)) {
            throw new IllegalArgumentException("a load result must contain exactly one of config and failure");
        }
        final List<String> identifiers = new ArrayList<>(this.diagnostics.size());
        for (final XiniDiagnostic diagnostic : this.diagnostics) {
            identifiers.add(diagnostic.code());
        }
        this.codes = List.copyOf(identifiers);
    }

    /**
     * Creates one successful result from a published state.
     *
     * @param config loaded facade configuration
     * @param state published state behind the configuration
     * @return a new successful result
     * @throws NullPointerException if {@code config} or {@code state} is {@code null}
     */
    @NotNull
    static XiniLoadResult loaded(@NotNull final XiniConfig config, @NotNull final PublishedState state) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(state, "state");
        return new XiniLoadResult(config, DiagnosticView.views(state.warnings()), state.plan(), null);
    }

    /**
     * Creates one failed result from an internal failure.
     *
     * @param failure complete safe failure
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static XiniLoadResult failed(@NotNull final Failure failure) {
        Objects.requireNonNull(failure, "failure");
        final XiniLoadException exception = Exceptions.load(failure);
        return new XiniLoadResult(null, exception.diagnostics(), failure.plan(), exception);
    }

    /**
     * Creates one failed result from an existing load exception.
     *
     * @param failure immutable exception state
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static XiniLoadResult failed(@NotNull final XiniLoadException failure) {
        return ofException(failure);
    }

    /**
     * Creates one failed result from an existing load exception.
     *
     * @param failure immutable exception state
     * @return a new failed result
     * @throws NullPointerException if {@code failure} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniLoadResult ofException(@NotNull final XiniLoadException failure) {
        Objects.requireNonNull(failure, "failure");
        return new XiniLoadResult(null, failure.diagnostics(), Exceptions.plan(failure), failure);
    }

    /**
     * Reports whether loading failed with at least one error or bug.
     *
     * @return {@code true} when no configuration was published
     */
    public boolean hasErrors() {
        return this.failure != null;
    }

    /**
     * Returns all diagnostics in report order.
     *
     * @return immutable diagnostics; warnings and notes are present on success
     */
    @NotNull
    @Unmodifiable
    public List<XiniDiagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns one code for every diagnostic in the same order.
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
     * @param options immutable rendering options
     * @return safe rendering, or an empty string when there are no diagnostics
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    public String render(@NotNull final XiniRender options) {
        return DiagnosticView.render(this.diagnostics, this.plan, this.humanBlocks,
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Returns the loaded configuration when successful.
     *
     * @return loaded configuration, or {@code null} on failure
     */
    @Nullable
    public XiniConfig configOrNull() {
        return this.config;
    }

    /**
     * Returns the loaded configuration or throws a new load exception.
     *
     * @return loaded configuration
     * @throws XiniLoadException if loading failed
     */
    @NotNull
    public XiniConfig configOrThrow() {
        if (this.config != null) {
            return this.config;
        }
        throw Exceptions.copy(Objects.requireNonNull(this.failure, "failure"));
    }

    /**
     * Returns the loaded configuration for a result already checked with {@link #hasErrors()}.
     *
     * @return loaded configuration
     * @throws IllegalStateException if loading failed
     */
    @NotNull
    public XiniConfig config() {
        if (this.config == null) {
            throw new IllegalStateException("the load result has errors");
        }
        return this.config;
    }

    /**
     * Returns status and diagnostic count without configuration values.
     *
     * @return stable content-free result summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniLoadResult[" + (this.hasErrors() ? "failed" : "loaded") + ", " + this.diagnostics.size()
                + (this.diagnostics.size() == 1 ? " diagnostic]" : " diagnostics]");
    }
}
