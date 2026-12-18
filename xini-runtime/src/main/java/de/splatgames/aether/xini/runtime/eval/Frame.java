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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * One evaluation in progress inside a run: the top-level target, or a computed key a nested read evaluates.
 *
 * <p>The frame collects what the evaluation read and whether it became volatile, so that the cell of a key can be
 * built when its body ends. Frames belong to the thread of one run and are never shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Frame {

    /**
     * Cell of the evaluated definition, or {@code null} for a check or a function call, which have no cell.
     */
    @Nullable
    private final ComputedCells.CellKey cell;

    /**
     * Whether the evaluation's result is secret: by its definition, or because it read a secret value.
     */
    private boolean secret;

    /**
     * Whether the evaluation reads secret keys freely without being secret, as a check does.
     */
    private final boolean free;

    /**
     * Paths read so far, in the order of their first read.
     */
    @NotNull
    private final Set<XiniPath> reads = new LinkedHashSet<>();

    /**
     * Whether the evaluation is volatile, by its own body or by a volatile value it read.
     */
    private boolean volatileResult;

    /**
     * Creates a frame.
     *
     * @param cell cell of the evaluated definition, or {@code null}
     * @param secret whether the result is secret
     * @param free whether secret keys are read freely
     * @param volatileResult whether the body itself is volatile
     */
    Frame(@Nullable final ComputedCells.CellKey cell, final boolean secret, final boolean free,
          final boolean volatileResult) {
        this.cell = cell;
        this.secret = secret;
        this.free = free;
        this.volatileResult = volatileResult;
    }

    /**
     * Returns the cell of the evaluated definition.
     *
     * @return the cell key, or {@code null} for a check or a call
     */
    @Nullable
    ComputedCells.CellKey cell() {
        return this.cell;
    }

    /**
     * Reports whether the result is secret.
     *
     * @return {@code true} for a secret key or function
     */
    boolean isSecret() {
        return this.secret;
    }

    /**
     * Marks the result secret because the evaluation read a secret entry or a secret value.
     */
    void becomeSecret() {
        this.secret = true;
    }

    /**
     * Reports whether the evaluation may read a secret key.
     *
     * @return {@code true} if its result is secret or it is a check
     */
    boolean readsSecrets() {
        return this.secret || this.free;
    }

    /**
     * Records the read of a path.
     *
     * @param path path read
     */
    void read(@NotNull final XiniPath path) {
        this.reads.add(path);
    }

    /**
     * Returns the paths read so far.
     *
     * @return the live set, in the order of the first read
     */
    @NotNull
    Set<XiniPath> reads() {
        return this.reads;
    }

    /**
     * Reports whether the evaluation is volatile.
     *
     * @return {@code true} if its result must not be kept
     */
    boolean isVolatile() {
        return this.volatileResult;
    }

    /**
     * Marks the evaluation volatile because it read a volatile value.
     */
    void becomeVolatile() {
        this.volatileResult = true;
    }

    /**
     * Describes the frame.
     *
     * @return the cell and the flags
     */
    @NotNull
    @Override
    public String toString() {
        return "Frame[" + this.cell + ", secret=" + this.secret + ", volatile=" + this.volatileResult + ']';
    }
}
