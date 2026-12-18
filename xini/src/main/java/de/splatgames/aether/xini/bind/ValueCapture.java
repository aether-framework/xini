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

package de.splatgames.aether.xini.bind;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Captures exactly one value while a list element codec encodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueCapture implements XiniNodeWriter {

    /**
     * Captured value, or {@code null} before the call.
     */
    @Nullable
    private Object captured;

    /**
     * Creates an empty one-value capture.
     */
    ValueCapture() {
    }

    /**
     * Captures one non-null value.
     *
     * @param value encoded value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if a value was already captured
     */
    @Override
    public void value(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        if (this.captured != null) {
            throw new IllegalArgumentException("a list element is one value");
        }
        this.captured = value;
    }

    /**
     * Refuses keyed output for a list element.
     *
     * @param key ignored child key
     * @param value ignored child value
     * @return never returns
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException always
     */
    @NotNull
    @Override
    public XiniNodeWriter set(@NotNull final String key, @NotNull final Object value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        throw new IllegalArgumentException("a list element is one value");
    }

    /**
     * Refuses codec-keyed output for a list element.
     *
     * @param <T> ignored child type
     * @param key ignored child key
     * @param value ignored child value
     * @param codec ignored codec
     * @return never returns
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException always
     */
    @NotNull
    @Override
    public <T> XiniNodeWriter set(@NotNull final String key, @NotNull final T value,
                                  @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(codec, "codec");
        throw new IllegalArgumentException("a list element is one value");
    }

    /**
     * Returns the captured value after encoding.
     *
     * @return captured non-null value
     * @throws IllegalArgumentException if the codec wrote no value
     */
    @NotNull
    Object result() {
        if (this.captured == null) {
            throw new IllegalArgumentException("a list element codec wrote no value");
        }
        return this.captured;
    }

    /**
     * Returns a state summary without the captured value.
     *
     * @return empty or complete capture state
     */
    @NotNull
    @Override
    public String toString() {
        return this.captured == null ? "ValueCapture[empty]" : "ValueCapture[complete]";
    }
}
