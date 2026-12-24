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

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Remembers which changes of a document were checked, and with which result.
 *
 * <p>An editor asks again at every move of the caret, mostly at the same mistake and without an edit in between. Such a
 * request takes the results from here, so its time goes into the changes that the request before did not reach.
 *
 * <p>Only the results for the document asked last are kept, and any change of the workspace forgets them, because an
 * included file can decide a result as well.
 *
 * <h2>Thread safety</h2>
 * Safe for use by several threads.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CheckedChanges {

    /**
     * Largest number of results.
     */
    private static final int MAX_RESULTS = 256;

    /**
     * The results.
     */
    @NotNull
    private final Map<Change, Boolean> results = new HashMap<>();

    /**
     * The arms that changes make necessary, by the edits of the change.
     */
    @NotNull
    private final Map<List<TextEdit>, List<TextEdit>> arms = new HashMap<>();

    /**
     * The shorter text of the document, or {@code null} while no request has made one or one uses it.
     */
    @Nullable
    private ChangeProof.Shorter shorter;

    /**
     * The state of the workspace that the results belong to, or {@code null} before the first one.
     */
    @Nullable
    private State state;

    /**
     * Creates an empty memory.
     */
    CheckedChanges() {
    }

    /**
     * Finds the result of a check.
     *
     * @param context the context of the request
     * @param edits the edits of the change
     * @param code the code of the mistake that the change repairs, or what stands for another check
     * @return whether the change is good, or {@code null} when it was not checked in this state of the workspace
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    synchronized Boolean result(@NotNull final FeatureContext context, @NotNull final List<TextEdit> edits,
                                @NotNull final String code) {
        return State.of(context).equals(this.state) ? this.results.get(new Change(edits, code)) : null;
    }

    /**
     * Remembers the result of a check.
     *
     * @param context the context of the request
     * @param edits the edits of the change
     * @param code the code of the mistake that the change repairs, or what stands for another check
     * @param isGood whether the change is good
     * @throws NullPointerException if an argument is {@code null}
     */
    synchronized void remember(@NotNull final FeatureContext context, @NotNull final List<TextEdit> edits,
                               @NotNull final String code, final boolean isGood) {
        this.enter(context);
        final Boolean _ = this.results.put(new Change(edits, code), isGood);
    }

    /**
     * Takes the shorter text that an earlier request made, which no other request then has.
     *
     * @param context the context of the request
     * @return the text with its load, or {@code null} when there is none in this state of the workspace
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Nullable
    synchronized ChangeProof.Shorter takeShorter(@NotNull final FeatureContext context) {
        final ChangeProof.Shorter known = State.of(context).equals(this.state) ? this.shorter : null;
        this.shorter = known == null ? this.shorter : null;
        return known;
    }

    /**
     * Keeps a shorter text for the next request.
     *
     * @param context the context of the request
     * @param made the text with its load, which the request uses no longer
     * @throws NullPointerException if an argument is {@code null}
     */
    synchronized void giveShorter(@NotNull final FeatureContext context, @NotNull final ChangeProof.Shorter made) {
        Objects.requireNonNull(made, "made");
        this.enter(context);
        this.shorter = made;
    }

    /**
     * Finds the arms that a change makes necessary.
     *
     * @param context the context of the request
     * @param edits the edits of the change
     * @return the edits that add the arms, or {@code null} when they were not looked for in this state of the workspace
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    synchronized List<TextEdit> arms(@NotNull final FeatureContext context, @NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(edits, "edits");
        return State.of(context).equals(this.state) ? this.arms.get(edits) : null;
    }

    /**
     * Remembers the arms that a change makes necessary.
     *
     * @param context the context of the request
     * @param edits the edits of the change
     * @param added the edits that add the arms
     * @throws NullPointerException if an argument is {@code null}
     */
    synchronized void rememberArms(@NotNull final FeatureContext context, @NotNull final List<TextEdit> edits,
                                   @NotNull final List<TextEdit> added) {
        this.enter(context);
        final List<TextEdit> _ = this.arms.put(List.copyOf(edits), List.copyOf(added));
    }

    /**
     * Forgets what belongs to another state of the workspace, or everything when it is too much.
     *
     * @param context the context of the request
     * @throws NullPointerException if {@code context} is {@code null}
     */
    private void enter(@NotNull final FeatureContext context) {
        final State current = State.of(context);
        if (!current.equals(this.state) || this.results.size() + this.arms.size() >= MAX_RESULTS) {
            this.results.clear();
            this.arms.clear();
            this.shorter = null;
            this.state = current;
        }
    }

    /**
     * A checked change.
     *
     * @param edits the edits
     * @param code the code of the mistake, or what stands for another check
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Change(@NotNull List<TextEdit> edits, @NotNull String code) {

        /**
         * Copies the edits.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        private Change {
            edits = List.copyOf(edits);
            Objects.requireNonNull(code, "code");
        }
    }

    /**
     * A document in one state of the workspace.
     *
     * @param path the path of the document
     * @param revision the revision of the workspace
     * @param text the text of the document
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record State(@NotNull VfsPath path, long revision, @NotNull String text) {

        /**
         * Describes the document of a request.
         *
         * @param context the context of the request
         * @return its state
         * @throws NullPointerException if {@code context} is {@code null}
         */
        @NotNull
        static State of(@NotNull final FeatureContext context) {
            Objects.requireNonNull(context, "context");
            return new State(context.path(), context.analysis().revision(), context.text().asString());
        }
    }
}
