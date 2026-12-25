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
import java.util.Optional;

/**
 * Remembers which changes of a document were checked, and with which result.
 *
 * <p>An editor asks again at every move of the caret, mostly at the same mistake and without an edit in between. Such a
 * request takes the results from here, so its time goes into the changes that the request before did not reach.
 *
 * <p>Only the results for the document asked last are kept, and any change of the workspace forgets them, because an
 * included file can decide a result as well. The workspace does not know of every change of a closed file, so those
 * that a request finds itself belong to the state too.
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
     * @param current the state of the workspace
     * @param edits the edits of the change
     * @param code the code of the mistake that the change repairs, or what stands for another check
     * @return whether the change is good, or {@code null} when it was not checked in this state of the workspace
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    synchronized Boolean result(@NotNull final State current, @NotNull final List<TextEdit> edits,
                                @NotNull final String code) {
        return Objects.requireNonNull(current, "current").equals(this.state)
                ? this.results.get(new Change(edits, code)) : null;
    }

    /**
     * Remembers the result of a check.
     *
     * @param current the state of the workspace
     * @param edits the edits of the change
     * @param code the code of the mistake that the change repairs, or what stands for another check
     * @param isGood whether the change is good
     * @throws NullPointerException if an argument is {@code null}
     */
    synchronized void remember(@NotNull final State current, @NotNull final List<TextEdit> edits,
                               @NotNull final String code, final boolean isGood) {
        this.enter(current);
        final Boolean _ = this.results.put(new Change(edits, code), isGood);
    }

    /**
     * Finds the arms that a change makes necessary.
     *
     * @param current the state of the workspace
     * @param edits the edits of the change
     * @return the edits that add the arms, or {@code null} when they were not looked for in this state of the workspace
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    synchronized List<TextEdit> arms(@NotNull final State current, @NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(edits, "edits");
        return Objects.requireNonNull(current, "current").equals(this.state) ? this.arms.get(edits) : null;
    }

    /**
     * Remembers the arms that a change makes necessary.
     *
     * @param current the state of the workspace
     * @param edits the edits of the change
     * @param added the edits that add the arms
     * @throws NullPointerException if an argument is {@code null}
     */
    synchronized void rememberArms(@NotNull final State current, @NotNull final List<TextEdit> edits,
                                   @NotNull final List<TextEdit> added) {
        this.enter(current);
        final List<TextEdit> _ = this.arms.put(List.copyOf(edits), List.copyOf(added));
    }

    /**
     * Forgets what belongs to another state of the workspace, or everything when it is too much.
     *
     * @param current the state of the workspace
     * @throws NullPointerException if {@code current} is {@code null}
     */
    private void enter(@NotNull final State current) {
        if (!Objects.requireNonNull(current, "current").equals(this.state)
                || this.results.size() + this.arms.size() >= MAX_RESULTS) {
            this.results.clear();
            this.arms.clear();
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
     * @param changes the closed files that differ from what the workspace has, as {@link DiskContext#changes()}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record State(@NotNull VfsPath path, long revision, @NotNull String text,
                 @NotNull Map<String, Optional<String>> changes) {

        /**
         * Copies the changes.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        State {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(text, "text");
            changes = Map.copyOf(changes);
        }

        /**
         * Describes the document of a request.
         *
         * @param context the context of the request
         * @param changes the closed files that differ from what the workspace has
         * @return its state
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        static State of(@NotNull final FeatureContext context, @NotNull final Map<String, Optional<String>> changes) {
            Objects.requireNonNull(context, "context");
            return new State(context.path(), context.analysis().revision(), context.text().asString(),
                    changes);
        }
    }
}
