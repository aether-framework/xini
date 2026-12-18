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

package de.splatgames.aether.xini.model.path.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Carries either decoded path names or one path-scanning problem.
 *
 * <p>A successful result has an offset of {@code -1} and an empty reason. A failed result has no names. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PathScanner
 */
@ApiStatus.Internal
public final class PathScan {

    /**
     * Decoded, deliberately not normalised names.
     */
    @NotNull
    private final List<String> names;

    /**
     * Absolute UTF-16 problem offset, or {@code -1} on success.
     */
    private final int errorOffset;

    /**
     * Stable problem description without its offset.
     */
    @NotNull
    private final String errorReason;

    /**
     * Creates a scanner result from already validated state.
     *
     * @param names decoded names, empty on failure
     * @param errorOffset problem offset, or {@code -1}
     * @param errorReason problem reason, empty on success
     */
    PathScan(@NotNull final List<String> names, final int errorOffset, @NotNull final String errorReason) {
        this.names = List.copyOf(names);
        this.errorOffset = errorOffset;
        this.errorReason = errorReason;
    }

    /**
     * Reports whether scanning completed without a problem.
     *
     * @return {@code true} when {@link #names()} contains the decoded path
     */
    @Contract(pure = true)
    public boolean ok() {
        return this.errorOffset < 0;
    }

    /**
     * Returns decoded names in source order without NFC normalisation.
     *
     * @return an unmodifiable list, empty when scanning failed
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> names() {
        return this.names;
    }

    /**
     * Returns the absolute UTF-16 offset of the problem.
     *
     * @return the problem offset, or {@code -1} on success
     */
    @Contract(pure = true)
    public int errorOffset() {
        return this.errorOffset;
    }

    /**
     * Returns the stable description of the scanning problem.
     *
     * @return the reason, or the empty string on success
     */
    @NotNull
    @Contract(pure = true)
    public String errorReason() {
        return this.errorReason;
    }
}
