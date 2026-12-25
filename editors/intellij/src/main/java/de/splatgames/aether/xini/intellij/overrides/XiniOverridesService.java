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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileCopyEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.messages.MessageBusConnection;
import de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks the language server for the overriding keys of the files that are shown, and keeps the last answer of each.
 *
 * <p>A change of any XINI file can change the answer for every other one. So each change starts one pause for all files,
 * and the server is asked after it, once for each file that an editor shows. A change while the server works cancels
 * the request. An answer for an older state is never kept.
 *
 * <p>Changes arrive in the platform's write action, answers are stored in a read action, and the fields are guarded by
 * this object. No request runs with one of them held.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Service(Service.Level.PROJECT)
public final class XiniOverridesService implements Disposable {

    /**
     * Log of the class.
     */
    @NotNull
    private static final Logger LOG = Logger.getInstance(XiniOverridesService.class);

    /**
     * Pause after the last change in milliseconds.
     */
    private static final long PAUSE_MILLIS = 700;

    /**
     * Project of the files.
     */
    @NotNull
    private final Project project;

    /**
     * Finds the client of the project, which is {@code null} while there is none.
     */
    @NotNull
    private final Supplier<@Nullable LspClient> clients;

    /**
     * Finds the files that an editor shows.
     */
    @NotNull
    private final Supplier<List<VirtualFile>> shown;

    /**
     * Asks the server once; the answer is {@code null} for a failure.
     */
    @NotNull
    private final BiFunction<LspClient, VirtualFile, @Nullable KeyOverrides> server;

    /**
     * Pause after the last change in milliseconds.
     */
    private final long pauseMillis;

    /**
     * Has the gutter of a file drawn again.
     */
    @NotNull
    private final Consumer<VirtualFile> redraw;

    /**
     * Runs the requests one after the other.
     */
    @NotNull
    private final ScheduledExecutorService executor =
            AppExecutorUtil.createBoundedScheduledExecutorService("XINI overrides", 1);

    /**
     * Open files the gutter has asked for.
     */
    @NotNull
    private final Map<VirtualFile, Entry> entries = new HashMap<>();

    /**
     * Number of changes so far, which tells whether an answer is still about the current state.
     */
    private long changes;

    /**
     * Pause that runs, or {@code null} when none does or its request has begun.
     */
    @Nullable
    private Future<?> pause;

    /**
     * Request that runs, or {@code null}.
     */
    @Nullable
    private ProgressIndicator request;

    /**
     * Client that was asked last; another one knows nothing of the earlier answers.
     */
    @Nullable
    private LspClient asked;

    /**
     * Whether a round is on its way.
     */
    private boolean working;

    /**
     * Whether the listeners are registered.
     */
    private boolean listening;

    /**
     * Whether the project is closed.
     */
    private boolean disposed;

    /**
     * Creates the service of a project, which asks its language server.
     *
     * @param project project of the files
     */
    public XiniOverridesService(@NotNull final Project project) {
        this(project, () -> client(project),
                () -> List.of(FileEditorManager.getInstance(project).getSelectedFiles()), XiniOverridesServer::ask,
                PAUSE_MILLIS,
                file -> redraw(project, file));
    }

    /**
     * Creates a service.
     *
     * @param project project of the files
     * @param clients finds the client of the project
     * @param shown finds the files that an editor shows; it is called with read access
     * @param server asks the server once
     * @param pauseMillis pause after the last change in milliseconds
     * @param redraw has the gutter of a file drawn again; it is called with read access
     */
    XiniOverridesService(@NotNull final Project project, @NotNull final Supplier<@Nullable LspClient> clients,
                         @NotNull final Supplier<List<VirtualFile>> shown,
                         @NotNull final BiFunction<LspClient, VirtualFile, @Nullable KeyOverrides> server,
                         final long pauseMillis, @NotNull final Consumer<VirtualFile> redraw) {
        this.project = Objects.requireNonNull(project, "project");
        this.clients = Objects.requireNonNull(clients, "clients");
        this.shown = Objects.requireNonNull(shown, "shown");
        this.server = Objects.requireNonNull(server, "server");
        this.pauseMillis = pauseMillis;
        this.redraw = Objects.requireNonNull(redraw, "redraw");
    }

    /**
     * Returns the service of a project.
     *
     * @param project the project
     * @return its service
     */
    @NotNull
    static XiniOverridesService of(@NotNull final Project project) {
        return project.getService(XiniOverridesService.class);
    }

    /**
     * Returns the client of a project.
     *
     * @param project the project
     * @return the client that was started for it, or {@code null}
     */
    @Nullable
    static LspClient client(@NotNull final Project project) {
        for (final LspClient client : LspClientManager.getInstance(project)
                .getClients(XiniLspIntegrationProvider.class)) {
            return client;
        }
        return null;
    }

    /**
     * Has the platform look at a file again. Needs read access.
     *
     * @param project project of the file
     * @param file the file
     */
    private static void redraw(@NotNull final Project project, @NotNull final VirtualFile file) {
        final PsiFile psi = PsiManager.getInstance(project).findFile(file);
        if (psi != null) {
            DaemonCodeAnalyzer.getInstance(project).restart(psi, "XINI overrides");
        }
    }

    /**
     * Returns the keys of a file that lead somewhere, at their present places. Needs read access and never waits.
     *
     * <p>The first call for an open file makes the service ask for it. There are no keys while the server does not run.
     *
     * @param file file that is shown
     * @return the keys in the order of the last answer, without those that were deleted since
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    List<Marked> marks(@NotNull final VirtualFile file) {
        Objects.requireNonNull(file, "file");
        if (!file.isInLocalFileSystem()) {
            return List.of();
        }
        final LspClient client = this.clients.get();
        final boolean running = client != null && client.getState() == LspServerState.Running;
        final List<Marked> marks = new ArrayList<>();
        synchronized (this) {
            if (this.disposed) {
                return List.of();
            }
            this.listen();
            if (this.entries.putIfAbsent(file, new Entry()) == null) {
                this.start();
            }
            if (running && client != this.asked) {
                this.asked = client;
                this.changed();
            }
            for (final Marked mark : this.entries.get(file).marks) {
                if (running && mark.marker().isValid() && !mark.marker().getTextRange().isEmpty()) {
                    marks.add(mark);
                }
            }
        }
        // The file may have been closed since the caller began; nobody would remove its entry then.
        this.closed(file);
        return marks;
    }

    /**
     * Returns the file of an address the server has sent. Needs read access.
     *
     * @param uri the address
     * @return the file, or {@code null} when it does not exist (any more) or the server does not run
     */
    @Nullable
    VirtualFile file(@NotNull final String uri) {
        final LspClient client = this.clients.get();
        final VirtualFile file = client == null ? null : client.getDescriptor().findFileByUri(uri);
        return file != null && file.isValid() ? file : null;
    }

    /**
     * Begins a new round for every file, after a pause that starts now, and ends the request that runs.
     */
    synchronized void changed() {
        this.changes++;
        if (this.request != null) {
            this.request.cancel();
        }
        for (final Entry entry : this.entries.values()) {
            entry.complete = false;
            entry.round = new OverridesPolicy(entry.shown);
        }
        this.start();
    }

    /**
     * Asks again for files that have no complete answer, after an editor was selected.
     */
    private synchronized void selected() {
        for (final Entry entry : this.entries.values()) {
            if (entry.round == null && !entry.complete) {
                entry.round = new OverridesPolicy(entry.shown);
            }
        }
        this.start();
    }

    /**
     * Forgets a file when no editor holds it any more.
     *
     * @param file file that may have been closed
     */
    private void closed(@NotNull final VirtualFile file) {
        if (FileEditorManager.getInstance(this.project).isFileOpen(file)) {
            return;
        }
        synchronized (this) {
            final Entry entry = this.entries.remove(file);
            if (entry != null) {
                entry.clear();
            }
        }
    }

    /**
     * Starts the pause anew when some file waits for an answer. The caller holds this object.
     */
    private void start() {
        if (this.pause != null) {
            this.pause.cancel(false);
            this.pause = null;
        }
        if (!this.disposed && this.entries.values().stream().anyMatch(entry -> entry.round != null)) {
            this.pause = this.executor.schedule(this::work, this.pauseMillis, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Runs a round and notes when it is over.
     */
    private void work() {
        try {
            this.round();
        } finally {
            synchronized (this) {
                this.working = false;
            }
        }
    }

    /**
     * Tells whether everything was asked and nothing more is planned, so that a test need not wait for a request that
     * must not come.
     *
     * @return whether the next request needs another change, selection or server
     */
    synchronized boolean isIdle() {
        return this.pause == null && !this.working;
    }

    /**
     * Asks once for each shown file that waits for an answer, and starts another pause when one still does.
     *
     * <p>A change ends the round, because it has started a pause of its own.
     */
    private void round() {
        final long state;
        synchronized (this) {
            state = this.changes;
            this.pause = null;
            this.working = true;
        }
        final LspClient client = this.clients.get();
        // A server that is starting is no failure. The request would only fail before the first answer can come.
        final boolean starting = client != null && client.getState() == LspServerState.Initializing;
        for (final VirtualFile file : ReadAction.nonBlocking(this::waiting).executeSynchronously()) {
            if (!starting) {
                this.ask(client, file, state);
            }
        }
        final boolean again = !ReadAction.nonBlocking(this::waiting).executeSynchronously().isEmpty();
        synchronized (this) {
            if (again && this.pause == null) {
                this.start();
            }
        }
    }

    /**
     * Asks once for one file and keeps the answer unless something changed meanwhile. Asks nothing when something has
     * changed already.
     *
     * @param client client of the project, or {@code null} when there is none
     * @param file the file
     * @param state number of changes when the round began
     */
    private void ask(@Nullable final LspClient client, @NotNull final VirtualFile file, final long state) {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        synchronized (this) {
            if (state != this.changes) {
                return;
            }
            this.request = indicator;
        }
        final KeyOverrides answer;
        try {
            LOG.debug("asks for the overrides of ", file);
            final Computable<KeyOverrides> question = () -> client == null ? null : this.server.apply(client, file);
            answer = ProgressManager.getInstance().runProcess(question, indicator);
        } finally {
            synchronized (this) {
                this.request = null;
            }
        }
        ReadAction.runBlocking(() -> this.store(client, file, state, answer));
        this.tell(file);
    }

    /**
     * Tells whether the first answer about a file, or the one after the last change, is still to come.
     *
     * @param file file that is shown
     * @return whether the server runs or starts and is to be asked about the file
     */
    boolean awaits(@NotNull final VirtualFile file) {
        final LspClient client = this.clients.get();
        if (client == null || client.getState() != LspServerState.Running
                && client.getState() != LspServerState.Initializing) {
            return false;
        }
        synchronized (this) {
            final Entry entry = this.entries.get(file);
            return entry != null && entry.round != null;
        }
    }

    /**
     * Has something done once the answer about a file is there.
     *
     * <p>It is done on the UI thread, and at once when nothing is awaited. It is forgotten when the file is closed.
     *
     * @param file file that is shown
     * @param step what is done
     */
    void whenAnswered(@NotNull final VirtualFile file, @NotNull final Runnable step) {
        synchronized (this) {
            final Entry entry = this.entries.get(file);
            if (entry == null) {
                return;
            }
            entry.steps.add(step);
        }
        this.tell(file);
    }

    /**
     * Does what has waited for the answer about a file, unless the answer is still to come.
     *
     * @param file the file
     */
    private void tell(@NotNull final VirtualFile file) {
        final List<Runnable> steps;
        synchronized (this) {
            final Entry entry = this.entries.get(file);
            if (entry == null || entry.round != null) {
                return;
            }
            steps = List.copyOf(entry.steps);
            entry.steps.clear();
        }
        steps.forEach(step -> ApplicationManager.getApplication().invokeLater(step, this.project.getDisposed()));
    }

    /**
     * Keeps an answer when it is about the current state. Needs read access, so no change comes in between.
     *
     * @param client client that was asked, or {@code null}
     * @param file file of the answer
     * @param state number of changes when the server was asked
     * @param answer the answer, or {@code null} for a failure
     */
    private void store(@Nullable final LspClient client, @NotNull final VirtualFile file, final long state,
                       @Nullable final KeyOverrides answer) {
        synchronized (this) {
            final Entry entry = this.entries.get(file);
            if (this.disposed || state != this.changes || entry == null || entry.round == null) {
                return;
            }
            if (answer != null) {
                this.asked = client;
                final boolean first = entry.known != client;
                entry.known = client;
                if (first && answer.complete() && answer.places() == 0) {
                    // The platform may send the text of the file after this request. Then the server knew nothing yet.
                    return;
                }
            }
            final OverridesPolicy round = entry.round;
            final boolean done = round.answered(answer) == OverridesPolicy.Next.DONE;
            if (done) {
                entry.round = null;
                entry.complete = answer != null && answer.complete();
            }
            final KeyOverrides best = round.best();
            final boolean fuller = best != null && (entry.shown == null || best.places() > entry.shown.places());
            if (best == null || best == entry.shown || !done && !fuller) {
                return;
            }
            final Document document = FileDocumentManager.getInstance().getDocument(file);
            if (document == null || !entry.show(best, document)) {
                return;
            }
        }
        this.redraw.accept(file);
    }

    /**
     * Returns the files that an editor shows and that wait for an answer. Needs read access.
     *
     * @return the files, without those the server does not serve
     */
    @NotNull
    private List<VirtualFile> waiting() {
        final List<VirtualFile> waiting = new ArrayList<>();
        if (this.project.isDisposed()) {
            return waiting;
        }
        for (final VirtualFile file : this.shown.get()) {
            final boolean served = file.isValid() && ProjectFileIndex.getInstance(this.project).isInContent(file);
            synchronized (this) {
                final Entry entry = this.entries.get(file);
                if (served && entry != null && entry.round != null) {
                    waiting.add(file);
                }
            }
        }
        return waiting;
    }

    /**
     * Listens for changes from the first call on. The caller holds this object.
     */
    private void listen() {
        if (this.listening) {
            return;
        }
        this.listening = true;
        EditorFactory.getInstance().getEventMulticaster().addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(@NotNull final DocumentEvent event) {
                final VirtualFile file = FileDocumentManager.getInstance().getFile(event.getDocument());
                if (file != null && XiniOverridesService.this.serves(file)) {
                    XiniOverridesService.this.changed();
                }
            }
        }, this);
        final MessageBusConnection connection = this.project.getMessageBus().connect(this);
        connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override
            public void fileClosed(@NotNull final FileEditorManager source, @NotNull final VirtualFile file) {
                XiniOverridesService.this.closed(file);
            }

            @Override
            public void selectionChanged(@NotNull final FileEditorManagerEvent event) {
                XiniOverridesService.this.selected();
            }
        });
        connection.subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override
            public void after(@NotNull final List<? extends VFileEvent> events) {
                if (events.stream().anyMatch(XiniOverridesService.this::matters)) {
                    XiniOverridesService.this.changed();
                }
            }
        });
    }

    /**
     * Tells whether the server of the project knows a file by what its editor holds. Needs read access.
     *
     * @param file the file
     * @return whether the client sends each change of its document
     */
    private boolean serves(@NotNull final VirtualFile file) {
        final LspClient client = this.clients.get();
        return client != null && file.isInLocalFileSystem() && client.getDescriptor().isSupportedFile(file)
                && ProjectFileIndex.getInstance(this.project).isInContent(file);
    }

    /**
     * Tells whether a change on disk can change an answer. Needs read access.
     *
     * @param event the change
     * @return whether it is about a XINI or INI file of the project, or about a folder that may hold one
     */
    private boolean matters(@NotNull final VFileEvent event) {
        // The event of a copy names the file that was copied, which may belong to no project.
        final VirtualFile file = event instanceof VFileCopyEvent copy ? copy.findCreatedFile() : event.getFile();
        // The server knows the text of a saved document already.
        if (this.project.isDisposed() || file == null || event.isFromSave() && this.serves(file)) {
            return false;
        }
        final boolean named = file.isDirectory() || isNamed(event.getPath())
                || event instanceof VFilePropertyChangeEvent change && isNamed(change.getOldPath())
                || event instanceof VFileMoveEvent move && isNamed(move.getOldPath());
        // A deleted file is in no project any more, but its folder is.
        final VirtualFile place = file.isValid() ? file : file.getParent();
        final ProjectFileIndex index = ProjectFileIndex.getInstance(this.project);
        return named && (place != null && place.isValid() && index.isInContent(place)
                || event instanceof VFileMoveEvent move && move.getOldParent().isValid()
                && index.isInContent(move.getOldParent()));
    }

    /**
     * Tells whether a path has the name of a file that XINI can include.
     *
     * @param path the path
     * @return whether it ends in {@code .xini} or {@code .ini}
     */
    private static boolean isNamed(@NotNull final String path) {
        final String name = path.toLowerCase(Locale.ROOT);
        return name.endsWith(".xini") || name.endsWith(".ini");
    }

    /**
     * Ends the pause and the request and forgets every answer.
     */
    @Override
    public void dispose() {
        synchronized (this) {
            this.disposed = true;
            if (this.request != null) {
                this.request.cancel();
            }
            this.start();
            this.entries.values().forEach(Entry::clear);
            this.entries.clear();
            this.asked = null;
        }
        this.executor.shutdownNow();
    }

    /**
     * One key at its present place.
     *
     * @param key the key as the server knows it; its range is that of the text the server has read
     * @param complete whether the server has read every file that matters
     * @param marker place of the key's name in the document, which moves with the text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Marked(@NotNull KeyOverrides.Key key, boolean complete, @NotNull RangeMarker marker) {

        /**
         * Tells whether another key looks the same in the gutter and leads to the same places.
         *
         * @param other the other key
         * @return whether only the way to the place in the document differs
         */
        boolean looksLike(@NotNull final Marked other) {
            return this.complete == other.complete && this.key.name().equals(other.key.name())
                    && this.key.overrides().equals(other.key.overrides())
                    && this.key.overriddenBy().equals(other.key.overriddenBy())
                    && this.marker.isValid() && other.marker.isValid()
                    && this.marker.getTextRange().equals(other.marker.getTextRange());
        }
    }

    /**
     * What is known about one open file. Guarded by the service.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Entry {

        /**
         * Round that runs, or {@code null} when nothing is to be asked.
         */
        @Nullable
        private OverridesPolicy round = new OverridesPolicy(null);

        /**
         * Whether the last round ended with a complete answer.
         */
        private boolean complete;

        /**
         * Answer that is shown, or {@code null}.
         */
        @Nullable
        private KeyOverrides shown;

        /**
         * Client that has answered for this file, or {@code null}.
         */
        @Nullable
        private LspClient known;

        /**
         * Keys of the answer that is shown.
         */
        @NotNull
        private List<Marked> marks = List.of();

        /**
         * What is done once the round has ended.
         */
        @NotNull
        private final List<Runnable> steps = new ArrayList<>();

        /**
         * Creates the entry of a file nothing is known about.
         */
        private Entry() {
        }

        /**
         * Shows another answer.
         *
         * @param answer the answer
         * @param document document of the file in the state the answer is about
         * @return whether the gutter looks different now
         */
        private boolean show(@NotNull final KeyOverrides answer, @NotNull final Document document) {
            final List<Marked> next = new ArrayList<>();
            for (final KeyOverrides.Key key : answer.keys()) {
                final KeyOverrides.Place range = key.range();
                final int start = offset(document, range.startLine(), range.startColumn());
                final int end = offset(document, range.endLine(), range.endColumn());
                if (start >= 0 && end > start) {
                    next.add(new Marked(key, answer.complete(), document.createRangeMarker(start, end)));
                }
            }
            boolean same = next.size() == this.marks.size();
            for (int index = 0; same && index < next.size(); index++) {
                same = next.get(index).looksLike(this.marks.get(index));
            }
            this.clear();
            this.marks = List.copyOf(next);
            this.shown = answer;
            return !same;
        }

        /**
         * Gives the places in the document back.
         */
        private void clear() {
            this.marks.forEach(mark -> mark.marker().dispose());
            this.marks = List.of();
        }

        /**
         * Returns the offset of a position.
         *
         * @param document document
         * @param line zero-based line
         * @param column zero-based column
         * @return the offset, or -1 when the document has no such position
         */
        private static int offset(@NotNull final Document document, final int line, final int column) {
            if (line >= document.getLineCount()) {
                return -1;
            }
            final int start = document.getLineStartOffset(line);
            return column <= document.getLineEndOffset(line) - start ? start + column : -1;
        }
    }
}
