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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Runs a worker's own load in process and keeps the setup and the executor the load asked for.
 *
 * <p>The worker loads the files it received through the facade with one of these as the executor factory. The load
 * calls {@link #create(ExecutorSetup)} once when its files run scripts; the worker then answers its request with the
 * same executor, so the work the load already did stays memoised. The worker closes the factory after the run.
 *
 * <h2>Thread safety</h2>
 * Thread-safe; one instance serves one run of one worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CapturingFactory implements ScriptExecutorFactory {

    /**
     * Setup of the load, or null before the load asked for an executor.
     */
    @Nullable
    private ExecutorSetup setup;

    /**
     * Executor handed to the load, or null before the load asked for one.
     */
    @Nullable
    private ScriptExecutor executor;

    /**
     * Creates a factory that has captured nothing yet.
     */
    public CapturingFactory() {
    }

    /**
     * Creates an in-process executor for the setup and keeps both.
     *
     * @param setup program and policy of the load
     * @return the in-process executor
     * @throws NullPointerException if {@code setup} is {@code null}
     * @throws IllegalStateException if the load asked twice
     */
    @NotNull
    @Override
    public synchronized ScriptExecutor create(@NotNull final ExecutorSetup setup) {
        Objects.requireNonNull(setup, "setup");
        if (this.setup != null) {
            throw new IllegalStateException("the load asked for a second executor");
        }
        final ScriptExecutor created = InProcessExecutor.create(setup.program(), setup.policy());
        this.setup = setup;
        this.executor = created;
        return created;
    }

    /**
     * Returns the captured setup.
     *
     * @return the setup, or {@code null} when the load ran no script
     */
    @Nullable
    public synchronized ExecutorSetup setup() {
        return this.setup;
    }

    /**
     * Returns the captured executor.
     *
     * @return the executor, or {@code null} when the load ran no script
     */
    @Nullable
    public synchronized ScriptExecutor executor() {
        return this.executor;
    }

    /**
     * Closes the captured executor, if any.
     */
    public synchronized void close() {
        if (this.executor != null) {
            this.executor.close();
        }
    }

    /**
     * Names the factory.
     *
     * @return {@code worker-capture}
     */
    @NotNull
    @Override
    public String toString() {
        return "worker-capture";
    }
}
