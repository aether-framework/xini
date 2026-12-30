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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.SoftReference;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Keeps the states of recent editor loads between requests.
 *
 * <p>A request takes a state out and puts it back when it ends, so no two requests share one; a second request for the
 * same file meanwhile opens its own. A state is used again after an edit too; it then computes what the edit changed. A
 * cancelled request leaves its state to the next one. Every host has a cache of its own, which goes with the host when
 * the host is closed. The states are softly reachable and give way when memory runs short. Those of a document that the
 * editor has closed go with the next request for any file, and so does its shorter text.
 *
 * <h2>Thread safety</h2>
 * Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadCache {

    /**
     * The cache of one host. The query reads nothing, so its result lives as long as the host's engine.
     */
    @NotNull
    private static final QueryDef<String, LoadCache> OF_HOST =
            QueryDef.<String, LoadCache>builder("xini.lsp.loads", (_, _) -> new LoadCache()).noBackdate().build();

    /**
     * Largest number of states: the document of a request for references and the 64 others that it may open.
     */
    private static final int MAX_STATES = 65;

    /**
     * The states that no request uses, the least recently used first.
     */
    @NotNull
    private final Map<View, SoftReference<LoadState>> states = new LinkedHashMap<>();

    /**
     * The shorter text of the document whose changes were checked last, or {@code null} while no request has made one
     * or one uses it; guarded by {@link #states}.
     *
     * @since 0.2.0
     */
    @Nullable
    private SoftReference<ChangeProof.Shorter> shorter;

    /**
     * What that text was made from, or {@code null} without one; guarded by {@link #states}.
     *
     * @since 0.2.0
     */
    @Nullable
    private CheckedChanges.State source;

    /**
     * The documents that were open at the last request; guarded by {@link #states}.
     *
     * @since 0.2.0
     */
    @NotNull
    private Set<VfsPath> open = Set.of();

    /**
     * Creates an empty cache.
     */
    private LoadCache() {
        // the states come with the requests
    }

    /**
     * Returns the cache of the host that runs a request.
     *
     * @param context the context of the request
     * @return the cache
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    static LoadCache of(@NotNull final FeatureContext context) {
        return Objects.requireNonNull(context, "context").query(OF_HOST, IdeInputs.WORKSPACE);
    }

    /**
     * Opens the load of a root file, from a kept state when that can follow the changes since.
     *
     * @param context the context of the request
     * @param root the path of the root file
     * @param assumed whether every file is read as if it ran its scripts
     * @return a state that serves this request alone
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    LoadState take(@NotNull final FeatureContext context, @NotNull final VfsPath root, final boolean assumed) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(root, "root");
        this.forgetClosed(context);
        final LoadState state = this.remove(new View(root, assumed));
        if (state == null) {
            return new LoadState(context, root, assumed);
        }
        final boolean usable;
        try {
            usable = state.attach(context);
        } catch (final CancelledException cancelled) {
            this.give(state);
            throw cancelled;
        }
        return usable ? state : new LoadState(context, root, assumed);
    }

    /**
     * Drops the states of the documents that were closed since the last request. A file that never was open keeps its
     * states, because requests that look into other files come back to it.
     *
     * @param context the context of the request
     * @since 0.2.0
     */
    private void forgetClosed(@NotNull final FeatureContext context) {
        final Set<VfsPath> now = new HashSet<>();
        for (final FileId file : context.analysis().openFiles()) {
            now.add(context.analysis().path(file));
        }
        synchronized (this.states) {
            final Set<VfsPath> before = this.open;
            final boolean _ = this.states.keySet().removeIf(
                    view -> before.contains(view.root()) && !now.contains(view.root()));
            if (this.source != null && before.contains(this.source.path()) && !now.contains(this.source.path())) {
                this.source = null;
                this.shorter = null;
            }
            this.open = now;
        }
    }

    /**
     * Takes the shorter text that an earlier request made, which no other request then has.
     *
     * @param current the state of the workspace
     * @return the text with its load, or {@code null} when there is none in this state of the workspace
     * @throws NullPointerException if {@code current} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    ChangeProof.Shorter takeShorter(@NotNull final CheckedChanges.State current) {
        Objects.requireNonNull(current, "current");
        synchronized (this.states) {
            if (this.shorter == null || !current.equals(this.source)) {
                return null;
            }
            final ChangeProof.Shorter known = this.shorter.get();
            this.shorter = null;
            this.source = null;
            return known;
        }
    }

    /**
     * Keeps the shorter text of a document for the next request, in the place of any other one.
     *
     * @param current the state of the workspace that the text was made from
     * @param made the text with its load, which the request uses no longer
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    void giveShorter(@NotNull final CheckedChanges.State current, @NotNull final ChangeProof.Shorter made) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(made, "made");
        synchronized (this.states) {
            this.source = current;
            this.shorter = new SoftReference<>(made);
        }
    }

    /**
     * Takes a state out of the cache.
     *
     * @param view the root file and how it is read
     * @return the state, or {@code null} when none is kept
     */
    @Nullable
    private LoadState remove(@NotNull final View view) {
        synchronized (this.states) {
            final SoftReference<LoadState> state = this.states.remove(view);
            return state == null ? null : state.get();
        }
    }

    /**
     * Keeps a state whose request has ended.
     *
     * @param state the state
     * @throws NullPointerException if {@code state} is {@code null}
     */
    void give(@NotNull final LoadState state) {
        Objects.requireNonNull(state, "state").detach();
        synchronized (this.states) {
            final View view = new View(state.root(), state.assumed());
            this.states.remove(view);
            this.states.put(view, new SoftReference<>(state));
            if (this.states.size() > MAX_STATES) {
                this.states.remove(this.states.keySet().iterator().next());
            }
        }
    }

    /**
     * What a kept state is a view of.
     *
     * @param root the path of the root file
     * @param assumed whether every file is read as if it ran its scripts
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record View(@NotNull VfsPath root, boolean assumed) {
    }
}
