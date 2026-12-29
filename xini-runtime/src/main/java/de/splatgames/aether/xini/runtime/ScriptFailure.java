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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one failed script run without throwing through the executor boundary.
 *
 * <p>The diagnostic is the complete structured failure intended for trusted processing. A key chain is ordered from the
 * outermost requested key to the innermost computed key. A returned error may carry its error value and is not a trap.
 * Optional causes are retained for trusted host inspection, excluded from value equality and never rendered by
 * {@link #toString()}.
 *
 * <h2>Redaction</h2>
 * {@link #redacted()} replaces the headline with the code summary, retains severity, keeps only the primary span and
 * guest trace, masks an error value, and removes the cause, notes, help, suggestions, secondary labels and other
 * diagnostic metadata. The class name of the cause stays, because no script has an influence on it. Subsequent value or
 * cause copies retain that protection. The resulting failure is safe for views that must not expose a secret script's
 * text. Redaction is idempotent.
 *
 * <h2>Failure policy</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=failureKinds :
 * final boolean memoised = ScriptFailure.Kind.of(XiniRuntimeCodes.DEADLINE)
 *         .isMemoisable();
 * return memoised;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe as far as their optional cause is safe to share. Accessors return immutable
 * collections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptOutcome.Trapped
 */
@ApiStatus.Experimental
public final class ScriptFailure {

    /**
     * Maximum number of computed-key paths retained in a failure chain.
     */
    private static final int MAX_KEY_CHAIN = 1_024;

    /**
     * Broad category controlling retry and memoisation policy.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * A deterministic language value trap.
         */
        TRAP,
        /**
         * A host function threw while guest code invoked it.
         */
        HOST_FUNCTION,
        /**
         * The deterministic step limit was exceeded.
         */
        STEP_LIMIT,
        /**
         * The deterministic guest call-depth limit was exceeded.
         */
        DEPTH_LIMIT,
        /**
         * A deterministic allocation or value-length limit was exceeded.
         */
        ALLOCATION_LIMIT,
        /**
         * The deterministic output limit was exceeded.
         */
        OUTPUT_LIMIT,
        /**
         * The elapsed-time backstop expired.
         */
        DEADLINE,
        /**
         * Evaluation was cancelled.
         */
        CANCELLED,
        /**
         * The native Java stack was exhausted.
         */
        NATIVE_STACK,
        /**
         * Guest code did not respond to cancellation.
         */
        UNRESPONSIVE,
        /**
         * An internal evaluator defect escaped the run.
         */
        INTERNAL,
        /**
         * An external executor or worker failed.
         */
        EXECUTOR,
        /**
         * A configuration check failed during load or transaction validation.
         */
        CHECK_FAILED,
        /**
         * A mutating function's key write was refused.
         */
        WRITE_REFUSED,
        /**
         * A call of a mutating function was refused before it ran, because the host does not grant every key that it
         * can write. Its code is that of a refused write; only {@link ScriptFailure#writeNotGranted(Diagnostic)}
         * creates it.
         */
        WRITE_NOT_GRANTED,
        /**
         * A function returned the error branch of its declared result.
         */
        RETURNED_ERROR;

        /**
         * Reports whether an unchanged configuration may cache the failed outcome.
         *
         * <p>A trap and a failure of a host function repeat under every request. A step, depth, allocation or output
         * limit does not: the next request may run under other limits, so such a failure is run again.
         *
         * @return {@code true} for deterministic traps and failures of host functions
         */
        @Contract(pure = true)
        public boolean isMemoisable() {
            return switch (this) {
                case TRAP, HOST_FUNCTION -> true;
                case STEP_LIMIT, DEPTH_LIMIT, ALLOCATION_LIMIT, OUTPUT_LIMIT, DEADLINE, CANCELLED, NATIVE_STACK,
                        UNRESPONSIVE, INTERNAL, EXECUTOR, CHECK_FAILED, WRITE_REFUSED,
                        WRITE_NOT_GRANTED, RETURNED_ERROR -> false;
            };
        }

        /**
         * Classifies one XINI diagnostic declaration for a failed run.
         *
         * <p>Runtime declarations have fixed mappings. Any other declaration from the same XINI code space represents
         * an executor-layer failure. A framework declaration is rejected because a framework code is never the primary
         * code of a user-visible XINI failure. The load-time constant diagnostic is not a failure of one run.
         *
         * @param code diagnostic declaration to classify
         * @return the failure category
         * @throws NullPointerException if {@code code} is {@code null}
         * @throws IllegalArgumentException if {@code code} belongs to another code space or is load-time only
         */
        @NotNull
        @Contract(pure = true)
        @SuppressWarnings("ReferenceEquality")
        public static Kind of(@NotNull final CodeDeclaration code) {
            Objects.requireNonNull(code, "code");
            if (XiniRuntimeCodes.INTEGER_OVERFLOW.space() != code.space()) {
                throw new IllegalArgumentException("a framework code is never the primary code: " + code.id());
            }
            if (!(code instanceof final XiniRuntimeCodes runtimeCode)) {
                return EXECUTOR;
            }
            return switch (runtimeCode) {
                case INTEGER_OVERFLOW, DIVISION_BY_ZERO, SHIFT_OUT_OF_RANGE, INDEX_OUT_OF_RANGE, KEY_NOT_IN_MAP,
                        CONVERSION_FAILED, ABSENT_VALUE, UNHANDLED_ERROR, EXPLICIT_FAILURE, EVALUATION_CYCLE,
                        SCRIPT_DENIED, SECRET_READ -> TRAP;
                case HOST_FUNCTION_FAILED -> HOST_FUNCTION;
                case STEP_LIMIT -> STEP_LIMIT;
                case CALL_DEPTH_LIMIT -> DEPTH_LIMIT;
                case ALLOCATION_LIMIT -> ALLOCATION_LIMIT;
                case OUTPUT_LIMIT -> OUTPUT_LIMIT;
                case DEADLINE -> DEADLINE;
                case CANCELLED -> CANCELLED;
                case NATIVE_STACK_EXHAUSTED -> NATIVE_STACK;
                case WRITE_REFUSED -> WRITE_REFUSED;
                case CHECK_FAILED -> CHECK_FAILED;
                case UNRESPONSIVE -> UNRESPONSIVE;
                case RETURNED_ERROR -> RETURNED_ERROR;
                case INTERNAL_FAILURE -> INTERNAL;
                case HELD_UP -> EXECUTOR;
                case CONSTANT_FAILED -> throw new IllegalArgumentException(
                        "a load-time constant diagnostic is not a run failure: " + runtimeCode.id());
            };
        }
    }

    /**
     * Category derived from the code.
     */
    @NotNull
    private final Kind kind;

    /**
     * Primary XINI declaration.
     */
    @NotNull
    private final CodeDeclaration code;

    /**
     * Structured diagnostic carrying locations and guest frames.
     */
    @NotNull
    private final Diagnostic diagnostic;

    /**
     * Outermost-first computed-key chain.
     */
    @NotNull
    private final List<XiniPath> keyChain;

    /**
     * Optional returned error value.
     */
    @Nullable
    private final XiniValue errorValue;

    /**
     * Optional trusted host cause excluded from value semantics.
     */
    @Nullable
    private final Throwable cause;

    /**
     * Class name of the cause, which survives redaction and is excluded from value semantics.
     */
    @Nullable
    private final String causeType;

    /**
     * Whether the diagnostic and value have been redacted.
     */
    private final boolean redacted;

    /**
     * Stores complete immutable failure state.
     *
     * @param kind failure category
     * @param code primary declaration
     * @param diagnostic structured diagnostic
     * @param keyChain outermost-first key chain
     * @param errorValue optional returned error
     * @param cause optional host cause
     * @param causeType class name of the cause, also of one that is withheld
     * @param redacted redaction flag
     * @throws NullPointerException if {@code kind}, {@code code}, {@code diagnostic} or {@code keyChain} is
     *         {@code null}
     */
    private ScriptFailure(@NotNull final Kind kind, @NotNull final CodeDeclaration code,
                          @NotNull final Diagnostic diagnostic, @NotNull final List<XiniPath> keyChain,
                          @Nullable final XiniValue errorValue, @Nullable final Throwable cause,
                          @Nullable final String causeType, final boolean redacted) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.code = Objects.requireNonNull(code, "code");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.keyChain = Objects.requireNonNull(keyChain, "keyChain");
        this.errorValue = errorValue;
        this.cause = cause;
        this.causeType = causeType;
        this.redacted = redacted;
    }

    /**
     * Creates a failure from a matching XINI declaration and diagnostic.
     *
     * @param code primary declaration
     * @param diagnostic structured diagnostic whose code is the same declaration instance
     * @return a new failure without key chain, error value or cause
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the diagnostic carries another code or the code cannot classify a run failure
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public static ScriptFailure of(@NotNull final CodeDeclaration code, @NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (diagnostic.code() != code) {
            throw new IllegalArgumentException("diagnostic code must be the supplied declaration");
        }
        return new ScriptFailure(Kind.of(code), code, diagnostic, List.of(), null, null, null, false);
    }

    /**
     * Creates the failure of a call of a mutating function that the host does not let write every key it can write.
     *
     * <p>The code is {@code XINI3021}, as for a write that is refused while the function runs, but the kind is
     * {@link Kind#WRITE_NOT_GRANTED}: nothing of the function ran, and a host tells a missing grant from a key that
     * cannot be written by the kind.
     *
     * @param diagnostic structured diagnostic with the code {@code XINI3021}
     * @return failure of kind {@link Kind#WRITE_NOT_GRANTED}
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalArgumentException if the diagnostic has another code
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public static ScriptFailure writeNotGranted(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (diagnostic.code() != XiniRuntimeCodes.WRITE_REFUSED) {
            throw new IllegalArgumentException("a refused grant carries the code of a refused write");
        }
        return new ScriptFailure(Kind.WRITE_NOT_GRANTED, XiniRuntimeCodes.WRITE_REFUSED, diagnostic, List.of(), null,
                null, null, false);
    }

    /**
     * Returns a copy with an outermost-first computed-key chain.
     *
     * <p>The input size is checked before copying. At most 1,024 entries are retained.
     *
     * @param chain paths from the requested key to the innermost computed key
     * @return a new failure with an immutable chain snapshot
     * @throws NullPointerException if {@code chain} or an element is {@code null}
     * @throws IllegalArgumentException if the input contains more than 1,024 paths
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptFailure withKeyChain(@NotNull final List<XiniPath> chain) {
        Objects.requireNonNull(chain, "chain");
        if (chain.size() > MAX_KEY_CHAIN) {
            throw new IllegalArgumentException("keyChain must contain at most 1024 paths: " + chain.size());
        }
        final List<XiniPath> copied = new ArrayList<>(chain.size());
        int index = 0;
        for (final XiniPath path : chain) {
            if (index >= MAX_KEY_CHAIN) {
                throw new IllegalArgumentException("keyChain must contain at most 1024 paths");
            }
            copied.add(Objects.requireNonNull(path, "chain[" + index + "]"));
            index++;
        }
        return new ScriptFailure(this.kind, this.code, this.diagnostic, List.copyOf(copied), this.errorValue,
                this.cause, this.causeType, this.redacted);
    }

    /**
     * Returns a copy with the error branch of a declared function result.
     *
     * <p>A non-null value added after {@link #redacted()} remains masked, so a later copy cannot restore a payload.
     *
     * @param error returned error value, or {@code null} to clear it
     * @return a new failure with the requested error value, masked when already redacted
     * @throws IllegalArgumentException if a non-null value is supplied for a kind other than
     *         {@link Kind#RETURNED_ERROR}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptFailure withErrorValue(@Nullable final XiniValue error) {
        if (error != null && this.kind != Kind.RETURNED_ERROR) {
            throw new IllegalArgumentException("an error value belongs only to RETURNED_ERROR");
        }
        final XiniValue retained = this.redacted && error != null ? XiniValue.secret(error) : error;
        return new ScriptFailure(this.kind, this.code, this.diagnostic, this.keyChain, retained, this.cause,
                this.causeType, this.redacted);
    }

    /**
     * Returns a copy with an optional trusted host cause.
     *
     * <p>A redacted failure always drops the supplied cause so its protected state cannot be reversed by a later copy.
     * It remembers the class name all the same, see {@link #causeType()}.
     *
     * @param cause host cause, or {@code null} to clear it
     * @return a new failure with the requested cause, or no cause when already redacted
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptFailure withCause(@Nullable final Throwable cause) {
        final Throwable retained = this.redacted ? null : cause;
        return new ScriptFailure(this.kind, this.code, this.diagnostic, this.keyChain, this.errorValue, retained,
                cause == null ? null : cause.getClass().getName(), this.redacted);
    }

    /**
     * Returns a copy that remembers the class name of a cause the caller no longer holds.
     *
     * @param causeType class name of the cause, or {@code null}
     * @return a new failure with the requested class name, which {@link #causeType()} reports
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptFailure withCauseType(@Nullable final String causeType) {
        return new ScriptFailure(this.kind, this.code, this.diagnostic, this.keyChain, this.errorValue, this.cause,
                causeType, this.redacted);
    }

    /**
     * Returns a copy safe for views of a secret script failure.
     *
     * <p>The copy retains diagnostic severity, primary span and trace while replacing all value-bearing detail with the
     * code summary or a mask.
     *
     * @return this instance when already redacted, otherwise a redacted immutable copy
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("CheckReturnValue")
    public ScriptFailure redacted() {
        if (this.redacted) {
            return this;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(this.diagnostic.severity(),
                        Message.text(this.code.summary()))
                .code(this.code);
        final Span primary = this.diagnostic.anchorSpan();
        if (primary != null) {
            builder.primary(primary, null);
        }
        for (final TraceFrame frame : this.diagnostic.trace()) {
            builder.trace(frame);
        }
        final XiniValue masked = this.errorValue == null ? null : XiniValue.secret(this.errorValue);
        return new ScriptFailure(this.kind, this.code, builder.build(), this.keyChain, masked, null,
                this.causeType, true);
    }

    /**
     * Returns the broad failure category.
     *
     * @return the category derived from the primary code
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the primary XINI code declaration.
     *
     * @return the declaration supplied at construction
     */
    @NotNull
    public CodeDeclaration code() {
        return this.code;
    }

    /**
     * Returns the structured failure diagnostic.
     *
     * @return the immutable diagnostic
     */
    @NotNull
    public Diagnostic diagnostic() {
        return this.diagnostic;
    }

    /**
     * Returns the unsanitized plain diagnostic headline.
     *
     * <p>A caller exposing failures of secret scripts uses {@link #redacted()} first.
     *
     * @return the diagnostic message rendered without terminal styling
     */
    @NotNull
    public String message() {
        return this.diagnostic.message().toPlainString();
    }

    /**
     * Returns the computed-key chain from outermost to innermost.
     *
     * @return the immutable chain, empty when no key was involved
     */
    @NotNull
    public @Unmodifiable List<XiniPath> keyChain() {
        return this.keyChain;
    }

    /**
     * Returns plain guest-frame descriptions in innermost-first order.
     *
     * @return a new unmodifiable list of descriptions
     */
    @NotNull
    public @Unmodifiable List<String> guestStack() {
        final List<String> descriptions = new ArrayList<>(this.diagnostic.trace().size());
        for (final TraceFrame frame : this.diagnostic.trace()) {
            descriptions.add(frame.description().toPlainString());
        }
        return List.copyOf(descriptions);
    }

    /**
     * Returns the error branch of a declared function result.
     *
     * @return the error value, possibly masked after redaction, or {@code null}
     */
    @Nullable
    public XiniValue errorValue() {
        return this.errorValue;
    }

    /**
     * Returns the trusted host cause.
     *
     * @return the cause, or {@code null}; always {@code null} after redaction
     */
    @Nullable
    public Throwable cause() {
        return this.cause;
    }

    /**
     * Returns the class name of the host cause, also when the cause itself is withheld.
     *
     * <p>The name comes from the code of the host or of a library. No script defines classes, so it shows nothing a
     * script contains or computes, and it stays after {@link #redacted()}. It belongs to neither the diagnostic nor
     * {@link #toString()} and is excluded from value equality.
     *
     * @return the binary name of the class, or {@code null} without a cause
     */
    @Nullable
    public String causeType() {
        return this.causeType;
    }

    /**
     * Reports whether value-bearing and diagnostic detail has been redacted.
     *
     * @return the redaction flag
     */
    public boolean isRedacted() {
        return this.redacted;
    }

    /**
     * Compares every semantic field except the optional cause.
     *
     * @param other value to compare
     * @return whether both failures have equal observable state
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptFailure that && this.kind == that.kind
                && this.code.equals(that.code) && this.diagnostic.equals(that.diagnostic)
                && this.keyChain.equals(that.keyChain) && Objects.equals(this.errorValue, that.errorValue)
                && this.redacted == that.redacted);
    }

    /**
     * Hashes every semantic field except the optional cause.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.kind.name().hashCode();
        result = 31 * result + this.code.id().hashCode();
        result = 31 * result + this.diagnostic.hashCode();
        result = 31 * result + this.keyChain.hashCode();
        result = 31 * result + Objects.hashCode(this.errorValue);
        return 31 * result + Boolean.hashCode(this.redacted);
    }

    /**
     * Returns the code, category and stable summary without causes, values, arguments or key paths.
     *
     * @return the value-free failure summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptFailure[" + this.code.id() + ' ' + this.kind + ": " + this.code.summary() + ']';
    }
}
