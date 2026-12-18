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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Supplies an executor with the compiled scripts of one load.
 *
 * <p>The methods that return a compiled form may compile it. The executor calls them on the thread that asks for the
 * execution and outside every limit, like the checks of a load. A
 * {@link de.splatgames.aether.nodes.control.CancelledException} they throw ends the target as cancelled. Any other
 * {@link RuntimeException} ends it as an internal failure. The executor cannot know yet whether the script is secret,
 * so it treats the target as secret and withholds the exception except for its class name. Only a function that
 * {@link #isSecretFunction} has already called open keeps the exception as the cause.
 *
 * <h2>Thread safety</h2>
 * Implementations are thread-safe, and the answers about one path never change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InProcessExecutor
 */
@ApiStatus.Experimental
public interface ScriptProgram {

    /**
     * Reports whether the load has errors, in which case nothing of it may run.
     *
     * @return {@code true} if at least one error was reported
     */
    boolean hasErrors();

    /**
     * Returns the script that computes the value of a key.
     *
     * @param key path of a key
     * @return the compiled script, or {@code null} if no computed key has this path
     */
    @Nullable
    CompiledScript computed(@NotNull final XiniPath key);

    /**
     * Returns the script of one file's definition of a computed key, as a read through {@code m::} evaluates it.
     *
     * <p>The definition need not be the one that wins in the whole load. The default knows no definition of a single
     * file and returns {@code null}; a program that serves {@code m::} reads of overridden definitions answers here.
     *
     * @param key path of a key
     * @param definingFile file whose definition is asked for
     * @return the compiled script, or {@code null} if that file defines no computed key with this path
     */
    @Nullable
    default CompiledScript computed(@NotNull final XiniPath key, @NotNull final ResourceId definingFile) {
        return null;
    }

    /**
     * Returns the script of a check.
     *
     * @param check path of a check
     * @return the compiled script, or {@code null} if no check has this path
     */
    @Nullable
    CompiledScript check(@NotNull final XiniPath check);

    /**
     * Returns a function the host may call.
     *
     * @param function path of a function
     * @return the compiled function, or {@code null} if no such function has this path
     */
    @Nullable
    CompiledFunction function(@NotNull final XiniPath function);

    /**
     * Reports whether the results of a function are secret.
     *
     * @param function path of a function
     * @return {@code true} if they are, {@code false} also if no function has this path
     */
    boolean isSecretFunction(@NotNull final XiniPath function);

    /**
     * Reports whether two calls of a function with equal arguments may give different results in one load.
     *
     * <p>A function is volatile when it, or anything it calls, reads the clock, draws a random number or calls a host
     * function declared {@code @volatile}. The outcome of a call of a volatile function is marked as volatile and is
     * never memoised.
     *
     * @param function path of a function
     * @return {@code true} if it is, {@code false} also if no function has this path
     */
    boolean isVolatileFunction(@NotNull final XiniPath function);

    /**
     * Returns the keys a function can write, so that a call is refused before it runs when the host does not grant
     * one of them.
     *
     * <p>The keys are the static targets of the winning definition and of every {@code mut fn} it can call, through
     * any number of calls. The executor asks only for a function whose signature is mutating.
     *
     * @param function path of a function
     * @return the keys; empty for a function that writes nothing or is not known
     */
    @NotNull
    @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function);

    /**
     * Names what the script of a computed key takes from files.
     *
     * <p>A caller that must reproduce the key without its files asks this to learn what the key needs besides itself:
     * the keys it reads in the definition that the configuration uses, the units it names, and the declarations of
     * files it calls, which nobody can carry along. Built-in functions, host functions and host constants are no
     * references.
     *
     * <p>A program that does not know answers with a single {@link ScriptReference.Unsupported}, so that the answer
     * "not known" is never taken for "nothing".
     *
     * @param key absolute path of a computed key
     * @return the references in the order of their first mention; empty for a key whose file runs no script, because
     *         nothing needs resolving there
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    default @Unmodifiable List<ScriptReference> referencesOf(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        return List.of(new ScriptReference.Unsupported("a script of a program that does not say what it needs"));
    }

    /**
     * Opens the configuration view for one target.
     *
     * @param request request the target belongs to, with its limits and overlay
     * @return a new environment that no other run uses
     */
    @NotNull
    RunEnvironment open(@NotNull final ExecutionRequest request);

    /**
     * Returns the state this program answers for, as data another process can rebuild.
     *
     * <p>An executor that runs scripts outside this process needs it; one that runs them here never asks. The image
     * belongs to the program's state: two calls for one state return the same image.
     *
     * @return the image, or {@code null} if this program cannot describe its state; the default
     */
    @Nullable
    default StateImage image() {
        return null;
    }
}
