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

package de.splatgames.aether.xini.runtime.backend;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Counts the nested expressions and statements that are active in one top-level evaluation.
 *
 * <p>A body that reads a computed key evaluates that key's body on the same thread, inside its own. Their Java frames
 * pile up on one stack, so a backend that bounds its nesting must count the levels of every body that is active, not
 * only those of the body it has just started. One counter is therefore shared by every body and every call of one
 * top-level evaluation; {@link ScriptEnvironment#levels()} hands it out.
 *
 * <p>A counter is mutable and confined to the thread of its evaluation. It takes no lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ActiveLevels {

    /**
     * Number of levels that are active.
     */
    private int active;

    /**
     * Creates a counter with no active level.
     */
    public ActiveLevels() {
        this.active = 0;
    }

    /**
     * Returns the number of levels that are active.
     *
     * @return the sum of all heights entered and not yet left
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int active() {
        return this.active;
    }

    /**
     * Counts the levels of a body or a call that is about to begin, if they fit.
     *
     * @param height number of levels to add
     * @param limit greatest number of levels that may be active
     * @return {@code true} if the levels are counted; {@code false} if more than {@code limit} levels would be active,
     *         and nothing is counted then
     * @throws IllegalArgumentException if {@code height} or {@code limit} is negative
     */
    public boolean enter(final int height, final int limit) {
        if (height < 0 || limit < 0) {
            throw new IllegalArgumentException("height and limit must not be negative: " + height + ", " + limit);
        }
        if (height > limit - this.active) {
            return false;
        }
        this.active += height;
        return true;
    }

    /**
     * Takes back the levels of a body or a call that has ended.
     *
     * @param height height given to {@link #enter}
     * @throws IllegalStateException if fewer levels are active than {@code height}
     */
    public void leave(final int height) {
        if (height < 0 || height > this.active) {
            throw new IllegalStateException("cannot leave " + height + " of " + this.active + " active levels");
        }
        this.active -= height;
    }

    /**
     * Describes the counter.
     *
     * @return the type name and the number of active levels
     */
    @NotNull
    @Override
    public String toString() {
        return "ActiveLevels[" + this.active + ']';
    }
}
