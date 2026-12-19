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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.Program;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Program of compiled text and hand-written scripts that counts what is asked of it.
 *
 * <p>It is filled before the first execution and not changed afterwards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestProgram implements ScriptProgram {

    /**
     * Scripts of computed keys.
     */
    @NotNull
    private final Map<XiniPath, Supplier<CompiledScript>> keys = new HashMap<>();

    /**
     * Scripts of checks.
     */
    @NotNull
    private final Map<XiniPath, CompiledScript> checks = new HashMap<>();

    /**
     * Functions.
     */
    @NotNull
    private final Map<XiniPath, CompiledFunction> functions = new HashMap<>();

    /**
     * Paths of the functions with secret results.
     */
    @NotNull
    private final Set<XiniPath> secrets = new HashSet<>();

    /**
     * Paths of the volatile functions.
     */
    @NotNull
    private final Set<XiniPath> volatiles = new HashSet<>();

    /**
     * Keys each function can write, by the path of the function.
     */
    @NotNull
    private final Map<XiniPath, Set<XiniPath>> targets = new HashMap<>();

    /**
     * Number of look-ups.
     */
    @NotNull
    private final AtomicInteger lookUps = new AtomicInteger();

    /**
     * Number of opened environments.
     */
    @NotNull
    private final AtomicInteger opened = new AtomicInteger();

    /**
     * Whether the load has errors.
     */
    private boolean errors;

    /**
     * What happens before an environment is opened.
     */
    @NotNull
    private Runnable opening = () -> { };

    /**
     * Cells the environments are opened from, or {@code null} for the plain overlay environment.
     */
    @Nullable
    private ComputedCells cells;

    /**
     * Returns the path of a name.
     *
     * @param name dotted name
     * @return its path
     */
    @NotNull
    static XiniPath path(@NotNull final String name) {
        return XiniPath.parse(name);
    }

    /**
     * Returns a request for computed keys.
     *
     * @param names dotted names
     * @return the request
     */
    @NotNull
    public static ExecutionRequest evaluate(@NotNull final String... names) {
        final List<XiniPath> paths = new ArrayList<>();
        for (final String name : names) {
            paths.add(path(name));
        }
        return ExecutionRequest.evaluate(paths);
    }

    /**
     * Compiles the function {@code t} of a script block as the body of a computed value.
     *
     * @param items items of the block
     * @return the compiled script
     */
    @NotNull
    public static CompiledScript compiled(@NotNull final String items) {
        return compiled(items, false);
    }

    /**
     * Compiles the function {@code t} of a script block of version 1.1 as the body of a computed value.
     *
     * @param items items of the block
     * @return the compiled script
     */
    @NotNull
    public static CompiledScript newer(@NotNull final String items) {
        final Program program = Program.newer(items);
        return ClosureBackend.create(program).compileBody(program.body("t"), "server.port", false, false);
    }

    /**
     * Compiles the function {@code t} of a script block as the body of a computed value.
     *
     * @param items items of the block
     * @param secret whether the value is secret
     * @return the compiled script
     */
    @NotNull
    static CompiledScript compiled(@NotNull final String items, final boolean secret) {
        final Program program = Program.of(items);
        return ClosureBackend.create(program).compileBody(program.body("t"), "server.port", secret, false);
    }

    /**
     * Compiles the function {@code t} of a script block whose host calls compile, as the body of a computed value.
     *
     * @param items items of the block
     * @param secret whether the value is secret
     * @return the compiled script
     */
    @NotNull
    static CompiledScript hosted(@NotNull final String items, final boolean secret) {
        final Program program = Program.of(items).withExterns();
        return ClosureBackend.create(program).compileBody(program.body("t"), "server.port", secret, false);
    }

    /**
     * Compiles the function {@code t} of a script block whose host calls compile, as a function.
     *
     * @param items items of the block
     * @return the compiled function
     */
    @NotNull
    static CompiledFunction hostedFunction(@NotNull final String items) {
        final Program program = Program.of(items).withExterns();
        return ClosureBackend.create(program).compileFunction(program.item("t"));
    }

    /**
     * Compiles the function {@code t} of a script block as a function.
     *
     * @param items items of the block
     * @return the compiled function
     */
    @NotNull
    static CompiledFunction compiledFunction(@NotNull final String items) {
        final Program program = Program.of(items);
        return ClosureBackend.create(program).compileFunction(program.item("t"));
    }

    /**
     * Returns the failure of a trapped outcome.
     *
     * @param outcome outcome
     * @return its failure
     */
    @NotNull
    static ScriptFailure failure(@NotNull final ScriptOutcome outcome) {
        assertThat(outcome).isInstanceOf(ScriptOutcome.Trapped.class);
        return ((ScriptOutcome.Trapped) outcome).failure();
    }

    /**
     * Describes an outcome by its value or the id of its code.
     *
     * @param outcome outcome
     * @return the canonical text of the value, {@code nothing}, {@code error} with its value, or the code
     */
    @NotNull
    public static String show(@NotNull final ScriptOutcome outcome) {
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().text();
            case ScriptOutcome.Nothing _ -> "nothing";
            case ScriptOutcome.ReturnedError error -> "error " + error.error().text();
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id();
        };
    }

    /**
     * Adds a computed key.
     *
     * @param name dotted name
     * @param script its script
     * @return this program
     */
    @NotNull
    public TestProgram key(@NotNull final String name, @NotNull final CompiledScript script) {
        return this.lazyKey(name, () -> script);
    }

    /**
     * Adds a computed key with a hand-written script.
     *
     * @param name dotted name
     * @param body what the script does
     * @return this program
     */
    @NotNull
    TestProgram key(@NotNull final String name, @NotNull final Body body) {
        return this.key(name, new HandWritten(body, false, false));
    }

    /**
     * Adds a computed key that is compiled at each look-up.
     *
     * @param name dotted name
     * @param compiler supplier of its script
     * @return this program
     */
    @NotNull
    TestProgram lazyKey(@NotNull final String name, @NotNull final Supplier<CompiledScript> compiler) {
        this.keys.put(path(name), compiler);
        return this;
    }

    /**
     * Adds a check.
     *
     * @param name dotted name
     * @param script its script
     * @return this program
     */
    @NotNull
    TestProgram check(@NotNull final String name, @NotNull final CompiledScript script) {
        this.checks.put(path(name), script);
        return this;
    }

    /**
     * Adds a function.
     *
     * @param name dotted name
     * @param function the function
     * @param secret whether its results are secret
     * @return this program
     */
    @NotNull
    TestProgram function(@NotNull final String name, @NotNull final CompiledFunction function, final boolean secret) {
        this.functions.put(path(name), function);
        if (secret) {
            this.secrets.add(path(name));
        }
        return this;
    }

    /**
     * Marks a function as volatile.
     *
     * @param name dotted name
     * @return this program
     */
    @NotNull
    TestProgram volatileFunction(@NotNull final String name) {
        this.volatiles.add(path(name));
        return this;
    }

    /**
     * Sets the keys a function and every {@code mut fn} it calls can write.
     *
     * @param name dotted name of the function
     * @param keys dotted names of the keys
     * @return this program
     */
    @NotNull
    TestProgram writes(@NotNull final String name, @NotNull final String... keys) {
        final Set<XiniPath> paths = new LinkedHashSet<>();
        for (final String key : keys) {
            paths.add(path(key));
        }
        this.targets.put(path(name), Collections.unmodifiableSet(paths));
        return this;
    }

    /**
     * Makes the load one with errors.
     *
     * @return this program
     */
    @NotNull
    TestProgram withErrors() {
        this.errors = true;
        return this;
    }

    /**
     * Sets what happens before an environment is opened.
     *
     * @param action action of every further opening
     * @return this program
     */
    @NotNull
    TestProgram opening(@NotNull final Runnable action) {
        this.opening = action;
        return this;
    }

    /**
     * Opens every later environment from memo cells.
     *
     * @param state cells of the state the runs read
     * @return this program
     */
    @NotNull
    TestProgram cells(@NotNull final ComputedCells state) {
        this.cells = state;
        return this;
    }

    /**
     * Returns the number of look-ups of a script or function.
     *
     * @return number of requests
     */
    int lookUps() {
        return this.lookUps.get();
    }

    /**
     * Returns the number of environments opened.
     *
     * @return number of started targets
     */
    int opened() {
        return this.opened.get();
    }

    /**
     * Reports what {@link #withErrors()} has set.
     *
     * @return {@code true} for a load with errors
     */
    @Override
    public boolean hasErrors() {
        return this.errors;
    }

    /**
     * Counts the look-up and returns the script of a key.
     *
     * @param key path of the key
     * @return its script, or {@code null} for none
     */
    @Nullable
    @Override
    public CompiledScript computed(@NotNull final XiniPath key) {
        this.lookUps.incrementAndGet();
        final Supplier<CompiledScript> compiler = this.keys.get(key);
        return compiler == null ? null : compiler.get();
    }

    /**
     * Counts the look-up and returns the script of a check.
     *
     * @param check path of the check
     * @return its script, or {@code null} for none
     */
    @Nullable
    @Override
    public CompiledScript check(@NotNull final XiniPath check) {
        this.lookUps.incrementAndGet();
        return this.checks.get(check);
    }

    /**
     * Counts the look-up and returns a function.
     *
     * @param function path of the function
     * @return the function, or {@code null} for none
     */
    @Nullable
    @Override
    public CompiledFunction function(@NotNull final XiniPath function) {
        this.lookUps.incrementAndGet();
        return this.functions.get(function);
    }

    /**
     * Reports whether a function was added as secret.
     *
     * @param function path of the function
     * @return {@code true} for a secret function
     */
    @Override
    public boolean isSecretFunction(@NotNull final XiniPath function) {
        return this.secrets.contains(function);
    }

    /**
     * Reports whether a function was marked as volatile.
     *
     * @param function path of the function
     * @return {@code true} for a volatile function
     */
    @Override
    public boolean isVolatileFunction(@NotNull final XiniPath function) {
        return this.volatiles.contains(function);
    }

    /**
     * Returns the keys set with {@link #writes(String, String...)}.
     *
     * @param function path of the function
     * @return the keys, empty for a function without any
     */
    @NotNull
    @Override
    public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
        return this.targets.getOrDefault(function, Set.of());
    }

    /**
     * Counts and opens an environment over the overlay.
     *
     * @param request request of the run
     * @return a new environment
     */
    @NotNull
    @Override
    public RunEnvironment open(@NotNull final ExecutionRequest request) {
        this.opened.incrementAndGet();
        this.opening.run();
        final ComputedCells from = this.cells;
        return from == null ? new Overlay(request) : from.open(this, request);
    }

    /**
     * Work of a hand-written script.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Body {

        /**
         * Computes the value.
         *
         * @param context execution context
         * @param environment environment of the run
         * @return the value, or {@code null} for none
         */
        @Nullable
        XiniValue run(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment);
    }

    /**
     * Hand-written script.
     *
     * @param body what it does
     * @param isSecret whether its value is secret
     * @param isVolatile whether its value is volatile
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HandWritten(@NotNull Body body, boolean isSecret, boolean isVolatile) implements CompiledScript {

        /**
         * Runs the body.
         *
         * @param context execution context
         * @param environment environment of the run
         * @return what the body gives
         */
        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ExecutionContext context,
                                  @NotNull final ScriptEnvironment environment) {
            return this.body.run(context, environment);
        }
    }

    /**
     * Hand-written function without parameters.
     *
     * @param signature its signature
     * @param body what it does
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HandWrittenFunction(@NotNull FunctionSignature signature,
                               @NotNull Supplier<CallOutcome> body) implements CompiledFunction {

        /**
         * Runs the body.
         *
         * @param context execution context
         * @param environment environment of the run
         * @param arguments arguments, which the body does not see
         * @return what the body gives
         */
        @NotNull
        @Override
        public CallOutcome call(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                                @NotNull final List<XiniValue> arguments) {
            return this.body.get();
        }
    }

    /**
     * Environment that reads the overlay of the request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Overlay implements RunEnvironment {

        /**
         * Request of the run.
         */
        @NotNull
        private final ExecutionRequest request;

        /**
         * Paths in the order of the reads.
         */
        @NotNull
        private final List<XiniPath> reads = new ArrayList<>();

        /**
         * Active levels of the run.
         */
        @NotNull
        private final ActiveLevels levels = new ActiveLevels();

        /**
         * Creates an environment.
         *
         * @param request request of the run
         */
        private Overlay(@NotNull final ExecutionRequest request) {
            this.request = request;
        }

        /**
         * Records the read and looks into the overlay.
         *
         * @param context execution context
         * @param path requested path
         * @param definingFile file of an {@code m::} read, or {@code null}
         * @return the value of the overlay, or {@code null} for none
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            this.reads.add(path);
            return this.request.overlay().get(path);
        }

        /**
         * Returns the counter of active levels of this run.
         *
         * @return the counter shared by every body of the run
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return this.levels;
        }

        /**
         * Returns the length limit of the request.
         *
         * @return greatest length
         */
        @Override
        public int maxLength() {
            return this.request.limits().maxLength();
        }

        /**
         * Returns the recorded reads.
         *
         * @return paths in the order of the reads
         */
        @NotNull
        @Override
        public List<XiniPath> reads() {
            return this.reads;
        }
    }
}
