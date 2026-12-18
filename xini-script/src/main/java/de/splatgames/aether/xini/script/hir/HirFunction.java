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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds one checked item function.
 *
 * <p>{@code locals} lists every {@link LocalId} of the body in index order, the parameters first, so
 * {@code locals.subList(0, parameters.size())} equals {@code parameters}. The body is the {@link HirExpr.Block} of a
 * block body or the expression of a line body such as {@code fn f() -> int = 1;}. Locals that a closure in the body
 * declares are in the list as well.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param symbol the function's declaration
 * @param signature the signature the body was checked against; the error signature of a rejected declaration
 * @param parameters the parameters in declaration order, copied on construction
 * @param body the checked body
 * @param locals all locals of the body in index order, copied on construction
 * @param span the span of the declaration
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record HirFunction(@NotNull XiniSymbol.Item symbol, @NotNull FunctionSignature signature,
                          @NotNull @Unmodifiable List<LocalId> parameters, @NotNull HirExpr body,
                          @NotNull @Unmodifiable List<LocalId> locals, @NotNull Span span) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     * @throws IllegalArgumentException if {@code locals} does not start with {@code parameters}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HirFunction {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(locals, "locals");
        Objects.requireNonNull(span, "span");
        parameters = List.copyOf(parameters);
        locals = List.copyOf(locals);
        if (locals.size() < parameters.size() || !locals.subList(0, parameters.size()).equals(parameters)) {
            throw new IllegalArgumentException("the locals of a function start with its parameters");
        }
    }
}
