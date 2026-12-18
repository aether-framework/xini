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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.code.Completion;
import org.jetbrains.annotations.NotNull;

/**
 * Leaves the value expressions around a {@code break} or {@code continue} that stands inside one.
 *
 * <p>In statement position both are ordinary completions. In {@code 1 + if c { break; } else { 3 }} the code in between
 * computes values and has no way to complete, so the value expression throws this jump. The body of the innermost loop
 * catches it and turns it back into the completion. A closure inside a loop is compiled on its own and cannot name the
 * loop, so the jump never reaches another unit. It is a type of its own because a loop must let a
 * {@link ReturnJump} pass.
 *
 * <p>There are two preallocated instances without stack trace, cause or suppressed exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoopJump extends RuntimeException {

    /**
     * Ends the innermost loop.
     */
    @NotNull
    static final LoopJump BREAK = new LoopJump(Completion.BREAK);

    /**
     * Begins the next turn of the innermost loop.
     */
    @NotNull
    static final LoopJump CONTINUE = new LoopJump(Completion.CONTINUE);

    /**
     * Serialization version of the stable throwable representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * What the body of the loop completes with.
     */
    @NotNull
    private final Completion completion;

    /**
     * Creates a shared instance.
     *
     * @param completion what the body of the loop completes with
     */
    private LoopJump(@NotNull final Completion completion) {
        super("a script jump left its loop", null, false, false);
        this.completion = completion;
    }

    /**
     * Returns what the body of the loop completes with.
     *
     * @return {@link Completion#BREAK} or {@link Completion#CONTINUE}
     */
    @NotNull
    Completion completion() {
        return this.completion;
    }
}
