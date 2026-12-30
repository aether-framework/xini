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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.AdditionalLibraryRootsListener;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileCopyEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.concurrency.AppExecutorUtil;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides when a project shows the XINI library and holds the entries it shows.
 *
 * <p>A project shows the library from the moment it is known to contain a XINI file: either the search after indexing
 * finds one, or the user opens one. It stays until the project is closed, and nothing is stored, so the next start
 * decides again with the plugin installed then.
 *
 * <p>The files are looked up on a background thread that may wait for the disk. The change is announced in a write
 * action, after the entries are in place. All methods are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryRootsProvider
 */
@Service(Service.Level.PROJECT)
public final class XiniLibraryPresence implements Disposable {

    /**
     * Log of the plugin for a library that cannot be shown.
     */
    @NotNull
    private static final Logger LOG = Logger.getInstance(XiniLibraryPresence.class);

    /**
     * Project that shows the library.
     */
    @NotNull
    private final Project project;

    /**
     * Runs the lookup of the files.
     */
    @NotNull
    private final Executor executor;

    /**
     * Looks the entries up; empty when the plugin cannot name its library files.
     */
    @NotNull
    private final Supplier<List<XiniLibraryRootsProvider.Entry>> lookup;

    /**
     * Whether the library is shown or about to be shown.
     */
    @NotNull
    private final AtomicBoolean requested = new AtomicBoolean();

    /**
     * Entries of the project, empty until the library is shown.
     */
    @NotNull
    private volatile @Unmodifiable List<XiniLibraryRootsProvider.Entry> entries = List.of();

    /**
     * Creates the state of one project.
     *
     * @param project project of the service
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public XiniLibraryPresence(@NotNull final Project project) {
        this.project = Objects.requireNonNull(project, "project");
        this.executor = AppExecutorUtil.getAppExecutorService();
        this.lookup = this::find;
    }

    /**
     * Creates the state of one project with its own lookup, for tests.
     *
     * @param project project of the service
     * @param executor runs the lookup
     * @param lookup finds the entries
     * @throws NullPointerException if an argument is {@code null}
     */
    XiniLibraryPresence(@NotNull final Project project, @NotNull final Executor executor,
                        @NotNull final Supplier<List<XiniLibraryRootsProvider.Entry>> lookup) {
        this.project = Objects.requireNonNull(project, "project");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
    }

    /**
     * Returns whether the library is shown or about to be shown.
     *
     * @return {@code true} once {@link #show()} has started a lookup that did not fail
     */
    boolean requested() {
        return this.requested.get();
    }

    /**
     * Returns the state of a project.
     *
     * @param project open project
     * @return the service of the project
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    static XiniLibraryPresence of(@NotNull final Project project) {
        return Objects.requireNonNull(project, "project").getService(XiniLibraryPresence.class);
    }

    /**
     * Returns the entries the project shows.
     *
     * @return one entry for each module, empty until the library is shown
     */
    @NotNull
    @Unmodifiable List<XiniLibraryRootsProvider.Entry> entries() {
        return this.entries;
    }

    /**
     * Shows the library unless the project already does. Returns at once; the work runs in the background. A lookup
     * that finds nothing leaves the project as it was, so that the next call tries again.
     */
    void show() {
        if (this.requested.compareAndSet(false, true)) {
            this.executor.execute(this::load);
        }
    }

    /**
     * Shows the library when a search finds a XINI file. The search runs in the background, so that a folder with
     * many files never holds up the thread that announces the change; it does nothing once the library is shown.
     *
     * @param search tells whether a XINI file exists; it may wait for the disk
     * @throws NullPointerException if {@code search} is {@code null}
     */
    void showWhen(@NotNull final BooleanSupplier search) {
        Objects.requireNonNull(search, "search");
        this.executor.execute(() -> {
            if (!this.requested.get() && search.getAsBoolean()) {
                this.show();
            }
        });
    }

    /**
     * Looks the files of the modules up and hands them to the project.
     */
    private void load() {
        final List<XiniLibraryRootsProvider.Entry> found;
        try {
            found = this.lookup.get();
        } catch (final RuntimeException broken) {
            this.requested.set(false);
            throw broken;
        }
        if (found.isEmpty()) {
            this.requested.set(false);
            LOG.warn("The XINI library was not found in the plugin; the project shows no entry for it.");
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> WriteAction.run(() -> this.publish(found)),
                ModalityState.nonModal(), (@Nullable final Object unused) -> this.project.isDisposed());
    }

    /**
     * Looks the files of the modules up in the plugin.
     *
     * @return one entry for each module found
     */
    @NotNull
    private List<XiniLibraryRootsProvider.Entry> find() {
        final VirtualFile base = this.project.isDisposed() ? null : XiniLibrary.base();
        final List<XiniLibraryRootsProvider.Entry> found = new ArrayList<>();
        if (base != null) {
            for (final XiniLibrary.Module module : XiniLibrary.modules()) {
                final VirtualFile root = base.findFileByRelativePath(module.path());
                if (root != null) {
                    found.add(new XiniLibraryRootsProvider.Entry(module, root));
                }
            }
        }
        return found;
    }

    /**
     * Puts the entries in place and tells the platform about the new roots. Needs a write action.
     *
     * @param found entries with their files
     */
    private void publish(@NotNull final List<XiniLibraryRootsProvider.Entry> found) {
        this.entries = List.copyOf(found);
        final List<VirtualFile> roots = new ArrayList<>();
        for (final XiniLibraryRootsProvider.Entry entry : found) {
            roots.addAll(entry.getSourceRoots());
        }
        AdditionalLibraryRootsListener.fireAdditionalLibraryChanged(this.project, XiniIdentity.DISPLAY_NAME,
                List.of(), roots, "XINI library");
    }

    /**
     * Ends with the project or the plugin; a search that still runs is then cancelled.
     */
    @Override
    public void dispose() {
        // The service only serves as the lifetime of the search.
    }

    /**
     * Watches the file system for a XINI file that arrives after the search: a new, copied, moved or renamed one, or a
     * folder that arrives the same way and holds one. Stops looking at files once the library is shown. It only
     * compares names and looks at the kind of a file, so it is cheap on any thread; the lookup, and the search below a
     * folder, run in the background.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Arrival implements BulkFileListener {

        /**
         * Largest number of files that the search below a folder looks at.
         */
        private static final int MAX_VISITED = 100_000;

        /**
         * Project that listens.
         */
        @NotNull
        private final Project project;

        /**
         * Creates the listener of one project.
         *
         * @param project project of the listener
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public Arrival(@NotNull final Project project) {
            this.project = Objects.requireNonNull(project, "project");
        }

        /**
         * Shows the library when a change brings a XINI file into the project.
         *
         * @param events changes that happened
         */
        @Override
        public void after(@NotNull final List<? extends VFileEvent> events) {
            if (this.project.isDisposed()) {
                return;
            }
            final XiniLibraryPresence presence = of(this.project);
            if (presence.requested()) {
                return;
            }
            for (final VFileEvent event : events) {
                if (arrives(event) && this.inProject(arrived(event))) {
                    presence.show();
                    return;
                }
                final VirtualFile folder = folder(event);
                if (folder != null && this.inProject(folder)) {
                    presence.showWhen(() -> this.holdsXini(folder));
                }
            }
        }

        /**
         * Returns the file that a change brings into existence: the copy for a copy, the file itself for any other.
         *
         * @param event change to look at
         * @return the file, or {@code null} when it is not there (any more)
         */
        @Nullable
        static VirtualFile arrived(@NotNull final VFileEvent event) {
            return event instanceof VFileCopyEvent copy ? copy.findCreatedFile() : event.getFile();
        }

        /**
         * Returns the folder that a change brings into existence under its name.
         *
         * @param event change to look at
         * @return the folder that was created, copied, moved or renamed, or {@code null} for any other change
         */
        @Nullable
        static VirtualFile folder(@NotNull final VFileEvent event) {
            final boolean arrives = event instanceof VFileCreateEvent || event instanceof VFileCopyEvent
                    || event instanceof VFileMoveEvent
                    || event instanceof VFilePropertyChangeEvent change && change.isRename();
            if (!arrives || event.getPath().endsWith(".xini")) {
                return null;
            }
            final VirtualFile file = arrived(event);
            return file != null && file.isDirectory() ? file : null;
        }

        /**
         * Tells whether a folder of the project holds a XINI file at any depth. Runs in the background.
         *
         * @param folder the folder
         * @return {@code true} when a file of the project below it has a XINI name
         */
        private boolean holdsXini(@NotNull final VirtualFile folder) {
            final ProjectFileIndex index = ProjectFileIndex.getInstance(this.project);
            final AtomicBoolean found = new AtomicBoolean();
            final AtomicInteger visited = new AtomicInteger();
            ReadAction.runBlocking(() -> VfsUtilCore.iterateChildrenRecursively(folder, index::isInProject, file -> {
                if (!file.isDirectory() && file.getName().endsWith(".xini")) {
                    found.set(true);
                }
                return !found.get() && visited.incrementAndGet() < MAX_VISITED && !this.project.isDisposed();
            }));
            return found.get();
        }

        /**
         * Tells whether a change can bring a XINI file into existence under its name.
         *
         * @param event change to look at
         * @return {@code true} for a creation, copy, move or rename that ends in a XINI name
         */
        static boolean arrives(@NotNull final VFileEvent event) {
            if (event instanceof VFileCreateEvent || event instanceof VFileCopyEvent
                    || event instanceof VFileMoveEvent) {
                return event.getPath().endsWith(".xini");
            }
            if (event instanceof VFilePropertyChangeEvent change) {
                return change.isRename() && String.valueOf(change.getNewValue()).endsWith(".xini");
            }
            return false;
        }

        /**
         * Tells whether the file that a change brought belongs to the project.
         *
         * @param file the file, or {@code null}
         * @return {@code true} when the file is part of the project
         */
        private boolean inProject(@Nullable final VirtualFile file) {
            return file != null && ProjectFileIndex.getInstance(this.project).isInProject(file);
        }
    }

    /**
     * Searches a project for a XINI file after it was opened and indexed.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Search implements ProjectActivity, DumbAware {

        /**
         * Creates the activity.
         */
        public Search() {
        }

        /**
         * Starts the search and returns without waiting for it.
         *
         * @param project opened project
         * @param continuation continuation of the caller, not used because nothing is awaited
         * @return the value of a finished activity
         */
        @Override
        @NotNull
        public Object execute(@NotNull final Project project,
                              @NotNull final Continuation<? super Unit> continuation) {
            final XiniLibraryPresence presence = of(project);
            final Callable<Boolean> search = () -> {
                final boolean found = FileTypeIndex.containsFileOfType(XiniFileType.INSTANCE,
                        GlobalSearchScope.projectScope(project));
                if (found) {
                    presence.show();
                }
                return found;
            };
            ReadAction.nonBlocking(search).inSmartMode(project).expireWith(presence)
                    .submit(AppExecutorUtil.getAppExecutorService());
            return Unit.INSTANCE;
        }
    }
}
