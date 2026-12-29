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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Mirrors one completed script outcome for isolation transport.
 *
 * <p>Only value and returned-error outcomes carry a top-level value. A trapped outcome carries a failure whose
 * diagnostic is selected from the separately transported diagnostic list. Secret trapped outcomes are irreversibly
 * redacted before construction, including their diagnostic and optional returned error payload. A value or nothing
 * outcome of a mutating call carries the keys the call wrote, in the order of their first write; the host validates
 * and commits them, the worker never does.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Read paths are copied and validated in ascending order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class WireOutcome {

    /**
     * Transported outcome variants.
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
         * A completed value.
         */
        VALUE,
        /**
         * Successful completion without a value.
         */
        NOTHING,
        /**
         * A function's declared error branch.
         */
        RETURNED_ERROR,
        /**
         * A trapped runtime failure.
         */
        TRAPPED
    }

    /**
     * Outcome variant.
     */
    @NotNull
    private final Kind kind;

    /**
     * Encoded result or returned error for value-bearing variants.
     */
    @Nullable
    private final WireValue value;

    /**
     * Trapped failure metadata.
     */
    @Nullable
    private final WireFailure failure;

    /**
     * Resource accounting.
     */
    @NotNull
    private final ScriptStats stats;

    /**
     * Ascending dynamic read set.
     */
    @NotNull
    private final List<XiniPath> reads;

    /**
     * Advisory secrecy flag.
     */
    private final boolean secret;

    /**
     * Volatile-capability flag.
     */
    private final boolean volatileResult;

    /**
     * Key writes of a mutating call, in the order of their first write.
     */
    @NotNull
    private final List<WireWrite> writes;

    /**
     * Stores one complete validated wire outcome.
     *
     * @param kind outcome variant
     * @param value optional encoded value
     * @param failure optional trapped failure
     * @param stats resource accounting
     * @param reads strictly ascending dynamic read paths
     * @param secret advisory secrecy flag
     * @param volatileResult volatility flag
     * @param writes key writes in the order of their first write
     * @throws NullPointerException if a required argument, read path or write is {@code null}
     * @throws IllegalArgumentException if optional fields do not match {@code kind}, a value is secret, elapsed time
     *         exceeds the signed nanosecond range, reads are not strictly ascending, or writes are present on another
     *         kind than value or nothing, name one path twice or exceed {@link ExecutionRequest#MAX_TARGETS}
     */
    WireOutcome(@NotNull final Kind kind, @Nullable final WireValue value, @Nullable final WireFailure failure,
                @NotNull final ScriptStats stats, @NotNull final List<XiniPath> reads, final boolean secret,
                final boolean volatileResult, @NotNull final List<WireWrite> writes) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.writes = copyWrites(writes);
        if (!this.writes.isEmpty() && kind != Kind.VALUE && kind != Kind.NOTHING) {
            throw new IllegalArgumentException("only a value or nothing outcome carries writes");
        }
        this.stats = Objects.requireNonNull(stats, "stats");
        if (this.stats.elapsed().compareTo(Duration.ofNanos(Long.MAX_VALUE)) > 0) {
            throw new IllegalArgumentException("elapsed time exceeds the wire nanosecond range");
        }
        this.reads = copyReads(reads);
        this.secret = secret;
        this.volatileResult = volatileResult;
        if (kind == Kind.VALUE || kind == Kind.RETURNED_ERROR) {
            this.value = Objects.requireNonNull(value, "value");
            if (this.value.isSecret()) {
                throw new IllegalArgumentException("an outcome value must be revealed");
            }
            if (failure != null) {
                throw new IllegalArgumentException("a value-bearing outcome cannot carry a failure");
            }
            this.failure = null;
        } else if (kind == Kind.TRAPPED) {
            if (value != null) {
                throw new IllegalArgumentException("a trapped outcome cannot carry a top-level value");
            }
            this.value = null;
            this.failure = Objects.requireNonNull(failure, "failure");
            if (secret && !this.failure.redacted()) {
                throw new IllegalArgumentException("a secret trapped outcome must carry a redacted failure");
            }
        } else {
            if (value != null || failure != null) {
                throw new IllegalArgumentException("a nothing outcome cannot carry a value or failure");
            }
            this.value = null;
            this.failure = null;
        }
    }

    /**
     * Encodes one runtime outcome.
     *
     * @param outcome runtime outcome
     * @param catalog quantity declarations of the same load
     * @param diagnostic trapped failure's index, or {@code -1} for a non-trapped outcome
     * @return immutable wire outcome
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the diagnostic index does not match the variant, or a value or a written
     *         value cannot cross the isolation boundary
     */
    @NotNull
    @Contract(value = "null, _, _ -> fail; _, null, _ -> fail; _, _, _ -> new", pure = true)
    public static WireOutcome of(@NotNull final ScriptOutcome outcome, @NotNull final QuantityCatalog catalog,
                                 @Range(from = -1, to = Integer.MAX_VALUE) final int diagnostic) {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(catalog, "catalog");
        final List<WireWrite> writes = new ArrayList<>(outcome.writes().size());
        for (final KeyWrite write : outcome.writes()) {
            final XiniValue written = write.value();
            writes.add(new WireWrite(write.path(), written == null ? null : WireValue.encode(written, catalog),
                    write.secret()));
        }
        final Kind kind;
        final WireValue value;
        final WireFailure failure;
        if (outcome instanceof final ScriptOutcome.Value completed) {
            requireNoDiagnostic(diagnostic);
            kind = Kind.VALUE;
            value = WireValue.encode(completed.value(), catalog);
            failure = null;
        } else if (outcome instanceof ScriptOutcome.Nothing) {
            requireNoDiagnostic(diagnostic);
            kind = Kind.NOTHING;
            value = null;
            failure = null;
        } else if (outcome instanceof final ScriptOutcome.ReturnedError returned) {
            requireNoDiagnostic(diagnostic);
            kind = Kind.RETURNED_ERROR;
            value = WireValue.encode(returned.error(), catalog);
            failure = null;
        } else if (outcome instanceof final ScriptOutcome.Trapped trapped) {
            if (diagnostic < 0) {
                throw new IllegalArgumentException("a trapped outcome requires a diagnostic index");
            }
            final ScriptFailure source = outcome.isSecret() ? trapped.failure().redacted() : trapped.failure();
            final XiniValue error = source.errorValue();
            kind = Kind.TRAPPED;
            value = null;
            failure = new WireFailure(source.code().id(), source.kind(), diagnostic, source.keyChain(),
                    error == null ? null : WireValue.encode(error, catalog), source.isRedacted());
        } else {
            throw new IllegalArgumentException("the script outcome kind is not supported");
        }
        return new WireOutcome(kind, value, failure, outcome.stats(), outcome.reads(), outcome.isSecret(),
                outcome.isVolatile(), writes);
    }

    /**
     * Returns the outcome variant.
     *
     * @return wire kind
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns a result or returned error value.
     *
     * @return encoded value for {@link Kind#VALUE} or {@link Kind#RETURNED_ERROR}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public WireValue value() {
        return this.value;
    }

    /**
     * Returns trapped failure metadata.
     *
     * @return failure for {@link Kind#TRAPPED}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public WireFailure failure() {
        return this.failure;
    }

    /**
     * Returns resource accounting.
     *
     * @return immutable statistics
     */
    @NotNull
    @Contract(pure = true)
    public ScriptStats stats() {
        return this.stats;
    }

    /**
     * Returns the strictly ascending dynamic read set.
     *
     * @return immutable path list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> reads() {
        return this.reads;
    }

    /**
     * Reports whether exposing the outcome may reveal a secret.
     *
     * @return advisory secrecy flag
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.secret;
    }

    /**
     * Reports whether the run used a volatile capability.
     *
     * @return volatility flag
     */
    @Contract(pure = true)
    public boolean isVolatile() {
        return this.volatileResult;
    }

    /**
     * Returns the keys a mutating call wrote.
     *
     * @return immutable writes in the order of their first write; empty for every outcome but a call's value or
     *         nothing
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<WireWrite> writes() {
        return this.writes;
    }

    /**
     * Reconstructs one runtime outcome using host-decoded diagnostics.
     *
     * <p>Writes are restored with {@link ScriptOutcome#withWrites}, so a write keeps its path, its revealed value and
     * its secret flag. Nothing is committed here.
     *
     * @param catalog quantity declarations of the same load
     * @param diagnostics immutable diagnostics from the completed worker result
     * @return reconstructed runtime outcome
     * @throws NullPointerException if an argument or diagnostic is {@code null}
     * @throws JsonDecodeException if a value cannot resolve, a failure does not match its diagnostic, or a runtime
     *         invariant rejects the outcome
     */
    @NotNull
    public ScriptOutcome toScriptOutcome(@NotNull final QuantityCatalog catalog,
                                         @NotNull final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final ScriptOutcome outcome;
        try {
            outcome = switch (this.kind) {
                case VALUE -> ScriptOutcome.value(resolveValue(catalog), this.stats);
                case NOTHING -> ScriptOutcome.nothing(this.stats);
                case RETURNED_ERROR -> ScriptOutcome.returnedError(resolveValue(catalog), this.stats);
                case TRAPPED -> ScriptOutcome.trapped(this.resolveFailure(catalog, diagnostics), this.stats);
            };
            return outcome.withWrites(this.resolveWrites(catalog)).withReads(this.reads).withSecret(this.secret)
                    .withVolatile(this.volatileResult);
        } catch (final JsonDecodeException failure) {
            throw failure;
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the outcome does not form a valid script outcome");
        }
    }

    /**
     * Resolves the transported writes into runtime writes.
     *
     * @param catalog current quantity catalog
     * @return runtime writes in transport order
     * @throws JsonDecodeException if a written value cannot resolve
     */
    @NotNull
    private List<KeyWrite> resolveWrites(@NotNull final QuantityCatalog catalog) {
        final List<KeyWrite> resolved = new ArrayList<>(this.writes.size());
        for (int index = 0; index < this.writes.size(); index++) {
            final WireWrite write = this.writes.get(index);
            final WireValue encoded = write.value();
            try {
                resolved.add(new KeyWrite(write.path(), encoded == null ? null : encoded.resolve(catalog),
                        write.secret()));
            } catch (final JsonDecodeException failure) {
                throw failure.within("value").within(Integer.toString(index)).within("writes");
            }
        }
        return resolved;
    }

    /**
     * Resolves the required top-level value and prefixes failures.
     *
     * @param catalog current quantity catalog
     * @return resolved revealed value
     * @throws JsonDecodeException if the value cannot resolve
     */
    @NotNull
    private XiniValue resolveValue(@NotNull final QuantityCatalog catalog) {
        try {
            return Objects.requireNonNull(this.value, "value").resolve(catalog);
        } catch (final JsonDecodeException failure) {
            throw failure.within("value");
        }
    }

    /**
     * Matches and rebuilds one trapped failure.
     *
     * @param catalog current quantity catalog
     * @param diagnostics host-decoded diagnostic list
     * @return reconstructed structured failure
     * @throws JsonDecodeException if the diagnostic or optional error does not match
     */
    @NotNull
    private ScriptFailure resolveFailure(@NotNull final QuantityCatalog catalog,
                                         @NotNull final List<Diagnostic> diagnostics) {
        final WireFailure wire = Objects.requireNonNull(this.failure, "failure");
        if (wire.diagnostic() >= diagnostics.size()) {
            throw failureMismatch();
        }
        final Diagnostic diagnostic = Objects.requireNonNull(diagnostics.get(wire.diagnostic()), "diagnostic");
        if (!(diagnostic.code() instanceof final CodeDeclaration declaration)
                || !declaration.id().equals(wire.code())) {
            throw failureMismatch();
        }
        final boolean notGranted = wire.kind() == ScriptFailure.Kind.WRITE_NOT_GRANTED;
        try {
            // a refused write grant shares its code with a refused write, so its kind is not the one the code gives
            final ScriptFailure.Kind expected = notGranted ? ScriptFailure.Kind.WRITE_REFUSED : wire.kind();
            if (ScriptFailure.Kind.of(declaration) != expected) {
                throw failureMismatch();
            }
        } catch (final IllegalArgumentException failureState) {
            throw failureMismatch();
        }
        ScriptFailure resolved;
        try {
            resolved = notGranted ? ScriptFailure.writeNotGranted(diagnostic)
                    : ScriptFailure.of(declaration, diagnostic);
            resolved = resolved.withKeyChain(wire.keyChain());
            if (wire.error() != null) {
                try {
                    resolved = resolved.withErrorValue(wire.error().resolve(catalog));
                } catch (final JsonDecodeException failure) {
                    throw failure.within("error").within("failure");
                }
            }
            if (wire.redacted()) {
                resolved = resolved.redacted();
            }
            return resolved;
        } catch (final JsonDecodeException failure) {
            throw failure;
        } catch (final IllegalArgumentException failure) {
            throw failureMismatch();
        }
    }

    /**
     * Creates the one fixed failure/diagnostic mismatch result.
     *
     * @return stackless decode failure at {@code /failure}
     */
    @NotNull
    private static JsonDecodeException failureMismatch() {
        return new JsonDecodeException("the failure does not match its diagnostic").within("failure");
    }

    /**
     * Requires the non-trapped diagnostic sentinel.
     *
     * @param diagnostic candidate index
     * @throws IllegalArgumentException unless the value is {@code -1}
     */
    private static void requireNoDiagnostic(final int diagnostic) {
        if (diagnostic != -1) {
            throw new IllegalArgumentException("a non-trapped outcome requires diagnostic index -1");
        }
    }

    /**
     * Copies and checks the writes of a call.
     *
     * @param values candidate writes
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if the list is too large or names one path twice
     */
    @NotNull
    private static List<WireWrite> copyWrites(@NotNull final List<WireWrite> values) {
        Objects.requireNonNull(values, "writes");
        if (values.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("writes exceed the execution-request limit");
        }
        final Set<XiniPath> paths = new HashSet<>(values.size());
        int index = 0;
        for (final WireWrite write : values) {
            Objects.requireNonNull(write, "writes[" + index + "]");
            if (!paths.add(write.path())) {
                throw new IllegalArgumentException("writes name one path twice");
            }
            index++;
        }
        return List.copyOf(values);
    }

    /**
     * Copies and checks a canonical strictly ascending read set.
     *
     * @param values candidate read paths
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if the list is too large or not strictly ascending
     */
    @NotNull
    private static List<XiniPath> copyReads(@NotNull final List<XiniPath> values) {
        Objects.requireNonNull(values, "reads");
        if (values.size() > ScriptOutcome.MAX_READS) {
            throw new IllegalArgumentException("reads exceed the script-outcome limit");
        }
        final List<XiniPath> copied = new ArrayList<>(values.size());
        XiniPath previous = null;
        int index = 0;
        for (final XiniPath path : values) {
            final XiniPath checked = Objects.requireNonNull(path, "reads[" + index + "]");
            if (previous != null && previous.compareTo(checked) >= 0) {
                throw new IllegalArgumentException("reads must be strictly ascending");
            }
            copied.add(checked);
            previous = checked;
            index++;
        }
        return List.copyOf(copied);
    }

    /**
     * Compares complete wire state.
     *
     * @param other value to compare
     * @return whether both outcomes are structurally equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final WireOutcome that)) {
            return false;
        }
        return this.secret == that.secret && this.volatileResult == that.volatileResult && this.kind == that.kind
                && Objects.equals(this.value, that.value) && Objects.equals(this.failure, that.failure)
                && this.stats.equals(that.stats) && this.reads.equals(that.reads) && this.writes.equals(that.writes);
    }

    /**
     * Hashes complete wire state while collapsing a secret outcome's value to its node count.
     *
     * @return deterministic structural hash that cannot distinguish equal-shape secret payloads
     */
    @Override
    public int hashCode() {
        final Object valueHashInput = this.secret && this.value != null ? this.value.nodeCount() : this.value;
        final int hash = Objects.hash(this.kind.name(), valueHashInput, this.failure, this.stats, this.reads,
                this.secret, this.volatileResult);
        return this.writes.isEmpty() ? hash : 31 * hash + this.writes.hashCode();
    }

    /**
     * Returns variant and shape metadata without transported values.
     *
     * @return bounded payload-free summary
     */
    @NotNull
    @Override
    public String toString() {
        final int nodes = this.value == null ? 0 : this.value.nodeCount();
        return "WireOutcome[" + this.kind + ", nodes=" + nodes + ", reads=" + this.reads.size() + ", secret="
                + this.secret + (this.writes.isEmpty() ? "" : ", writes=" + this.writes.size()) + ']';
    }
}
