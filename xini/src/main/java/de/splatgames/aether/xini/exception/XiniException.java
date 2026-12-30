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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Represents a failed throwing operation of the XINI configuration API.
 *
 * <p>The stable {@link #code()} identifies the condition. {@link #summary()} is one compact line. The eager inherited
 * message starts with that summary and contains at most five safely rendered error blocks. Message wording and layout
 * are not stable API; applications branch on the code or a concrete exception type.
 *
 * <h2>Handling an access failure</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeMissingKey :
 * try {
 *     config.getString("server.prot");
 *     return List.of("present");
 * } catch (final XiniMissingKeyException exception) {
 *     return List.of(exception.code(), exception.suggestion() == null ? "" : exception.suggestion());
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Rendering</h2>
 * {@link #render()} is deterministic plain output. {@link #render(XiniRender)} can request terminal presentation but
 * cannot weaken source redaction. After deserialization a transient live rendering plan is unavailable, so both forms
 * use the stored plain blocks.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeRenderDiagnostics :
 * final XiniLoadResult result = Xini.tryLoad(file);
 * return result.hasErrors() ? result.render(XiniRender.plain().withMaxDiagnostics(3)) : "";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Exceptions are immutable after construction. As with other exceptions, an instance is intended to describe one
 * failed operation rather than coordinate concurrent work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public abstract class XiniException extends RuntimeException {

    static {
        Exceptions.register(new ExceptionCalls());
    }

    /**
     * Serialization version for the initial exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stable code of the first error.
     */
    @NotNull
    private final String code;

    /**
     * Compact first-error line.
     */
    @NotNull
    private final String summary;

    /**
     * Serializable facade diagnostics in report order.
     *
     * <p>Every element is a {@link DiagnosticView}; the interface type keeps storage aligned with the public accessor.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final List<XiniDiagnostic> diagnostics;

    /**
     * Live rendering plan, absent after deserialization.
     */
    @Nullable
    private final transient RenderPlan plan;

    /**
     * Whether retained blocks use the human renderer's blank-line separator.
     */
    private final boolean humanBlocks;

    /**
     * Creates one API exception from an internal failure value.
     *
     * @param failure complete safe failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    XiniException(@NotNull final Failure failure) {
        super(Objects.requireNonNull(failure, "failure").message());
        this.code = failure.code();
        this.summary = failure.summary();
        this.diagnostics = DiagnosticView.views(failure.shown());
        this.plan = failure.plan();
        this.humanBlocks = this.plan.mode() == RenderPlan.Mode.HUMAN;
    }

    /**
     * Copies the immutable public state of another exception.
     *
     * @param source exception whose state is copied
     * @throws NullPointerException if {@code source} is {@code null}
     */
    XiniException(@NotNull final XiniException source) {
        super(Objects.requireNonNull(source, "source").getMessage());
        this.code = source.code;
        this.summary = source.summary;
        this.diagnostics = source.diagnostics;
        this.plan = source.plan;
        this.humanBlocks = source.humanBlocks;
    }

    /**
     * Returns the stable code of the first error.
     *
     * @return an identifier such as {@code XINI5000}
     */
    @NotNull
    public final String code() {
        return this.code;
    }

    /**
     * Returns the first rendered error as one line.
     *
     * @return a line without a line terminator
     */
    @NotNull
    public final String summary() {
        return this.summary;
    }

    /**
     * Returns every diagnostic behind this failure in report order.
     *
     * @return immutable diagnostics, including warnings and notes
     */
    @NotNull
    @Unmodifiable
    public final List<XiniDiagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Renders every diagnostic with deterministic plain options.
     *
     * @return safe rendering without a trailing line feed
     */
    @NotNull
    public final String render() {
        return this.render(XiniRender.plain());
    }

    /**
     * Renders a bounded diagnostic prefix with the requested presentation.
     *
     * <p>The only bound is {@link XiniRender#maxDiagnostics()}. Unlike the rendering of a result type, the text is not
     * cut at a fixed length, so that a report of many load errors stays complete; {@link #getMessage()} is bounded.
     *
     * @param options immutable rendering options
     * @return safe rendering without a trailing line feed
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    public final String render(@NotNull final XiniRender options) {
        return DiagnosticView.render(this.diagnostics, this.plan, this.humanBlocks,
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Returns whether stored blocks use human-layout separation for package peers.
     *
     * @return whether serialized blocks have blank lines between diagnostics
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public final boolean humanBlocks() {
        return this.humanBlocks;
    }

    /**
     * Reports whether retained blocks were separated by the human renderer, for the results that copy this state.
     *
     * @return whether stored blocks use blank-line separators
     * @since 0.2.0
     */
    final boolean separatesHumanBlocks() {
        return this.humanBlocks;
    }

    /**
     * Returns the live rendering plan for package peers.
     *
     * @return live plan, or {@code null} after deserialization
     */
    @Nullable
    final RenderPlan plan() {
        return this.plan;
    }
}
