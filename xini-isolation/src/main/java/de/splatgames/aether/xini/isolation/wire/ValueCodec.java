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

import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the stateless structurally validating value codec.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueCodec implements JsonCodec<WireValue> {

    /**
     * Returns a value's already validated immutable representation.
     *
     * @param value wire value
     * @return immutable JSON object
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonValue encode(@NotNull final WireValue value) {
        return Objects.requireNonNull(value, "value").json();
    }

    /**
     * Validates one encoded value without resolving load-specific quantity tags.
     *
     * @param value candidate JSON value
     * @return structurally validated value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws de.splatgames.aether.nodes.json.codec.JsonDecodeException if the value violates the wire format
     */
    @NotNull
    @Override
    public WireValue decode(@NotNull final JsonValue value) {
        return new WireValue(new ValueDecoder(Objects.requireNonNull(value, "value")));
    }

    /**
     * Returns the public singleton name.
     *
     * @return {@code XiniWire.VALUE}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniWire.VALUE";
    }
}
