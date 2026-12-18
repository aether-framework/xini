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


package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * A cancellation token that also carries the program of the state a request runs against.
 *
 * <p>The request is the one thing an executor hands back to the program on whatever thread it asks from, so the
 * program travels with it. The token cancels exactly when the token it wraps does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProgramTag implements Cancellation {

    /**
     * Program of the state the request runs against.
     */
    @NotNull
    private final ScriptProgram program;

    /**
     * Token the request carried before it was tagged.
     */
    @NotNull
    private final Cancellation wrapped;

    /**
     * Creates a tag.
     *
     * @param program program of the state the request runs against
     * @param wrapped token to delegate cancellation to
     * @throws NullPointerException if an argument is {@code null}
     */
    ProgramTag(@NotNull final ScriptProgram program, @NotNull final Cancellation wrapped) {
        this.program = Objects.requireNonNull(program, "program");
        this.wrapped = Objects.requireNonNull(wrapped, "wrapped");
    }

    /**
     * Returns the program of the state.
     *
     * @return the program
     */
    @NotNull
    ScriptProgram program() {
        return this.program;
    }

    /**
     * Tells whether the wrapped token is cancelled.
     *
     * @return the answer of the wrapped token
     */
    @Override
    public boolean isCancelled() {
        return this.wrapped.isCancelled();
    }

    /**
     * Describes the tag without the program.
     *
     * @return a fixed text
     */
    @NotNull
    @Override
    public String toString() {
        return "ProgramTag";
    }
}
