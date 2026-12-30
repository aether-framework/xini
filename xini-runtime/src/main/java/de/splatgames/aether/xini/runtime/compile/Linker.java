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
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles every function and method one root reaches, each once.
 *
 * <p>Compiling a body requests the {@link Target} of each function it names. One that nobody has compiled yet is put
 * on a worklist, so neither recursion nor a long chain of functions deepens the Java stack. A method is a function
 * whose first parameter is the receiver; only its identity is another. What is added stays private
 * to this linker until {@link #publish()}; a compilation that fails leaves nothing behind.
 *
 * <p>A linker serves one compilation, under the lock of its backend.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Linker {

    /**
     * Supplier of functions, constants and layouts.
     */
    @NotNull
    private final CompileSource source;

    /**
     * Linked functions of the backend by their {@link XiniSymbol.Item}, {@link MethodRef} or {@link KeyDefinition}.
     */
    @NotNull
    private final Map<Record, Target> published;

    /**
     * Writers of structural texts, shared by all compilations of the backend.
     *
     * @since 0.2.0
     */
    @NotNull
    private final StructuralTexts texts;

    /**
     * Functions first reached by this compilation, by the same keys.
     */
    @NotNull
    private final Map<Record, Target> added = new HashMap<>();

    /**
     * Functions that still have to be compiled.
     */
    @NotNull
    private final Deque<Pending> pending = new ArrayDeque<>();

    /**
     * Creates the linker of one compilation.
     *
     * @param source supplier of functions, constants and layouts
     * @param published linked functions of the backend, changed only by {@link #publish()}
     * @param texts writers of structural texts of the backend
     */
    Linker(@NotNull final CompileSource source, @NotNull final Map<Record, Target> published,
           @NotNull final StructuralTexts texts) {
        this.source = source;
        this.published = published;
        this.texts = texts;
    }

    /**
     * Returns the writers of structural texts.
     *
     * @return the writers of the backend
     * @since 0.2.0
     */
    @NotNull
    StructuralTexts texts() {
        return this.texts;
    }

    /**
     * Returns the supplier of everything a body names.
     *
     * @return the source of the backend
     */
    @NotNull
    CompileSource source() {
        return this.source;
    }

    /**
     * Returns the cell of a function and schedules its compilation if this is the first request.
     *
     * @param function accepted {@code fn} item
     * @return its cell, which may still be empty
     * @throws NullPointerException if the source returns {@code null}
     * @throws IllegalArgumentException if the function has an error signature or does not fit it
     */
    @NotNull
    Target target(@NotNull final XiniSymbol.Item function) {
        final Target known = this.known(function);
        if (known != null) {
            return known;
        }
        final HirFunction checked = Objects.requireNonNull(this.source.function(function), "function");
        return this.schedule(function, checked.signature(), checked.span(), checked.parameters(), checked.body());
    }

    /**
     * Returns the cell of a method and schedules its compilation if this is the first request.
     *
     * @param method accepted method of a struct or an enum
     * @return its cell, which may still be empty
     * @throws NullPointerException if the source returns {@code null}
     * @throws IllegalArgumentException if the method has an error signature or does not fit it
     */
    @NotNull
    Target target(@NotNull final MethodRef method) {
        final Target known = this.known(method);
        if (known != null) {
            return known;
        }
        final HirMethod checked = Objects.requireNonNull(this.source.method(method), "method");
        return this.schedule(method, checked.signature(), checked.span(), checked.parameters(), checked.body());
    }

    /**
     * Returns the cell of a function a key of a section defines and schedules its compilation if this is the first
     * request.
     *
     * <p>The function is identified by its definition, so an {@code m::} call and a call of the winner share one cell
     * when they name the same definition. Its signature names the parameters by their position, because the checked
     * script keeps their types only; the first locals of the body are the parameters.
     *
     * @param function checked script of the function
     * @return its cell, which may still be empty
     * @throws IllegalArgumentException if the script is no function, has an error signature, or has fewer locals
     *         than parameters
     */
    @NotNull
    Target target(@NotNull final CheckedScript function) {
        final KeyDefinition key = function.definition();
        final Target known = this.known(key);
        if (known != null) {
            return known;
        }
        final CheckType type = function.type();
        if (type.form() != CheckType.Form.FUNCTION) {
            throw new IllegalArgumentException("the key " + key.path() + " is no function");
        }
        final List<CheckType> types = type.arguments();
        final int count = types.size() - 1;
        final List<LocalId> locals = function.body().locals();
        if (locals.size() < count) {
            throw new IllegalArgumentException("a function does not fit its signature");
        }
        final List<FunctionSignature.Parameter> parameters = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            parameters.add(new FunctionSignature.Parameter("p" + index, types.get(index)));
        }
        final HirExpr body = function.body().body();
        return this.schedule(key, FunctionSignature.of(key.path().toString(), parameters, types.get(count)),
                body.span(), locals.subList(0, count), body);
    }

    /**
     * Finds the cell of a function or method somebody has already requested.
     *
     * @param key identity of the function or method
     * @return its cell, or {@code null} on the first request
     */
    @Nullable
    private Target known(@NotNull final Record key) {
        final Target linked = this.published.get(key);
        return linked != null ? linked : this.added.get(key);
    }

    /**
     * Creates the cell of a function or method and puts its body on the worklist.
     *
     * @param key identity of the function or method
     * @param signature its signature
     * @param span its location
     * @param parameters its parameters
     * @param body its checked body
     * @return the empty cell
     * @throws IllegalArgumentException if the signature has an error or another number of parameters
     */
    @NotNull
    private Target schedule(@NotNull final Record key, @NotNull final FunctionSignature signature,
                            @NotNull final Span span, @NotNull final List<LocalId> parameters,
                            @NotNull final HirExpr body) {
        if (signature.functionType().hasError()) {
            throw new IllegalArgumentException("a tree with errors cannot be compiled");
        }
        if (parameters.size() != signature.parameters().size()) {
            throw new IllegalArgumentException("a function does not fit its signature");
        }
        final Target target = new Target(signature, span);
        this.added.put(key, target);
        this.pending.add(new Pending(target, parameters, body));
        return target;
    }

    /**
     * Compiles the scheduled functions and all they reach.
     *
     * @throws UnsupportedFormException if a function uses a form this backend does not know
     * @throws IllegalArgumentException if a tree is not one the type checker accepts
     */
    void link() {
        for (Pending next = this.pending.poll(); next != null; next = this.pending.poll()) {
            next.target.link(Expressions.compile(next.target.signature(), next.parameters, next.body, this));
        }
    }

    /**
     * Hands the linked functions to the backend; called once, after {@link #link()}.
     */
    void publish() {
        this.published.putAll(this.added);
    }

    /**
     * A function that waits for its compilation.
     *
     * @param target its cell
     * @param parameters its parameters, as many as the signature has
     * @param body its checked body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull Target target, @NotNull List<LocalId> parameters, @NotNull HirExpr body) {
    }
}
