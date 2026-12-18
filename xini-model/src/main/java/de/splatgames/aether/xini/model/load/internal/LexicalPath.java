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

package de.splatgames.aether.xini.model.load.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Resolves a slash-separated request lexically while retaining attempts to escape a member root.
 *
 * <p>The iterative pass is linear in the request length. No trimming, case folding or Unicode normalization occurs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LexicalPath {

    /**
     * Classification of the lexical resolution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Outcome {
        /**
         * A valid non-empty relative path.
         */
        OK,
        /**
         * An empty request.
         */
        EMPTY,
        /**
         * A request containing a NUL character.
         */
        NUL,
        /**
         * A request containing a backslash.
         */
        BACKSLASH,
        /**
         * A request beginning with a slash.
         */
        ABSOLUTE,
        /**
         * A request containing an empty segment.
         */
        EMPTY_SEGMENT,
        /**
         * A parent segment that leaves the member root.
         */
        ESCAPES,
        /**
         * A normalized request that names no file.
         */
        NO_NAME
    }

    /**
     * Resolution outcome.
     */
    @NotNull
    private final Outcome outcome;

    /**
     * Normalized path for an OK result.
     */
    @NotNull
    private final String path;

    /**
     * Stores one lexical outcome.
     *
     * @param outcome the classification
     * @param path the normalized path for success
     */
    private LexicalPath(@NotNull final Outcome outcome, @NotNull final String path) {
        this.outcome = outcome;
        this.path = path;
    }

    /**
     * Resolves a request against directory segments below a resolver member's root.
     *
     * @param directory the normalized base-directory segments
     * @param request the exact request spelling
     * @return the lexical outcome
     * @throws NullPointerException if an argument or directory element is {@code null}
     */
    @NotNull
    public static LexicalPath resolve(@NotNull final List<String> directory, @NotNull final String request) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(request, "request");
        final List<String> working = new ArrayList<>(List.copyOf(directory));
        if (request.isEmpty()) {
            return new LexicalPath(Outcome.EMPTY, "");
        }
        if (request.indexOf('\0') >= 0) {
            return new LexicalPath(Outcome.NUL, "");
        }
        if (request.indexOf('\\') >= 0) {
            return new LexicalPath(Outcome.BACKSLASH, "");
        }
        if (request.charAt(0) == '/') {
            return new LexicalPath(Outcome.ABSOLUTE, "");
        }
        for (final String segment : segments(request)) {
            if (segment.isEmpty()) {
                return new LexicalPath(Outcome.EMPTY_SEGMENT, "");
            }
            if (".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (working.isEmpty()) {
                    return new LexicalPath(Outcome.ESCAPES, "");
                }
                working.removeLast();
            } else {
                working.add(segment);
            }
        }
        if (working.isEmpty()) {
            return new LexicalPath(Outcome.NO_NAME, "");
        }
        return new LexicalPath(Outcome.OK, String.join("/", working));
    }

    /**
     * Returns the resolution classification.
     *
     * @return the outcome
     */
    @NotNull
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Returns the normalized relative path of a successful resolution.
     *
     * @return the slash-separated path
     * @throws IllegalStateException if the outcome is not {@link Outcome#OK}
     */
    @NotNull
    public String path() {
        if (this.outcome != Outcome.OK) {
            throw new IllegalStateException("the lexical path outcome is not OK: " + this.outcome);
        }
        return this.path;
    }

    /**
     * Splits a slash-separated path while retaining empty segments.
     *
     * @param path the path to split
     * @return an unmodifiable segment list
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> segments(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return List.copyOf(Arrays.asList(path.split("/", -1)));
    }
}
