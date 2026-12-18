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

import de.splatgames.aether.nodes.source.load.LoadProblem;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries either bytes read by a resolver member or one loading problem.
 *
 * <p>The byte array is an internal transient value and is never exposed by public API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RawRead {

    /**
     * Display name passed into decoding.
     */
    @NotNull
    private final String name;

    /**
     * Loaded bytes, or {@code null} after failure.
     */
    private final byte @Nullable [] bytes;

    /**
     * Loading problem, or {@code null} after success.
     */
    @Nullable
    private final LoadProblem problem;

    /**
     * Stores one exclusive raw-read variant.
     *
     * @param name the display name
     * @param bytes the bytes, or {@code null}
     * @param problem the problem, or {@code null}
     */
    private RawRead(@NotNull final String name, @Nullable final byte @Nullable [] bytes,
                    @Nullable final LoadProblem problem) {
        this.name = name;
        this.bytes = bytes;
        this.problem = problem;
    }

    /**
     * Creates a successful raw read.
     *
     * @param name the display name for decoding
     * @param bytes the loaded bytes retained for immediate decoding
     * @return a successful raw read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static RawRead bytes(@NotNull final String name, @NotNull final byte @NotNull [] bytes) {
        return new RawRead(Objects.requireNonNull(name, "name"), Objects.requireNonNull(bytes, "bytes"), null);
    }

    /**
     * Creates a failed raw read.
     *
     * @param problem the loading problem
     * @return a failed raw read
     * @throws NullPointerException if {@code problem} is {@code null}
     */
    @NotNull
    public static RawRead failed(@NotNull final LoadProblem problem) {
        Objects.requireNonNull(problem, "problem");
        return new RawRead(problem.name(), null, problem);
    }

    /**
     * Returns the same read under another display name.
     *
     * <p>A failed read keeps its problem, with the problem's name replaced as well, so a diagnostic never shows the
     * name the transport used.
     *
     * @param display the display name
     * @return this read when the name is unchanged, else a copy under the new name
     * @throws NullPointerException if {@code display} is {@code null}
     */
    @NotNull
    public RawRead renamed(@NotNull final String display) {
        Objects.requireNonNull(display, "display");
        if (display.equals(this.name)) {
            return this;
        }
        final LoadProblem renamed = this.problem == null ? null
                : new LoadProblem(display, this.problem.kind(), this.problem.byteOffset(), this.problem.detail());
        return new RawRead(display, this.bytes, renamed);
    }

    /**
     * Returns the transient loaded bytes.
     *
     * @return the internal array, or {@code null} after failure
     */
    public byte @Nullable [] bytes() {
        return this.bytes;
    }

    /**
     * Returns the stable display name.
     *
     * @return the name passed to decoding or retained by the problem
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the loading problem.
     *
     * @return the problem, or {@code null} after success
     */
    @Nullable
    public LoadProblem problem() {
        return this.problem;
    }
}
