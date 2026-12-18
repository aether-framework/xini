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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A program, the cells of its current state and an executor, for tests of the memo cells.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CellsFixture implements AutoCloseable {

    /**
     * Scripts of the keys.
     */
    @NotNull
    final TestProgram program = new TestProgram();

    /**
     * Cells of the current state, or {@code null} before {@link #start}.
     */
    @Nullable
    private ComputedCells cells;

    /**
     * Executor of the program, or {@code null} before {@link #start}.
     */
    @Nullable
    private ScriptExecutor executor;

    /**
     * Opens the first state on a caller-thread executor.
     *
     * @param view data of the state
     * @return this fixture
     */
    @NotNull
    CellsFixture start(@NotNull final MapView view) {
        return this.start(view, InProcessExecutor.callerThread(this.program));
    }

    /**
     * Opens the first state.
     *
     * @param view data of the state
     * @param runner executor of {@link #program}
     * @return this fixture
     */
    @NotNull
    CellsFixture start(@NotNull final MapView view, @NotNull final ScriptExecutor runner) {
        this.cells = ComputedCells.create(view);
        this.program.cells(this.cells);
        this.executor = runner;
        return this;
    }

    /**
     * Returns the cells of the current state.
     *
     * @return the cells
     */
    @NotNull
    ComputedCells cells() {
        return Objects.requireNonNull(this.cells, "cells");
    }

    /**
     * Returns the executor.
     *
     * @return the executor
     */
    @NotNull
    ScriptExecutor executor() {
        return Objects.requireNonNull(this.executor, "executor");
    }

    /**
     * Reads one key through the cells.
     *
     * @param key dotted path
     * @return its outcome
     */
    @NotNull
    ScriptOutcome read(@NotNull final String key) {
        return this.run(TestProgram.evaluate(key));
    }

    /**
     * Runs one request with one target through the cells.
     *
     * @param request request
     * @return its outcome
     */
    @NotNull
    ScriptOutcome run(@NotNull final ExecutionRequest request) {
        return this.cells().run(this.executor(), request).single();
    }

    /**
     * Publishes the next state.
     *
     * @param next data of the next state
     * @param changed changed dotted paths
     */
    void change(@NotNull final MapView next, @NotNull final String... changed) {
        final List<XiniPath> paths = new ArrayList<>();
        for (final String name : changed) {
            paths.add(XiniPath.parse(name));
        }
        this.cells = this.cells().derive(next, paths);
        this.program.cells(this.cells);
    }

    /**
     * Returns the settled cell of a key.
     *
     * @param key dotted path
     * @return the cell, or {@code null}
     */
    @Nullable
    ComputedCell settled(@NotNull final String key) {
        return this.cells().settled(XiniPath.parse(key));
    }

    /**
     * Returns how often a key was evaluated.
     *
     * @param key dotted path
     * @return the count
     */
    long evaluations(@NotNull final String key) {
        return this.cells().log().evaluations(XiniPath.parse(key));
    }

    /**
     * Returns how often a cell answered a read of a key.
     *
     * @param key dotted path
     * @return the count
     */
    long hits(@NotNull final String key) {
        return this.cells().log().hits(XiniPath.parse(key));
    }

    /**
     * Creates a body that returns the sum of the integer keys it reads, in order.
     *
     * @param names dotted paths
     * @return the body
     */
    @NotNull
    static TestProgram.Body sum(@NotNull final String... names) {
        return (context, environment) -> {
            long total = 0L;
            for (final String name : names) {
                total += number(read(context, environment, name));
            }
            return XiniValue.of(total);
        };
    }

    /**
     * Reads one key through an environment.
     *
     * @param context context
     * @param environment environment
     * @param name dotted path
     * @return the value
     */
    @Nullable
    static XiniValue read(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                          @NotNull final String name) {
        return environment.read(context, XiniPath.parse(name));
    }

    /**
     * Returns an integer value as a long.
     *
     * @param value an integer value
     * @return its number
     */
    static long number(@Nullable final XiniValue value) {
        return ((XiniValue.Int) Objects.requireNonNull(value, "value")).value().longValueExact();
    }

    /**
     * Closes the executor.
     */
    @Override
    public void close() {
        if (this.executor != null) {
            this.executor.close();
        }
    }
}
