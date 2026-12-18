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
package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Commits the writes of mutating calls the way the facade does: the writes of a call that ends with a value are applied
 * to the data of the state, and the cells of the next state are derived with the written paths as the changed ones.
 *
 * <p>A trapped call commits nothing. Every state has its own program and executor over the scripts of one load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Transactions implements AutoCloseable {

    /**
     * The load whose scripts every state runs.
     */
    @NotNull
    private final LoadFixture load;

    /**
     * Executors of every state, closed together.
     */
    @NotNull
    private final List<ScriptExecutor> executors = new ArrayList<>();

    /**
     * Cells of the current state.
     */
    @NotNull
    private ComputedCells cells;

    /**
     * Executor of the current state.
     */
    @NotNull
    private ScriptExecutor executor;

    /**
     * Starts at the first state of a load.
     *
     * @param load the load, without errors
     */
    Transactions(@NotNull final LoadFixture load) {
        this.load = load;
        this.cells = load.cells;
        this.executor = this.open(load.cells);
    }

    /**
     * Calls a function in the current state and commits its writes if it ends with a value or with nothing.
     *
     * @param function dotted path of the function
     * @param arguments arguments
     * @return the outcome of the call
     */
    @NotNull
    ScriptOutcome call(@NotNull final String function, @NotNull final XiniValue... arguments) {
        final ScriptOutcome outcome = this.cells.run(this.executor,
                ExecutionRequest.call(XiniPath.parse(function), List.of(arguments))).single();
        final boolean commits = outcome instanceof ScriptOutcome.Value || outcome instanceof ScriptOutcome.Nothing;
        if (commits && !outcome.writes().isEmpty()) {
            final Map<XiniPath, XiniValue> written = new HashMap<>();
            for (final KeyWrite write : outcome.writes()) {
                written.put(write.path(), write.value());
            }
            final ConfigurationView next = new Written(this.cells.view(), written);
            this.cells = this.cells.derive(next, List.copyOf(written.keySet()));
            this.executor = this.open(this.cells);
        }
        return outcome;
    }

    /**
     * Reads a computed key through the cells of the current state.
     *
     * @param key dotted path
     * @return the outcome
     */
    @NotNull
    ScriptOutcome read(@NotNull final String key) {
        return this.cells.run(this.executor, ExecutionRequest.evaluate(XiniPath.parse(key))).single();
    }

    /**
     * Evaluates a computed key of the current state with empty cells of its own, so no memo answers.
     *
     * @param key dotted path
     * @param overlay values that replace data keys
     * @return the outcome
     */
    @NotNull
    ScriptOutcome fresh(@NotNull final String key, @NotNull final Map<XiniPath, XiniValue> overlay) {
        final ComputedCells empty = ComputedCells.create(this.cells.view());
        try (ScriptExecutor fresh = this.load.executor(this.load.scripts.program(this.load.queries, empty))) {
            return empty.run(fresh, ExecutionRequest.evaluate(XiniPath.parse(key)).withOverlay(overlay)).single();
        }
    }

    /**
     * Returns the cells of the current state.
     *
     * @return the cells
     */
    @NotNull
    ComputedCells cells() {
        return this.cells;
    }

    /**
     * Opens an executor over the program of a state.
     *
     * @param state cells of the state
     * @return the executor, closed with this harness
     */
    @NotNull
    private ScriptExecutor open(@NotNull final ComputedCells state) {
        final ScriptExecutor opened = this.load.executor(this.load.scripts.program(this.load.queries, state));
        this.executors.add(opened);
        return opened;
    }

    /**
     * Closes the executors of every state.
     */
    @Override
    public void close() {
        for (final ScriptExecutor opened : this.executors) {
            opened.close();
        }
    }

    /**
     * The data of a state with committed writes applied to the winning definitions of the written keys.
     *
     * @param base data before the writes
     * @param written written values by path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Written(@NotNull ConfigurationView base, @NotNull Map<XiniPath, XiniValue> written)
            implements ConfigurationView {

        /**
         * Returns the winning entry, with its written value.
         *
         * @param path path of the key
         * @return the entry, or {@code null}
         */
        @Nullable
        @Override
        public Entry entry(@NotNull final XiniPath path) {
            return this.apply(this.base.entry(path));
        }

        /**
         * Returns the entry of one definition, with the written value if it is the winning one.
         *
         * @param path path of the key
         * @param definingFile file of the definition
         * @return the entry, or {@code null}
         */
        @Nullable
        @Override
        public Entry entry(@NotNull final XiniPath path, @NotNull final ResourceId definingFile) {
            final Entry winner = this.base.entry(path);
            final Entry entry = this.base.entry(path, definingFile);
            return winner != null && entry != null && winner.file().equals(entry.file()) ? this.apply(entry) : entry;
        }

        /**
         * Lists the keys of a section.
         *
         * @param section path of the section
         * @return the names
         */
        @NotNull
        @Override
        public List<String> keys(@NotNull final XiniPath section) {
            return this.base.keys(section);
        }

        /**
         * Lists the subsections of a section.
         *
         * @param section path of the section
         * @return the names
         */
        @NotNull
        @Override
        public List<String> sections(@NotNull final XiniPath section) {
            return this.base.sections(section);
        }

        /**
         * Reports whether a path is a section.
         *
         * @param path the path
         * @return whether it is one
         */
        @Override
        public boolean isSection(@NotNull final XiniPath path) {
            return this.base.isSection(path);
        }

        /**
         * Reports whether a key accepts a write.
         *
         * @param key the key
         * @return the answer of the base
         */
        @Override
        public boolean acceptsWrite(@NotNull final XiniPath key) {
            return this.base.acceptsWrite(key);
        }

        /**
         * Replaces the value of a written entry.
         *
         * @param entry entry of the base, or {@code null}
         * @return the entry with its written value, or {@code entry} unchanged
         */
        @Nullable
        private Entry apply(@Nullable final Entry entry) {
            final XiniValue value = entry == null ? null : this.written.get(entry.path());
            return value == null ? entry : new Entry(entry.path(), entry.file(), entry.form(), entry.secret(),
                    entry.scriptsRun(), value);
        }
    }
}
