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

package de.splatgames.aether.xini.model.value;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the immutable result of inferring one parsed value view.
 *
 * <p>A result distinguishes a constructed value, a model rejection, syntax already rejected by the frontend, and a
 * view form unknown to this inference version. Findings use absolute UTF-16 offsets in the source file. A bare result
 * retains its context-free literal classification even when malformed UTF-16 prevents construction of text.
 *
 * <p>Instances are immutable and thread-safe. The bounded description omits source text, classified values and finding
 * payloads so it is safe before the caller knows whether the containing key is secret.
 *
 * <h2>Inspecting findings</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inferFindings :
 * final InferredValue inferred = CompositeExamples.infer("tags = [alpha, \"b\"]");
 * final ValueFinding finding = inferred.findings().getFirst();
 * return List.of(inferred.status(), finding.kind(), finding.start(), finding.end());
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueInference
 */
@ApiStatus.Experimental
public final class InferredValue {

    /**
     * Names the parsed source form independently of inference success.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * Unquoted bare text or literal.
         */
        BARE,
        /**
         * Escaped one-line string.
         */
        STRING,
        /**
         * Raw one-line string.
         */
        RAW_STRING,
        /**
         * Escaped text block.
         */
        TEXT_BLOCK,
        /**
         * Raw text block.
         */
        RAW_TEXT_BLOCK,
        /**
         * Homogeneous list.
         */
        LIST,
        /**
         * Homogeneous string-keyed map.
         */
        MAP,
        /**
         * View form not understood by this inference version.
         */
        UNKNOWN
    }

    /**
     * Names the terminal result category.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Status {
        /**
         * A typed value was constructed and findings are lints only.
         */
        VALUE,
        /**
         * The model rejected the value and supplied an error finding or a deferred-unit failure.
         */
        REJECTED,
        /**
         * The frontend already rejected damaged syntax.
         */
        SYNTAX,
        /**
         * The view form or required token is not supported.
         */
        UNSUPPORTED
    }

    /**
     * Parsed source form.
     */
    @NotNull
    private final Form form;
    /**
     * Terminal status.
     */
    @NotNull
    private final Status status;
    /**
     * Constructed value, present exactly for a value status.
     */
    @Nullable
    private final XiniValue value;
    /**
     * Bare literal classification, present exactly for a bare form.
     */
    @Nullable
    private final ClassifiedLiteral literal;
    /**
     * Immutable source-ordered findings.
     */
    @NotNull
    private final List<ValueFinding> findings;
    /**
     * Whether at least one complete unit-shaped element needs declared-type interpretation.
     */
    private final boolean hasDeferredUnits;
    /**
     * Immutable source-ordered failures produced while interpreting deferred elements.
     */
    @NotNull
    private final List<ElementConformance> elementFailures;
    /**
     * Whether further findings were dropped at the inference cap.
     */
    private final boolean findingsTruncated;
    /**
     * Number of inspected value nodes.
     */
    private final long steps;

    /**
     * Stores one validated inference result.
     *
     * @param form parsed source form
     * @param status terminal status
     * @param value constructed value, or {@code null}
     * @param literal bare classification, or {@code null}
     * @param findings absolute source findings in ascending order
     * @param findingsTruncated whether further findings were dropped
     * @param steps inspected value-node count, including the root
     * @throws NullPointerException if {@code form}, {@code status}, {@code findings}, or a finding is {@code null}
     * @throws IllegalArgumentException if the properties do not match their status or {@code steps} is below one
     */
    InferredValue(@NotNull final Form form, @NotNull final Status status, @Nullable final XiniValue value,
                  @Nullable final ClassifiedLiteral literal, @NotNull final List<ValueFinding> findings,
                  final boolean findingsTruncated, final long steps) {
        this(form, status, value, literal, findings, false, List.of(), findingsTruncated, steps);
    }

    /**
     * Stores one validated inference result including deferred-unit facts.
     *
     * @param form parsed source form
     * @param status terminal status
     * @param value constructed value, or {@code null}
     * @param literal bare classification, or {@code null}
     * @param findings absolute source findings in ascending order
     * @param hasDeferredUnits whether any unit-shaped element was deferred
     * @param elementFailures source-ordered deferred element failures
     * @param findingsTruncated whether further findings were dropped
     * @param steps inspected value-node count, including the root
     * @throws NullPointerException if a required argument or collection element is {@code null}
     * @throws IllegalArgumentException if the properties do not match their status or {@code steps} is below one
     */
    InferredValue(@NotNull final Form form, @NotNull final Status status, @Nullable final XiniValue value,
                  @Nullable final ClassifiedLiteral literal, @NotNull final List<ValueFinding> findings,
                  final boolean hasDeferredUnits, @NotNull final List<ElementConformance> elementFailures,
                  final boolean findingsTruncated, final long steps) {
        this.form = Objects.requireNonNull(form, "form");
        this.status = Objects.requireNonNull(status, "status");
        this.value = value;
        this.literal = literal;
        this.findings = List.copyOf(Objects.requireNonNull(findings, "findings"));
        this.hasDeferredUnits = hasDeferredUnits;
        this.elementFailures = List.copyOf(Objects.requireNonNull(elementFailures, "elementFailures"));
        this.findingsTruncated = findingsTruncated;
        this.steps = steps;
        if ((status == Status.VALUE) != (value != null)) {
            throw new IllegalArgumentException("a value is present exactly for VALUE");
        }
        if ((form == Form.BARE) != (literal != null)) {
            throw new IllegalArgumentException("a literal classification is present exactly for BARE");
        }
        if (steps < 1) {
            throw new IllegalArgumentException("steps must be at least one");
        }
        if (value instanceof XiniValue.Script || value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("inference cannot expose script or secret values");
        }
        final boolean hasOrdinaryError = this.findings.stream().anyMatch(finding ->
                finding.isError() && finding.kind() != ValueFinding.Kind.INTERPOLATION_ESCAPE);
        if (status == Status.VALUE && this.findings.stream().anyMatch(ValueFinding::isError)) {
            throw new IllegalArgumentException("VALUE findings must be lints");
        }
        if (status == Status.REJECTED && !hasOrdinaryError
                && this.elementFailures.isEmpty() && !hasDeferredUnits) {
            throw new IllegalArgumentException("REJECTED needs a finding or deferred-unit failure");
        }
        if (status == Status.VALUE && !this.elementFailures.isEmpty()) {
            throw new IllegalArgumentException("VALUE cannot carry element failures");
        }
        if (!hasDeferredUnits && !this.elementFailures.isEmpty()) {
            throw new IllegalArgumentException("element failures require deferred units");
        }
        if (this.elementFailures.size() > ValueInference.MAX_FINDINGS) {
            throw new IllegalArgumentException("too many element failures");
        }
        if ((status == Status.SYNTAX || status == Status.UNSUPPORTED) && hasOrdinaryError) {
            throw new IllegalArgumentException(status + " cannot carry a model rejection finding");
        }
        int previousStart = -1;
        for (final ValueFinding finding : this.findings) {
            if (finding.start() < previousStart) {
                throw new IllegalArgumentException("findings are not in ascending source order");
            }
            previousStart = finding.start();
        }
        previousStart = -1;
        for (final ElementConformance failure : this.elementFailures) {
            if (failure.start() < previousStart) {
                throw new IllegalArgumentException("element failures are not in ascending source order");
            }
            previousStart = failure.start();
        }
    }

    /**
     * Returns the parsed source form.
     *
     * @return source form, including {@link Form#UNKNOWN} for an unsupported view
     */
    @NotNull
    @Contract(pure = true)
    public Form form() {
        return this.form;
    }

    /**
     * Returns the terminal inference category.
     *
     * @return value, rejection, syntax, or unsupported status
     */
    @NotNull
    @Contract(pure = true)
    public Status status() {
        return this.status;
    }

    /**
     * Reports whether a typed value was constructed.
     *
     * @return whether {@link #status()} is {@link Status#VALUE}
     */
    @Contract(pure = true)
    public boolean hasValue() {
        return this.status == Status.VALUE;
    }

    /**
     * Returns the constructed value after successful inference.
     *
     * @return typed value, or {@code null} for every non-value status
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue value() {
        return this.value;
    }

    /**
     * Returns context-free classification for a bare source form.
     *
     * @return bare classification, or {@code null} for every other form
     */
    @Nullable
    @Contract(pure = true)
    public ClassifiedLiteral literal() {
        return this.literal;
    }

    /**
     * Returns source findings in deterministic ascending order.
     *
     * @return immutable absolute-offset findings
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ValueFinding> findings() {
        return this.findings;
    }

    /**
     * Reports whether composite inference encountered at least one complete unit-shaped element.
     *
     * <p>The flag remains true when the bounded finding list omits every corresponding
     * {@link ValueFinding.Kind#UNIT_ELEMENT} observation. A context-free inference defers those elements to a
     * path-level declared type; a declared inference may instead produce quantities or {@link #elementFailures()}.
     *
     * @return whether at least one element required declared quantity interpretation
     */
    @Contract(pure = true)
    public boolean hasDeferredUnits() {
        return this.hasDeferredUnits;
    }

    /**
     * Returns deferred element conformance failures in source order.
     *
     * <p>The list is empty for context-free inference and for every inference without a failed unit-shaped element. At
     * most {@link ValueInference#MAX_FINDINGS} failures are retained.
     *
     * @return immutable positioned failure list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ElementConformance> elementFailures() {
        return this.elementFailures;
    }

    /**
     * Reports whether further findings were omitted after the fixed cap.
     *
     * @return whether inference observed more findings than it retained
     */
    @Contract(pure = true)
    public boolean findingsTruncated() {
        return this.findingsTruncated;
    }

    /**
     * Returns the number of value nodes inspected across the inference walk.
     *
     * @return positive count including the root value node
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Long.MAX_VALUE) long steps() {
        return this.steps;
    }

    /**
     * Compares every result property structurally.
     *
     * @param other candidate object
     * @return whether all result properties are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof InferredValue inferred)) {
            return false;
        }
        return this.form == inferred.form && this.status == inferred.status
                && Objects.equals(this.value, inferred.value) && Objects.equals(this.literal, inferred.literal)
                && this.findings.equals(inferred.findings) && this.hasDeferredUnits == inferred.hasDeferredUnits
                && this.elementFailures.equals(inferred.elementFailures)
                && this.findingsTruncated == inferred.findingsTruncated && this.steps == inferred.steps;
    }

    /**
     * Hashes every result property without depending on enum identity hashes.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = this.form.name().hashCode();
        hash = 31 * hash + this.status.name().hashCode();
        hash = 31 * hash + Objects.hashCode(this.value);
        hash = 31 * hash + Objects.hashCode(this.literal);
        hash = 31 * hash + this.findings.hashCode();
        hash = 31 * hash + Boolean.hashCode(this.hasDeferredUnits);
        hash = 31 * hash + this.elementFailures.hashCode();
        hash = 31 * hash + Boolean.hashCode(this.findingsTruncated);
        return 31 * hash + Long.hashCode(this.steps);
    }

    /**
     * Returns a bounded source-text-free summary.
     *
     * @return form, status and retained finding count
     */
    @NotNull
    @Override
    public String toString() {
        return "InferredValue[form=" + this.form + ", status=" + this.status
                + ", deferredUnits=" + this.hasDeferredUnits + ", findings=" + this.findings.size()
                + ", elementFailures=" + this.elementFailures.size() + "]";
    }
}
