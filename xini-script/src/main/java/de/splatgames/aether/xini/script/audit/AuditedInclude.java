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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one include request of a file and what became of it.
 *
 * <p>A row exists for every {@code #include} and {@code #include?} directive in an active part of a file whose request
 * the loader handled; a directive in a branch of {@code #if} that is not taken is no row. The request is shown as it
 * was written and as the loader read it, so a backslash or an absolute path stays visible. The reason that a resolver
 * gave for a failure is never copied: it may name paths of the machine.
 *
 * <h2>Outcomes</h2>
 * <ul>
 *   <li>{@link Outcome#ENTERED}: the target was read for the first time.</li>
 *   <li>{@link Outcome#SHARED}: the target had been entered by an earlier request.</li>
 *   <li>{@link Outcome#MISSING_OPTIONAL}: an absent target of {@code #include?}, ignored without a diagnostic.</li>
 *   <li>{@link Outcome#MISSING}, {@link Outcome#DENIED}, {@link Outcome#CYCLE}: an absent target, a target outside the
 *   allowed roots, a request that closes a cycle.</li>
 *   <li>{@link Outcome#FAILED}: any other failure; {@link #failure()} names it.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param includer the file that contains the directive
 * @param offset UTF-16 offset of the directive in the includer
 * @param line one-based line of the directive
 * @param column one-based column of the directive, in code points
 * @param written the request as it was written, without quotes
 * @param request the request that the loader passed to the resolver
 * @param optional whether the directive is {@code #include?}
 * @param outcome what became of the request
 * @param target the file that the request named, or {@code null} when none was found
 * @param failure the reason of an {@link Outcome#FAILED} row, {@code null} for every other outcome
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AuditedFile
 */
@ApiStatus.Experimental
public record AuditedInclude(@NotNull ResourceId includer,
                             int offset,
                             int line,
                             int column,
                             @NotNull String written,
                             @NotNull String request,
                             boolean optional,
                             @NotNull Outcome outcome,
                             @Nullable ResourceId target,
                             @Nullable IncludeEdgeInfo.Failure failure) {

    /**
     * Validates the row.
     *
     * @throws NullPointerException if a component other than {@code target} or {@code failure} is {@code null}
     * @throws IllegalArgumentException if the offset is negative, the line or the column is below one, or
     *         {@code failure} is present for another outcome than {@link Outcome#FAILED} or missing for it
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditedInclude {
        Objects.requireNonNull(includer, "includer");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(outcome, "outcome");
        AuditRows.requirePosition(offset, line, column);
        if ((outcome == Outcome.FAILED) != (failure != null)) {
            throw new IllegalArgumentException("a failure belongs to the outcome FAILED and only to it");
        }
    }

    /**
     * Compares the components.
     *
     * @param other the other object
     * @return {@code true} for an include row with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AuditedInclude that && this.includer.equals(that.includer)
                && this.offset == that.offset && this.line == that.line && this.column == that.column
                && this.written.equals(that.written) && this.request.equals(that.request)
                && this.optional == that.optional && this.outcome == that.outcome
                && Objects.equals(this.target, that.target) && this.failure == that.failure;
    }

    /**
     * Hashes the components, the enumerations by their ordinal.
     *
     * @return a hash that is equal in every run for equal rows
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.includer.hashCode();
        result = 31 * result + this.offset;
        result = 31 * result + this.line;
        result = 31 * result + this.column;
        result = 31 * result + this.written.hashCode();
        result = 31 * result + this.request.hashCode();
        result = 31 * result + Boolean.hashCode(this.optional);
        result = 31 * result + this.outcome.ordinal();
        result = 31 * result + Objects.hashCode(this.target);
        return 31 * result + (this.failure == null ? -1 : this.failure.ordinal());
    }

    /**
     * Returns the includer, the position, the request and the outcome.
     *
     * <p>The request as written and as resolved are quoted and escaped as in the rendering of the report, so a control
     * character or a line break in them cannot forge a line of a log.
     *
     * @return a diagnostic description
     */
    @NotNull
    @Override
    public String toString() {
        return "AuditedInclude[" + this.includer + "@" + this.line + ":" + this.column + ", written="
                + AuditRender.quote(new StringBuilder(), this.written) + ", request="
                + AuditRender.quote(new StringBuilder(), this.request) + ", optional=" + this.optional + ", outcome="
                + this.outcome + (this.target == null ? "" : ", target=" + this.target)
                + (this.failure == null ? "" : ", failure=" + this.failure) + "]";
    }

    /**
     * Classifies what became of an include request.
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
         * The target was read, parsed and entered for the first time.
         */
        ENTERED,
        /**
         * The target had been entered by an earlier request and is shared.
         */
        SHARED,
        /**
         * The target of an optional request is absent and was ignored.
         */
        MISSING_OPTIONAL,
        /**
         * The target of a mandatory request is absent.
         */
        MISSING,
        /**
         * The target lies outside the roots that the resolver allows.
         */
        DENIED,
        /**
         * The request closes an include cycle.
         */
        CYCLE,
        /**
         * The request failed for another reason, which {@link AuditedInclude#failure()} names.
         */
        FAILED
    }
}
