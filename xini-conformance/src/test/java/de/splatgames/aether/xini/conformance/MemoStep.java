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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * One step of a {@code memo} snapshot: a read of a computed key, or a replacement of case files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface MemoStep {

    /**
     * Returns the line that names the step in the snapshot.
     *
     * @return the step text
     */
    @NotNull
    String text();

    /**
     * Reads one computed key through the cells of the current state.
     *
     * @param key path of the computed key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Read(@NotNull XiniPath key) implements MemoStep {

        /**
         * Validates the key.
         *
         * @param key path of the computed key
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Read {
            Objects.requireNonNull(key, "key");
        }

        /**
         * Returns {@code read <path>}.
         *
         * @return the step text
         */
        @Override
        @NotNull
        public String text() {
            return "read " + this.key;
        }
    }

    /**
     * Replaces files of the load with other files of the case and derives the next state.
     *
     * @param replace file name of the load to the case file that replaces its content, sorted by name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Next(@NotNull @Unmodifiable Map<String, String> replace) implements MemoStep {

        /**
         * Copies the replacements in name order.
         *
         * @param replace file name of the load to the case file that replaces its content
         * @throws IllegalArgumentException if no file is replaced
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Next {
            Objects.requireNonNull(replace, "replace");
            if (replace.isEmpty()) {
                throw new IllegalArgumentException("a replace step names at least one file");
            }
            replace = Collections.unmodifiableMap(new TreeMap<>(replace));
        }

        /**
         * Returns {@code replace a <- b, ...}.
         *
         * @return the step text
         */
        @Override
        @NotNull
        public String text() {
            final StringBuilder text = new StringBuilder("replace");
            String separator = " ";
            for (final Map.Entry<String, String> entry : this.replace.entrySet()) {
                text.append(separator).append(entry.getKey()).append(" <- ").append(entry.getValue());
                separator = ", ";
            }
            return text.toString();
        }
    }
}
