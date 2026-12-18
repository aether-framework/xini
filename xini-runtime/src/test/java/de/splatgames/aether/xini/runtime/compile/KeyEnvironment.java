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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * An environment of data keys and computed keys that charges reads as the language says and keeps computed values.
 *
 * <p>A data read charges nothing. A computed read charges one step; the first one evaluates the body inside one call
 * level and with this environment, so that nested bodies share its counter of active levels. Every read is recorded
 * with its defining file. One environment serves one top-level evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyEnvironment implements ScriptEnvironment {

    /**
     * Values of data keys.
     */
    @NotNull
    private final Map<XiniPath, XiniValue> data = new HashMap<>();

    /**
     * Bodies of computed keys.
     */
    @NotNull
    private final Map<XiniPath, CompiledScript> computed = new HashMap<>();

    /**
     * Values of computed keys that have been evaluated.
     */
    @NotNull
    private final Map<XiniPath, XiniValue> settled = new HashMap<>();

    /**
     * Reads in their order, each as path and defining file.
     */
    @NotNull
    private final List<String> reads = new ArrayList<>();

    /**
     * Active levels of the evaluation.
     */
    @NotNull
    private final ActiveLevels levels = new ActiveLevels();

    /**
     * Called with the active levels at every read, before anything is charged.
     */
    @NotNull
    private IntConsumer probe = _ -> {
    };

    /**
     * Whether computed values are kept.
     */
    private boolean keeping = true;

    /**
     * Adds a data key.
     *
     * @param path path of the key
     * @param value its value
     * @return this environment
     */
    @NotNull
    KeyEnvironment data(@NotNull final String path, @NotNull final XiniValue value) {
        this.data.put(XiniPath.parse(path), value);
        return this;
    }

    /**
     * Adds a computed key.
     *
     * @param path path of the key
     * @param script its body
     * @return this environment
     */
    @NotNull
    KeyEnvironment computed(@NotNull final String path, @NotNull final CompiledScript script) {
        this.computed.put(XiniPath.parse(path), script);
        return this;
    }

    /**
     * Sets what observes the active levels at every read.
     *
     * @param observer observer
     * @return this environment
     */
    @NotNull
    KeyEnvironment probe(@NotNull final IntConsumer observer) {
        this.probe = observer;
        return this;
    }

    /**
     * Stops keeping computed values, so that every read of a computed key evaluates it.
     *
     * @return this environment
     */
    @NotNull
    KeyEnvironment forgetful() {
        this.keeping = false;
        return this;
    }

    /**
     * Returns the recorded reads.
     *
     * @return each read as its path, followed by {@code @} and the defining file if there is one
     */
    @NotNull
    List<String> reads() {
        return List.copyOf(this.reads);
    }

    /**
     * Reads a data key for free and a computed key for one step, evaluating it on the first read.
     *
     * @param context active execution context
     * @param path path to read
     * @param definingFile file of an {@code m::} read, or {@code null}
     * @return the value, or {@code null} for an absent key
     */
    @Nullable
    @Override
    public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                          @Nullable final ResourceId definingFile) {
        this.probe.accept(this.levels.active());
        this.reads.add(definingFile == null ? path.toString() : path + "@" + definingFile);
        final CompiledScript script = this.computed.get(path);
        if (script == null) {
            return this.data.get(path);
        }
        context.step();
        final XiniValue kept = this.settled.get(path);
        if (kept != null) {
            return kept;
        }
        context.enterCall(new GuestCallSite(path.toString(), null));
        final XiniValue value;
        try {
            value = script.evaluate(context, this);
        } finally {
            context.exitCall();
        }
        if (this.keeping && value != null) {
            this.settled.put(path, value);
        }
        return value;
    }

    /**
     * Returns the counter of the evaluation.
     *
     * @return the counter shared by every body this environment evaluates
     */
    @NotNull
    @Override
    public ActiveLevels levels() {
        return this.levels;
    }

    /**
     * Returns the length limit of the compile tests.
     *
     * @return {@link CompileSupport#MAX_LENGTH}
     */
    @Override
    public int maxLength() {
        return CompileSupport.MAX_LENGTH;
    }
}
