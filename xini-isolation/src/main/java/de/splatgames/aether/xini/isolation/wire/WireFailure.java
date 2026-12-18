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

import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries the structured parts of one trapped script failure.
 *
 * <p>The diagnostic itself is transported by the process framework and selected by {@link #diagnostic()}. The code and
 * kind let the host verify that the selected diagnostic describes the same failure. A redacted failure may carry no
 * revealed error value. Guest frames remain attached to the transported diagnostic rather than being duplicated here.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The key chain is copied at construction.
 *
 * @param code primary {@code XINI####} or {@code AN####} code identifier
 * @param kind runtime failure category
 * @param diagnostic zero-based diagnostic index below the framework transport limit
 * @param keyChain outermost-first computed-key chain, at most 1,024 paths
 * @param error optional returned error value
 * @param redacted whether protected detail was irreversibly removed
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record WireFailure(@NotNull String code, @NotNull ScriptFailure.Kind kind, int diagnostic,
                          @NotNull @Unmodifiable List<XiniPath> keyChain, @Nullable WireValue error,
                          boolean redacted) {

    /**
     * Copies the key chain and validates code, index and redaction invariants.
     *
     * @throws NullPointerException if a required component or key-chain element is {@code null}
     * @throws IllegalArgumentException if a component violates the documented wire bounds
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WireFailure {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(kind, "kind");
        keyChain = List.copyOf(Objects.requireNonNull(keyChain, "keyChain"));
        if (!isCode(code)) {
            throw new IllegalArgumentException("code must be a XINI or Aether Nodes numeric identifier");
        }
        if (diagnostic < 0 || diagnostic >= IsolationProtocol.MAX_DIAGNOSTICS) {
            throw new IllegalArgumentException("diagnostic index is outside the isolation diagnostic limit");
        }
        if (keyChain.size() > 1_024) {
            throw new IllegalArgumentException("keyChain must contain at most 1024 paths");
        }
        if (redacted && error != null && !error.isSecret()) {
            throw new IllegalArgumentException("a redacted failure cannot carry a revealed error value");
        }
    }

    /**
     * Checks the two numeric diagnostic identifier forms without a regular expression.
     *
     * @param value candidate identifier
     * @return whether the identifier has an accepted prefix and four ASCII digits
     */
    private static boolean isCode(@NotNull final String value) {
        final int offset;
        if (value.startsWith("XINI") && value.length() == 8) {
            offset = 4;
        } else if (value.startsWith("AN") && value.length() == 6) {
            offset = 2;
        } else {
            return false;
        }
        for (int index = offset; index < value.length(); index++) {
            final char unit = value.charAt(index);
            if (unit < '0' || unit > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares every transported failure component.
     *
     * @param other candidate failure metadata
     * @return whether every component is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public final boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WireFailure that && this.diagnostic == that.diagnostic
                && this.redacted == that.redacted && this.code.equals(that.code) && this.kind == that.kind
                && this.keyChain.equals(that.keyChain) && Objects.equals(this.error, that.error));
    }

    /**
     * Hashes failure metadata without an enum identity contribution.
     *
     * @return deterministic structural hash
     */
    @Override
    public final int hashCode() {
        return Objects.hash(this.code, this.kind.name(), this.diagnostic, this.keyChain, this.error, this.redacted);
    }
}
