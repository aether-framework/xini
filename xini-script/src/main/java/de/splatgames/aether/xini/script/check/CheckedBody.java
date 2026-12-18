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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds a checked body that is not a function: the typed block, the locals it declares and what it takes from files.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param body the checked block
 * @param locals every local of the body in index order, copied on construction
 * @param references the names of the body that resolved to a declaration of a file, in the order in which the checker
 *         met them, copied on construction; a body that was not checked by a checker has none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeChecker#checkBody
 */
@ApiStatus.Experimental
public record CheckedBody(@NotNull HirExpr.Block body, @NotNull @Unmodifiable List<LocalId> locals,
                          @NotNull @Unmodifiable List<Reference> references) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CheckedBody {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(locals, "locals");
        Objects.requireNonNull(references, "references");
        locals = List.copyOf(locals);
        references = List.copyOf(references);
    }

    /**
     * Creates a body that records no references.
     *
     * @param body the checked block
     * @param locals every local of the body in index order
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    public CheckedBody(@NotNull final HirExpr.Block body, @NotNull final List<LocalId> locals) {
        this(body, locals, List.of());
    }

    /**
     * Returns the type of the body.
     *
     * @return the type of the block
     */
    @NotNull
    public CheckType type() {
        return this.body.type();
    }

    /**
     * One name of a body that resolved to a declaration of a file.
     *
     * @param reference what the name resolved to
     * @param span where the body names it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Reference(@NotNull ScriptReference reference, @NotNull Span span) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reference {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(span, "span");
        }
    }
}
