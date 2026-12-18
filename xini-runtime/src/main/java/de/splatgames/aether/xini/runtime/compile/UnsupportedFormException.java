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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Reports a checked script form that a backend cannot compile.
 *
 * <p>The exception is thrown while a body is compiled, before any of it runs; compiled code never throws it. It
 * describes a gap of the backend and not a mistake in the script.
 *
 * <h2>Serialization</h2>
 * The location is transient. A deserialized exception keeps its form and message, and {@link #span()} throws.
 *
 * <h2>Thread safety</h2>
 * The exception is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClosureBackend
 */
@ApiStatus.Experimental
public final class UnsupportedFormException extends RuntimeException {

    /**
     * Serialization version of the stable throwable representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Simple name of the refused tree node.
     */
    @NotNull
    private final String form;

    /**
     * Location of the refused node, available only before serialization.
     */
    @Nullable
    private final transient Span span;

    /**
     * Creates the report of one refused node.
     *
     * @param form simple name of the tree node type
     * @param span location of the node
     * @throws NullPointerException if an argument is {@code null}
     */
    UnsupportedFormException(@NotNull final String form, @NotNull final Span span) {
        super("the backend does not support the script form " + Objects.requireNonNull(form, "form"));
        this.form = form;
        this.span = Objects.requireNonNull(span, "span");
    }

    /**
     * Returns the refused form.
     *
     * @return simple name of the tree node type, for example {@code Try}
     */
    @NotNull
    public String form() {
        return this.form;
    }

    /**
     * Returns where the refused form stands.
     *
     * @return location of the node
     * @throws IllegalStateException if this exception was deserialized
     */
    @NotNull
    public Span span() {
        if (this.span == null) {
            throw new IllegalStateException("a deserialized exception has no location");
        }
        return this.span;
    }
}
