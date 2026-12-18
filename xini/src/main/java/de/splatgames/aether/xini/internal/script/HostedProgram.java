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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Objects;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The one program the executor of a load is made for, answering with the program of the state that runs.
 *
 * <p>The program of a state is bound to the cells of that state, and every change, save and {@code withLive} derives
 * new cells. The executor of a load is made once, by the host's factory, so it gets this program instead: each run of
 * a state binds the state's own program for its duration, and every question the executor asks on the running thread
 * is answered by it. The in-process executor asks every question on the thread that started the run.
 *
 * <p>An executor that asks from another thread sees no binding. The question that carries the request, opening the
 * run, is answered by the program the request is tagged with. A question without the request is answered by the
 * program of the state that started a run last, which is the running state unless states run concurrently through
 * such an executor.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use: the binding is a scoped value of the running thread, and the latest program is volatile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostedProgram implements ScriptProgram {

    /**
     * Program of the run on the current thread.
     */
    @NotNull
    private final ScopedValue<ScriptProgram> running = ScopedValue.newInstance();

    /**
     * Program of the state that started a run last, the answer on a thread without a binding.
     */
    @NotNull
    private volatile ScriptProgram latest;

    /**
     * Creates the program of one load.
     *
     * @param first program of the first state of the load
     * @throws NullPointerException if {@code first} is {@code null}
     */
    HostedProgram(@NotNull final ScriptProgram first) {
        this.latest = Objects.requireNonNull(first, "first");
    }

    /**
     * Runs work with a program bound as the answer to every question on this thread.
     *
     * @param <T> result type
     * @param program program of the running state
     * @param work the run, which returns a value
     * @return what the work returns
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    <T> T with(@NotNull final ScriptProgram program, @NotNull final Supplier<T> work) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(work, "work");
        this.latest = program;
        return ScopedValue.where(this.running, program).call(work::get);
    }

    /**
     * Returns the program that answers on this thread.
     *
     * @return the bound program, or the latest one
     */
    @NotNull
    private ScriptProgram current() {
        return this.running.orElse(this.latest);
    }

    /**
     * Tells whether the scripts of the load have errors.
     *
     * @return the answer of the current program
     */
    @Override
    public boolean hasErrors() {
        return this.current().hasErrors();
    }

    /**
     * Returns the script of a computed key.
     *
     * @param key absolute path
     * @return the answer of the current program
     */
    @Nullable
    @Override
    public CompiledScript computed(@NotNull final XiniPath key) {
        return this.current().computed(key);
    }

    /**
     * Returns the script of a computed key as one file defines it.
     *
     * @param key absolute path
     * @param definingFile the file whose definition is meant
     * @return the answer of the current program
     */
    @Nullable
    @Override
    public CompiledScript computed(@NotNull final XiniPath key, @NotNull final ResourceId definingFile) {
        return this.current().computed(key, definingFile);
    }

    /**
     * Names what a computed key takes from files, as the current program does.
     *
     * @param key absolute path of a computed key
     * @return the references of the current program
     */
    @NotNull
    @Override
    public @Unmodifiable List<ScriptReference> referencesOf(@NotNull final XiniPath key) {
        return this.current().referencesOf(key);
    }

    /**
     * Returns the script of a check.
     *
     * @param check absolute path
     * @return the answer of the current program
     */
    @Nullable
    @Override
    public CompiledScript check(@NotNull final XiniPath check) {
        return this.current().check(check);
    }

    /**
     * Returns a function.
     *
     * @param function absolute path
     * @return the answer of the current program
     */
    @Nullable
    @Override
    public CompiledFunction function(@NotNull final XiniPath function) {
        return this.current().function(function);
    }

    /**
     * Tells whether a function is secret.
     *
     * @param function absolute path
     * @return the answer of the current program
     */
    @Override
    public boolean isSecretFunction(@NotNull final XiniPath function) {
        return this.current().isSecretFunction(function);
    }

    /**
     * Tells whether a function is volatile.
     *
     * @param function absolute path
     * @return the answer of the current program
     */
    @Override
    public boolean isVolatileFunction(@NotNull final XiniPath function) {
        return this.current().isVolatileFunction(function);
    }

    /**
     * Returns the keys a function can write.
     *
     * @param function absolute path
     * @return the answer of the current program
     */
    @NotNull
    @Override
    public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
        return this.current().writeTargets(function);
    }

    /**
     * Opens the environment of one run, with the program the request is tagged with.
     *
     * @param request the request of the run
     * @return the environment the program of the request opens
     */
    @NotNull
    @Override
    public RunEnvironment open(@NotNull final ExecutionRequest request) {
        final ScriptProgram tagged = request.cancellation() instanceof final ProgramTag tag ? tag.program() : null;
        return (tagged == null ? this.current() : tagged).open(request);
    }

    /**
     * Returns the image of the state of the current program.
     *
     * @return the answer of the program bound to the running thread, or of the latest program
     */
    @Nullable
    @Override
    public StateImage image() {
        return this.current().image();
    }

    /**
     * Describes the program without naming a key.
     *
     * @return a fixed text
     */
    @NotNull
    @Override
    public String toString() {
        return "HostedProgram";
    }
}
