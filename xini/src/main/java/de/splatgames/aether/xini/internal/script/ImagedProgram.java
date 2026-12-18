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

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.internal.state.LiveView;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.runtime.eval.ImageFile;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Answers for the program of one script state and describes that state as a {@link StateImage}.
 *
 * <p>Every question of the program goes to the compiled program of the state unchanged. The image is built on the first
 * {@link #image()} and kept, since the state does not change: the files of the load in load order with their texts and
 * effective modes, the quantity types they declare, the live changes of the state, its computed keys and, lazily, the
 * declared type of a key. The changes keep the order in which they were made, because keys the files do not define are
 * listed in it, and a secret one stays marked as secret. A state with a live script value or more keys than a request
 * may name has no image and reports {@code null}.
 *
 * <p>Safe for concurrent use: the delegate and the query evaluator are, and the image is published through a volatile
 * field; two threads that race build equal images and one of them wins.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImagedProgram implements ScriptProgram {

    /**
     * Compiled program of the state.
     */
    @NotNull
    private final ScriptProgram delegate;

    /**
     * Load the state belongs to.
     */
    @NotNull
    private final LoadKey load;

    /**
     * Evaluator of the load.
     */
    @NotNull
    private final QueryEvaluator queries;

    /**
     * Data of the state, live changes included.
     */
    @NotNull
    private final ConfigurationView view;

    /**
     * Script limits of the loader, shipped with the image.
     */
    @NotNull
    private final ScriptLimits limits;

    /**
     * Image once built; {@link #NO_IMAGE} for a state without one.
     */
    @Nullable
    private volatile Object image;

    /**
     * Marks a state that has no image.
     */
    @NotNull
    private static final Object NO_IMAGE = new Object();

    /**
     * Wraps the compiled program of one state.
     *
     * @param delegate compiled program of the state
     * @param load load the state belongs to
     * @param queries evaluator of the load
     * @param view data of the state, live changes included
     * @param limits script limits of the loader
     * @throws NullPointerException if an argument is {@code null}
     */
    ImagedProgram(@NotNull final ScriptProgram delegate, @NotNull final LoadKey load,
                  @NotNull final QueryEvaluator queries, @NotNull final ConfigurationView view,
                  @NotNull final ScriptLimits limits) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.load = Objects.requireNonNull(load, "load");
        this.queries = Objects.requireNonNull(queries, "queries");
        this.view = Objects.requireNonNull(view, "view");
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Tells whether the scripts of the load have errors.
     *
     * @return the answer of the compiled program
     */
    @Override
    public boolean hasErrors() {
        return this.delegate.hasErrors();
    }

    /**
     * Returns the script of a computed key.
     *
     * @param key absolute path
     * @return the answer of the compiled program
     */
    @Nullable
    @Override
    public CompiledScript computed(@NotNull final XiniPath key) {
        return this.delegate.computed(key);
    }

    /**
     * Returns the script of a computed key as one file defines it.
     *
     * @param key absolute path
     * @param definingFile the file whose definition is meant
     * @return the answer of the compiled program
     */
    @Nullable
    @Override
    public CompiledScript computed(@NotNull final XiniPath key, @NotNull final ResourceId definingFile) {
        return this.delegate.computed(key, definingFile);
    }

    /**
     * Returns the script of a check.
     *
     * @param check absolute path of the check
     * @return the answer of the compiled program
     */
    @Nullable
    @Override
    public CompiledScript check(@NotNull final XiniPath check) {
        return this.delegate.check(check);
    }

    /**
     * Returns a function.
     *
     * @param function absolute path of the function
     * @return the answer of the compiled program
     */
    @Nullable
    @Override
    public CompiledFunction function(@NotNull final XiniPath function) {
        return this.delegate.function(function);
    }

    /**
     * Tells whether the results of a function are secret.
     *
     * @param function absolute path of the function
     * @return the answer of the compiled program
     */
    @Override
    public boolean isSecretFunction(@NotNull final XiniPath function) {
        return this.delegate.isSecretFunction(function);
    }

    /**
     * Tells whether a function is volatile.
     *
     * @param function absolute path of the function
     * @return the answer of the compiled program
     */
    @Override
    public boolean isVolatileFunction(@NotNull final XiniPath function) {
        return this.delegate.isVolatileFunction(function);
    }

    /**
     * Returns the keys a function can write.
     *
     * @param function absolute path of the function
     * @return the answer of the compiled program
     */
    @NotNull
    @Override
    public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
        return this.delegate.writeTargets(function);
    }

    /**
     * Names what a computed key takes from files, as the wrapped program does.
     *
     * @param key absolute path of a computed key
     * @return the references
     */
    @NotNull
    @Override
    public @Unmodifiable List<ScriptReference> referencesOf(@NotNull final XiniPath key) {
        return this.delegate.referencesOf(key);
    }

    /**
     * Opens the configuration view for one target.
     *
     * @param request the request of the run
     * @return the environment of the compiled program
     */
    @NotNull
    @Override
    public RunEnvironment open(@NotNull final ExecutionRequest request) {
        return this.delegate.open(request);
    }

    /**
     * Returns the image of the state, building it once.
     *
     * @return the image, or {@code null} if a live change holds a script or the state is too large
     */
    @Nullable
    @Override
    public StateImage image() {
        Object known = this.image;
        if (known == null) {
            final StateImage built = this.build();
            known = built == null ? NO_IMAGE : built;
            this.image = known;
        }
        return known == NO_IMAGE ? null : (StateImage) known;
    }

    /**
     * Builds the image of the state.
     *
     * @return the image, or {@code null} if the state has none
     */
    @Nullable
    private StateImage build() {
        final Map<XiniPath, XiniValue> changes = new LinkedHashMap<>();
        final Set<XiniPath> removed = new LinkedHashSet<>();
        if (!this.collect(changes, removed)) {
            return null;
        }
        final Set<XiniPath> computed = this.computedKeys();
        if (computed == null) {
            return null;
        }
        final List<XiniDocument> documents = this.queries.get(XiniModelQueries.SOURCE_GRAPH, this.load).documents();
        final List<ImageFile> files = new ArrayList<>(documents.size());
        final List<QuantityTypes> quantities = new ArrayList<>(documents.size());
        for (final XiniDocument document : documents) {
            final ResourceId resource = document.image().resource();
            final FileKey file = new FileKey(this.load, resource);
            files.add(new ImageFile(resource, document.unit(),
                    this.queries.get(XiniModelQueries.SCRIPT_MODE, file).effective()));
            quantities.add(this.queries.get(XiniModelQueries.QUANTITY_TYPES, file));
        }
        final LoadKey key = this.load;
        final QueryEvaluator evaluator = this.queries;
        final XiniLoadOptions options = this.queries.inputOrNull(XiniModelQueries.LOAD_OPTIONS, key);
        if (options == null) {
            return null;
        }
        return StateImage.of(files, changes, removed, quantities, computed, path -> {
            final DeclaredType declared = evaluator.get(XiniModelQueries.DECLARED_TYPE, new KeyRef(key, path));
            return declared.isDeclared() ? declared.type() : null;
        }, ImageSettings.encode(options, this.limits));
    }

    /**
     * Collects the live values and the removals of the state.
     *
     * @param changes receives the value of every live change in the order of the changes, wrapped when it is secret
     * @param removed receives every key a live change removed
     * @return {@code false} if a change holds no data, so that the state has no image
     */
    private boolean collect(@NotNull final Map<XiniPath, XiniValue> changes, @NotNull final Set<XiniPath> removed) {
        if (!(this.view instanceof final LiveView live)) {
            return true;
        }
        for (final XiniPath path : live.layer().paths()) {
            final ConfigurationView.Entry entry = live.entry(path);
            if (entry == null) {
                removed.add(path);
                continue;
            }
            XiniValue value = entry.value();
            if (value instanceof final XiniValue.Secret secret) {
                value = SecretPayloads.reveal(secret);
            }
            if (value == null || value instanceof XiniValue.Script) {
                return false;
            }
            changes.put(path, entry.secret() ? XiniValue.secret(value) : value);
        }
        return true;
    }

    /**
     * Walks the sections of the state iteratively and collects its computed keys.
     *
     * @return the computed keys, or {@code null} if the state has more keys and sections than a request may name
     */
    @Nullable
    private Set<XiniPath> computedKeys() {
        final Set<XiniPath> computed = new LinkedHashSet<>();
        final Deque<XiniPath> pending = new ArrayDeque<>();
        pending.push(XiniPath.root());
        int visited = 0;
        while (!pending.isEmpty()) {
            final XiniPath section = pending.pop();
            for (final String name : this.view.keys(section)) {
                if (++visited > ExecutionRequest.MAX_TARGETS) {
                    return null;
                }
                final XiniPath path = section.child(name);
                final ConfigurationView.Entry entry = this.view.entry(path);
                if (entry != null && entry.isComputed()) {
                    computed.add(path);
                }
            }
            for (final String name : this.view.sections(section)) {
                if (++visited > ExecutionRequest.MAX_TARGETS) {
                    return null;
                }
                pending.push(section.child(name));
            }
        }
        return computed;
    }

    /**
     * Describes the program without naming a key.
     *
     * @return a fixed text
     */
    @NotNull
    @Override
    public String toString() {
        return "ImagedProgram";
    }
}
