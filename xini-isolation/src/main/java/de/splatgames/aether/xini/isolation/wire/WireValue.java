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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Holds one structurally validated value whose quantity tags await load-specific resolution.
 *
 * <p>The flat post-order representation has constant JSON depth even when the model value reaches its nesting limit.
 * Every non-root node has exactly one parent, so resolving never reconstructs a shared directed acyclic graph. A secret
 * value carries its real payload across this boundary: the root flag preserves secrecy while every non-payload view of
 * this carrier remains redacted. In particular, secret hashes depend only on the flag and expanded node count.
 *
 * <p>The wire is the sanctioned exit of a clear secret to an isolation worker: {@link #encode} puts the payload of a
 * secret into the encoded object, and {@link XiniWire#VALUE} writes it to the process pipe. The library hands an
 * encoded value only to that pipe, never back to the application as a read of the configuration, and
 * {@link #resolve(QuantityCatalog)} gives a secret root back as a masked {@link XiniValue.Secret}. Code that encodes
 * a secret itself and writes the result elsewhere moves the clear value there; that is the caller's responsibility.
 *
 * <p>Quantity tags name both a declaration and its file. Supply the same load's {@link QuantityCatalog} when resolving:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wireValue :
 * final XiniValue value = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
 * final WireValue wire = WireValue.encode(value, QuantityCatalog.empty());
 * return wire.resolve(QuantityCatalog.empty()).equals(value);   // true
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Resolution creates fresh model tables and is repeatable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWire#VALUE
 */
@ApiStatus.Experimental
public final class WireValue {

    /**
     * Structurally validated immutable JSON representation.
     */
    @NotNull
    private final JsonObject json;

    /**
     * Cached root secrecy flag.
     */
    private final boolean secret;

    /**
     * Cached positive expanded node count.
     */
    private final int nodeCount;

    /**
     * Stores an object freshly produced by the trusted encoder.
     *
     * @param json encoded value object
     * @param secret root secrecy flag
     * @param nodeCount positive expanded node count
     * @throws NullPointerException if {@code json} is {@code null}
     */
    WireValue(@NotNull final JsonObject json, final boolean secret, final int nodeCount) {
        this.json = Objects.requireNonNull(json, "json");
        this.secret = secret;
        this.nodeCount = nodeCount;
    }

    /**
     * Stores the result of structural wire validation.
     *
     * @param decoder completed decoder
     * @throws NullPointerException if {@code decoder} is {@code null}
     */
    WireValue(@NotNull final ValueDecoder decoder) {
        Objects.requireNonNull(decoder, "decoder");
        this.json = decoder.json();
        this.secret = decoder.isSecret();
        this.nodeCount = decoder.nodeCount();
    }

    /**
     * Encodes one complete model value into a bounded flat representation.
     *
     * <p>A root {@link XiniValue.Secret} is unwrapped once and marked. Script values and nested secrets cannot cross
     * the boundary. The expanded tree, rather than Java object identity, is charged against
     * {@link XiniWire#MAX_VALUE_NODES}.
     *
     * @param value complete value to transport
     * @param catalog quantity declarations of the same load
     * @return encoded immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the value contains a script or nested secret, exceeds a wire limit, or uses
     *         an undeclared quantity type
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static WireValue encode(@NotNull final XiniValue value, @NotNull final QuantityCatalog catalog) {
        Objects.requireNonNull(value, "value");
        return new ValueEncoder(Objects.requireNonNull(catalog, "catalog")).encode(value);
    }

    /**
     * Resolves quantity tags and reconstructs the model value without cooperative cancellation.
     *
     * @param catalog quantity declarations of the same load
     * @return freshly reconstructed model value
     * @throws NullPointerException if {@code catalog} is {@code null}
     * @throws de.splatgames.aether.nodes.json.codec.JsonDecodeException if a quantity declaration is absent or a model
     *         invariant rejects a node
     */
    @NotNull
    @Contract(pure = true)
    public XiniValue resolve(@NotNull final QuantityCatalog catalog) {
        return this.resolve(catalog, Cancellation.none());
    }

    /**
     * Resolves quantity tags and reconstructs the model value, polling every 4,096 nodes.
     *
     * @param catalog quantity declarations of the same load
     * @param cancellation cooperative cancellation token
     * @return freshly reconstructed model value
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.json.codec.JsonDecodeException if a quantity declaration is absent or a model
     *         invariant rejects a node
     */
    @NotNull
    public XiniValue resolve(@NotNull final QuantityCatalog catalog, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(cancellation, "cancellation");
        return new ValueDecoder(this.json).resolve(catalog, cancellation);
    }

    /**
     * Reports whether the root payload must remain protected outside typed value APIs.
     *
     * @return root secret flag
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.secret;
    }

    /**
     * Returns the expanded node count charged by the wire format.
     *
     * @return count from one through {@link XiniWire#MAX_VALUE_NODES}
     */
    @Range(from = 1, to = XiniWire.MAX_VALUE_NODES)
    @Contract(pure = true)
    public int nodeCount() {
        return this.nodeCount;
    }

    /**
     * Returns the validated object to sibling codecs without exposing it as public API.
     *
     * @return immutable JSON representation
     */
    @NotNull
    JsonObject json() {
        return this.json;
    }

    /**
     * Compares structural wire representations.
     *
     * @param other value to compare
     * @return whether both values have the same exact encoding
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WireValue that && this.json.equals(that.json));
    }

    /**
     * Hashes non-secret payloads structurally and secret payloads by shape only.
     *
     * @return deterministic hash that never incorporates a secret payload
     */
    @Override
    public int hashCode() {
        return this.secret ? Boolean.hashCode(true) * 31 + this.nodeCount : this.json.hashCode();
    }

    /**
     * Returns a bounded summary without payload data.
     *
     * @return node count and root secrecy flag
     */
    @NotNull
    @Override
    public String toString() {
        return "WireValue[nodes=" + this.nodeCount + ", secret=" + this.secret + ']';
    }
}
