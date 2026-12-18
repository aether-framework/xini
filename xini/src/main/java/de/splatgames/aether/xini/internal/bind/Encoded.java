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

package de.splatgames.aether.xini.internal.bind;

import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Captures one codec output without exposing configuration values in its string view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface Encoded permits Encoded.Value, Encoded.Keys {

    /**
     * Captures one scalar or composite value.
     *
     * @param value encoded non-null value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value(@NotNull Object value) implements Encoded {

        /**
         * Checks that the encoded value is non-null.
         *
         * @throws NullPointerException if the encoded value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns a summary containing only the value class.
         *
         * @return value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Encoded.Value[" + this.value.getClass().getName() + ']';
        }
    }

    /**
     * Captures insertion-ordered encoded child keys.
     *
     * @param keys immutable child outputs
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Keys(@NotNull Map<String, Encoded> keys) implements Encoded {

        /**
         * Takes an insertion-ordered unmodifiable copy of the child outputs.
         *
         * @throws NullPointerException if the child-output map is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Keys {
            Objects.requireNonNull(keys, "keys");
            keys = Collections.unmodifiableMap(new LinkedHashMap<>(keys));
        }

        /**
         * Returns a summary containing only child key names.
         *
         * @return value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Encoded.Keys" + this.keys.keySet();
        }
    }
}
