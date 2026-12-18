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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

/**
 * Validates Java text and in-memory file names before they enter byte-oriented loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceTexts {

    /**
     * Zero-byte decoder used only to invoke the model's memory-name validation.
     */
    @NotNull
    private static final SourceLoader PROBE_DECODER = XiniResolvers.decoder(StandardCharsets.UTF_8, 0);

    /**
     * Prevents construction of the static validation utility.
     *
     * @throws AssertionError always
     */
    private SourceTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Validates and normalizes a slash-separated in-memory file name.
     *
     * @param name candidate name
     * @return the validated name without one leading slash
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed or is not well-formed UTF-16
     */
    @NotNull
    public static String memoryName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        requireWellFormed(name, "name");
        XiniResolvers.memory(Map.of(name, new byte[0]), PROBE_DECODER);
        return name.startsWith("/") ? name.substring(1) : name;
    }

    /**
     * Requires every surrogate in a Java string to belong to a well-formed pair.
     *
     * @param text text to validate
     * @param what parameter name used by the failure message
     * @throws NullPointerException if {@code text} or {@code what} is {@code null}
     * @throws IllegalArgumentException if an unpaired surrogate occurs
     */
    public static void requireWellFormed(@NotNull final String text, @NotNull final String what) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(what, "what");
        for (int index = 0; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    throw new IllegalArgumentException(what + " is not well-formed UTF-16 at index " + index);
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                throw new IllegalArgumentException(what + " is not well-formed UTF-16 at index " + index);
            }
        }
    }
}
