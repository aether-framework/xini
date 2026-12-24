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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.lsp.analysis.IncludingTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Knows the closed files of the workspace that can include a document.
 *
 * <p>The search for them reads the whole workspace, which can take longer than a request may. So it runs in the
 * background as soon as a document is open, and its answer is kept. A request never waits for it: as long as there is
 * no answer, whether a file mentions a word is unknown.
 *
 * <p>An answer counts as long as the open files have the same {@code #include} lines. Of a change in a closed file that
 * no open one includes the server learns nothing, not even when the editor reports it. So an answer older than
 * {@link #AGE} is renewed in the background while the user types or asks. What the found files say is read again for
 * each question.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. One thread searches, which ends when there is nothing to do.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ClosedIncludingTexts implements IncludingTexts {

    /**
     * Largest number of documents whose answers are kept.
     */
    private static final int MAX_DOCUMENTS = 64;

    /**
     * Age at which an answer is renewed.
     */
    @NotNull
    private static final Duration AGE = Duration.ofSeconds(5);

    /**
     * Longest time of one search in the background.
     */
    @NotNull
    private static final Duration LONGEST = Duration.ofSeconds(30);

    /**
     * Runs the searches one after the other.
     */
    @NotNull
    private final Executor background;

    /**
     * The clock, in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * The answers by document, the one that was asked last at the end; guarded by itself.
     */
    @NotNull
    private final Map<Place, State> states = new LinkedHashMap<>(16, 0.75F, true) {

        @Override
        protected boolean removeEldestEntry(@NotNull final Map.Entry<Place, State> eldest) {
            return this.size() > MAX_DOCUMENTS;
        }
    };

    /**
     * The texts of the open files when they were last observed; guarded by this object.
     */
    @NotNull
    private final Map<VfsPath, Known> texts = new HashMap<>();

    /**
     * Creates an instance that searches on a thread of its own.
     */
    public ClosedIncludingTexts() {
        this(new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                task -> Thread.ofPlatform().daemon().name("xini-including-files").unstarted(task)), System::nanoTime);
    }

    /**
     * Creates an instance.
     *
     * @param background runs the searches, one after the other
     * @param clock the clock, in nanoseconds
     * @throws NullPointerException if an argument is {@code null}
     */
    public ClosedIncludingTexts(@NotNull final Executor background, @NotNull final LongSupplier clock) {
        this.background = Objects.requireNonNull(background, "background");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Searches in the background when a document is new or its answer is old.
     *
     * <p>The other open files count with the texts that they had when they were last observed, so that the caller
     * depends on no text but its own. Files that are opened together are observed one after the other, so a document
     * whose include lines are new also renews the answers for the documents that were observed before it.
     *
     * @param context the context of the open document
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public synchronized void observe(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final Known before = this.texts.get(context.path());
        final Known now = Known.of(context.text(), before, context.cancellation());
        this.texts.put(context.path(), now);
        final Set<VfsPath> paths = new HashSet<>();
        for (final FileId file : context.analysis().openFiles()) {
            paths.add(context.analysis().path(file));
        }
        final boolean _ = this.texts.keySet().retainAll(paths);
        final Map<VfsPath, Known> open = Map.copyOf(this.texts);
        final State _ = this.answer(context, open);
        if (now.requests().equals(before == null ? Set.of() : before.requests())) {
            return;
        }
        final List<Place> others;
        synchronized (this.states) {
            others = this.states.keySet().stream().filter(place -> !place.document().equals(context.path())
                    && open.containsKey(place.document())).toList();
        }
        for (final Place other : others) {
            final State _ = this.answer(other, open);
        }
    }

    /**
     * Reports whether a closed file that can include the document has a word in it.
     *
     * @param context the context of the request
     * @param word the word
     * @param spent tells whether the time of the request is over
     * @return whether one has it, or whether that is unknown because the search has not ended, was not complete or a
     *         file cannot be read
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public boolean mention(@NotNull final FeatureContext context, @NotNull final Pattern word,
                           @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(word, "word");
        Objects.requireNonNull(spent, "spent");
        final Map<VfsPath, SourceText> open = new HashMap<>();
        for (final FileId file : context.analysis().openFiles()) {
            final ParsedFile parsed = context.syntax(file);
            if (parsed != null) {
                open.put(context.analysis().path(file), parsed.text());
            }
        }
        final State state;
        synchronized (this) {
            // an observation on another thread knows less texts and must not come later
            final Map<VfsPath, Known> known = new HashMap<>();
            open.forEach((path, text) -> known.put(path,
                    Known.of(text, this.texts.get(path), context.cancellation())));
            state = this.answer(context, known);
        }
        if (state == null) {
            return false;
        }
        final IncludingFiles.Found found;
        synchronized (this.states) {
            found = state.found;
        }
        if (found == null || !found.complete()) {
            return true;
        }
        for (final VfsPath root : found.roots()) {
            context.cancellation().checkCancelled();
            if (!open.containsKey(root) && (spent.getAsBoolean() || isIn(root, word))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns what is known about a document and starts a search if that is nothing or old.
     *
     * @param context the context of the document
     * @param open the texts of the open files
     * @return the state, without an answer until the search has ended, or {@code null} without a folder to search
     */
    @Nullable
    private State answer(@NotNull final FeatureContext context, @NotNull final Map<VfsPath, Known> open) {
        final List<Path> folders = new ArrayList<>();
        for (final VfsPath folder : context.folders()) {
            final Path path = folder.resource().toPath();
            if (path != null) {
                folders.add(path);
            }
        }
        return folders.isEmpty() ? null : this.answer(new Place(context.path(), List.copyOf(folders)), open);
    }

    /**
     * Returns what is known about a document in its workspace and starts a search if that is nothing or old.
     *
     * @param place the document and the folders
     * @param open the texts of the open files
     * @return the state, without an answer until the search has ended
     */
    @NotNull
    private State answer(@NotNull final Place place, @NotNull final Map<VfsPath, Known> open) {
        final Map<VfsPath, Set<String>> includes = new HashMap<>();
        open.forEach((path, known) -> {
            // a file without include lines changes no answer
            if (!path.equals(place.document()) && !known.requests().isEmpty()) {
                includes.put(path, known.requests());
            }
        });
        final State state;
        synchronized (this.states) {
            state = this.states.computeIfAbsent(place, _ -> new State());
            if (!includes.equals(state.includes)) {
                // a file that was closed as it is on disk still includes the same files
                if (state.found != null && !isOnlyClosed(state.includes, includes, open.keySet())) {
                    state.found = null;
                }
                state.includes = includes;
                state.isRunning = false;
            }
            final boolean isOld = state.found == null || this.clock.getAsLong() - state.time > AGE.toNanos();
            if (state.isRunning || !isOld) {
                return state;
            }
            state.isRunning = true;
        }
        final List<IncludingFiles.Open> files = new ArrayList<>();
        open.forEach((path, known) -> files.add(new IncludingFiles.Open(path, known.text())));
        this.background.execute(() -> this.search(place, state, includes, files));
        return state;
    }

    /**
     * Reports whether files were closed and nothing else happened to the include lines.
     *
     * @param before the include lines of the open files at the last question, or {@code null}
     * @param now the include lines of the open files now
     * @param open the open files, with and without include lines
     * @return whether every file that is missing now is closed and has the same include lines on disk, so that the
     *         same files include the document
     */
    private static boolean isOnlyClosed(@Nullable final Map<VfsPath, Set<String>> before,
                                        @NotNull final Map<VfsPath, Set<String>> now,
                                        @NotNull final Set<VfsPath> open) {
        return before != null && before.entrySet().containsAll(now.entrySet()) && before.entrySet().stream()
                .filter(file -> !now.containsKey(file.getKey()))
                .allMatch(file -> !open.contains(file.getKey())
                        && IncludingFiles.isWritten(file.getKey(), file.getValue(), Cancellation.NONE));
    }

    /**
     * Searches and keeps the answer, unless something else is wanted by then.
     *
     * @param place the document and the folders
     * @param state receives the answer
     * @param includes the include lines of the open files
     * @param open the open files
     */
    private void search(@NotNull final Place place, @NotNull final State state,
                        @NotNull final Map<VfsPath, Set<String>> includes,
                        @NotNull final List<IncludingFiles.Open> open) {
        if (!this.isWanted(state, includes)) {
            return;
        }
        final long since = System.nanoTime();
        IncludingFiles.Found found = null;
        try {
            found = IncludingFiles.SHARED.find(place.document(), open, place.folders(), Cancellation.NONE,
                    () -> System.nanoTime() - since > LONGEST.toNanos());
        } finally {
            synchronized (this.states) {
                if (this.isWanted(state, includes)) {
                    state.found = found;
                    state.time = this.clock.getAsLong();
                    state.isRunning = false;
                }
            }
        }
    }

    /**
     * Reports whether an answer still belongs to what was asked last.
     *
     * @param state the state of the document
     * @param includes the include lines of the open files
     * @return whether nothing changed since
     */
    private boolean isWanted(@NotNull final State state, @NotNull final Map<VfsPath, Set<String>> includes) {
        synchronized (this.states) {
            return state.isRunning && includes.equals(state.includes);
        }
    }

    /**
     * Reports whether a file has a word in it.
     *
     * @param file the file, which the search has read and found small enough
     * @param word the word
     * @return whether it has, or whether it cannot be read any more
     */
    private static boolean isIn(@NotNull final VfsPath file, @NotNull final Pattern word) {
        final Path path = file.resource().toPath();
        try {
            return path == null || word.matcher(Files.readString(path)).find();
        } catch (final IOException _) {
            return true;
        }
    }

    /**
     * A document in its workspace.
     *
     * @param document the document
     * @param folders the folders of the workspace
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(@NotNull VfsPath document, @NotNull List<Path> folders) {
    }

    /**
     * A text with the paths that its include lines name.
     *
     * @param text the text
     * @param requests the written paths
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Known(@NotNull SourceText text, @NotNull Set<String> requests) {

        /**
         * Reads the include lines of a text, unless that was done before.
         *
         * @param text the text
         * @param before what is known about the file, or {@code null}
         * @param cancellation ends the work early
         * @return the text with its paths
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        private static Known of(@NotNull final SourceText text, @Nullable final Known before,
                                @NotNull final Cancellation cancellation) {
            return before != null && before.text().equals(text) ? before
                    : new Known(text, IncludingFiles.requests(text, cancellation));
        }
    }

    /**
     * What is known about one document; guarded by {@link ClosedIncludingTexts#states}.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class State {

        /**
         * The files that can include the document, or {@code null} as long as they are unknown.
         */
        @Nullable
        private IncludingFiles.Found found;

        /**
         * The include lines of the other open files that the answer belongs to, or {@code null} before the first
         * question.
         */
        @Nullable
        private Map<VfsPath, Set<String>> includes;

        /**
         * When the answer was found.
         */
        private long time;

        /**
         * Whether a search is on its way.
         */
        private boolean isRunning;

        /**
         * Creates a state without an answer.
         */
        private State() {
            // the first search fills it
        }
    }
}
