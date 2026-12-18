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

import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The cell a call of an item function points to, which is also the value of the function's name.
 *
 * <p>Functions call each other in cycles, so a call is compiled before the function it names. It keeps this cell, and
 * the {@link Linker} fills it in. The field needs no lock or {@code volatile}: it is written before the backend
 * constructs the script or function that makes the cell reachable, and that object holds its code in a final field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Target implements Callee {

    /**
     * Declared signature.
     */
    @NotNull
    private final FunctionSignature signature;

    /**
     * Location of the declaration.
     */
    @NotNull
    private final Span span;

    /**
     * Compiled body, or {@code null} until the function is linked.
     */
    @Nullable
    private Unit unit;

    /**
     * Creates the cell of a function that is not compiled yet.
     *
     * @param signature declared signature
     * @param span location of the declaration
     */
    Target(@NotNull final FunctionSignature signature, @NotNull final Span span) {
        this.signature = signature;
        this.span = span;
    }

    /**
     * Returns the signature calls are compiled against.
     *
     * @return declared signature
     */
    @NotNull
    FunctionSignature signature() {
        return this.signature;
    }

    /**
     * Returns the location a failure outside the body is reported at.
     *
     * @return location of the declaration
     */
    @NotNull
    Span span() {
        return this.span;
    }

    /**
     * Fills the cell.
     *
     * @param compiled compiled body
     */
    void link(@NotNull final Unit compiled) {
        this.unit = compiled;
    }

    /**
     * Returns the code of the function.
     *
     * @return compiled body
     * @throws IllegalStateException if the function was never linked
     */
    @NotNull
    @Override
    public Unit unit() {
        final Unit linked = this.unit;
        if (linked == null) {
            throw new IllegalStateException("a called function is not linked");
        }
        return linked;
    }

    /**
     * Does nothing, because an item function captures nothing.
     *
     * @param frame frame of the call
     */
    @Override
    public void bind(@NotNull final Frame frame) {
    }
}
