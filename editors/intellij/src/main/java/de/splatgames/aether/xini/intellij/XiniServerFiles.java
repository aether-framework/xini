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

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspClientManagerListener;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Knows which files the language server can answer questions about, and why it cannot for the others.
 *
 * <p>A server that runs does not know a file yet: the platform tells it about the open files a moment later. It never
 * does for an excluded file, and until version 2026.2 for no file outside the project. A question asked before that would get an empty answer, which looks as
 * if there was nothing to find.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Service(Service.Level.PROJECT)
public final class XiniServerFiles implements LspClientManagerListener, Disposable {

    /**
     * Longest wait for a server, which usually takes about a second to start.
     */
    private static final long LONGEST = TimeUnit.SECONDS.toNanos(15);

    /**
     * Longest wait for a server that is not known yet. The platform starts it a moment after it opens a file.
     */
    private static final long APPEARS = TimeUnit.SECONDS.toNanos(1);

    /**
     * Time between two looks at the server in milliseconds.
     */
    private static final long PAUSE = 50;

    /**
     * First version of the platform that tells a server about files outside the project.
     */
    private static final int KNOWS_OUTSIDE = 263;

    /**
     * Project of the files.
     */
    @NotNull
    private final Project project;

    /**
     * Files that each client has told its server about, guarded by this object.
     */
    @NotNull
    private final Map<LspClient, Set<VirtualFile>> known = new WeakHashMap<>();

    /**
     * Creates the service of a project.
     *
     * @param project project of the files
     */
    public XiniServerFiles(@NotNull final Project project) {
        this.project = project;
        LspClientManager.getInstance(project).addListener(this, this, true);
    }

    /**
     * Returns the service of a project.
     *
     * @param project the project
     * @return its service
     */
    @NotNull
    public static XiniServerFiles of(@NotNull final Project project) {
        return project.getService(XiniServerFiles.class);
    }

    /**
     * Remembers a file that a server was told about.
     *
     * @param client client of the server
     * @param file the file
     */
    @Override
    public synchronized void fileOpened(@NotNull final LspClient client, @NotNull final VirtualFile file) {
        this.known.computeIfAbsent(client, (@NotNull final LspClient added) -> new HashSet<>()).add(file);
    }

    /**
     * Ends the listening, which the platform does by itself.
     */
    @Override
    public void dispose() {
    }

    /**
     * Returns the client whose server can answer questions about a file now.
     *
     * @param file the file
     * @return the client, or {@code null} while no server runs that knows the file
     */
    @Nullable
    public LspClient client(@NotNull final VirtualFile file) {
        if (this.project.isDisposed()) {
            return null;
        }
        for (final LspClient client : LspClientManager.getInstance(this.project)
                .getClients(XiniLspIntegrationProvider.class)) {
            if (client.getState() == LspServerState.Running && this.knows(client, file)) {
                return client;
            }
        }
        return null;
    }

    /**
     * Waits until a server can answer questions about a file. The caller must not hold the read lock.
     *
     * @param file the file
     * @return its client, or {@code null} at once for a file that no server is told about, after a moment when no
     *         server starts, and after the longest wait
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    public LspClient await(@NotNull final VirtualFile file) {
        final long start = System.nanoTime();
        while (!this.project.isDisposed()) {
            ProgressManager.checkCanceled();
            final LspClient client = this.client(file);
            final long waited = System.nanoTime() - start;
            if (client != null || waited > LONGEST || !this.isServed(file) || waited > APPEARS && !this.isStarting()) {
                return client;
            }
            TimeoutUtil.sleep(PAUSE);
        }
        return null;
    }

    /**
     * Waits for a server that can answer a question about a text of its own, whatever files it knows. Starts one when
     * there is none, as before an editor shows the first file. Needs no read access, so it may run while the platform
     * waits with the write lock.
     *
     * @param cancelled whether the wait is over
     * @return the client, or {@code null} after a moment when no server starts, after the longest wait and when the
     *         wait is over
     */
    @Nullable
    public LspClient awaitAny(@NotNull final BooleanSupplier cancelled) {
        final long start = System.nanoTime();
        if (!this.project.isDisposed() && !this.isStarting()) {
            XiniLspIntegrationProvider.start(this.project);
        }
        while (!this.project.isDisposed() && !cancelled.getAsBoolean()) {
            for (final LspClient client : LspClientManager.getInstance(this.project)
                    .getClients(XiniLspIntegrationProvider.class)) {
                if (client.getState() == LspServerState.Running) {
                    return client;
                }
            }
            final long waited = System.nanoTime() - start;
            if (waited > LONGEST || waited > APPEARS && !this.isStarting()) {
                return null;
            }
            TimeoutUtil.sleep(PAUSE);
        }
        return null;
    }

    /**
     * Reports whether the platform tells a server about a file when an editor shows it.
     *
     * @param file the file
     * @return whether it does
     */
    public boolean isServed(@NotNull final VirtualFile file) {
        return this.isPart(file) || isServedOutside(ApplicationInfo.getInstance().getBuild().getBaselineVersion())
                && ReadAction.compute(() -> !this.project.isDisposed()
                && XiniClientDescriptor.isReal(this.project, file));
    }

    /**
     * Reports whether a version of the platform tells a server about files outside the project.
     *
     * @param version first number of the build, such as 262 for 2026.2
     * @return {@code true} from 2026.3 on
     */
    static boolean isServedOutside(final int version) {
        return version >= KNOWS_OUTSIDE;
    }

    /**
     * Reports whether a file belongs to the content of the project.
     *
     * @param file the file
     * @return whether it does
     */
    public boolean isPart(@NotNull final VirtualFile file) {
        return file.isInLocalFileSystem() && ReadAction.compute(
                () -> !this.project.isDisposed() && ProjectFileIndex.getInstance(this.project).isInContent(file));
    }

    /**
     * Says why there is no answer about a file.
     *
     * @param file file without a client
     * @param again what the user can do again, such as {@code Search again}
     * @return the message
     */
    @NotNull
    public String reason(@NotNull final VirtualFile file, @NotNull final String again) {
        return this.isServed(file) ? "The XINI language server is not ready. " + again + " in a moment."
                : this.outside(file) + ", so the XINI language server does not know it.";
    }

    /**
     * Says where a file is that does not belong to the content of the project.
     *
     * @param file the file
     * @return the beginning of a sentence
     */
    @NotNull
    String outside(@NotNull final VirtualFile file) {
        final boolean excluded = ReadAction.compute(
                () -> !this.project.isDisposed() && ProjectFileIndex.getInstance(this.project).isExcluded(file));
        return "The file '" + file.getName() + "' is "
                + (excluded ? "in an excluded folder" : "not part of the project");
    }

    /**
     * Finds a file that the server named. The IDE may not have seen a file yet that came from outside, so it looks
     * again on the disk before it gives up. Needs a background thread without read access.
     *
     * @param client client of the server
     * @param address address of the file
     * @return the file, or {@code null} when it does not exist
     */
    @Nullable
    public static VirtualFile find(@NotNull final LspClient client, @NotNull final String address) {
        final VirtualFile known = ReadAction.compute(() -> client.getDescriptor().findFileByUri(address));
        if (known != null || !address.startsWith("file:")) {
            return known;
        }
        try {
            return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(URI.create(address)));
        } catch (final IllegalArgumentException | FileSystemNotFoundException unreadable) {
            // An address that names no file on this machine.
            return null;
        }
    }

    /**
     * Shows a message at the caret until the user goes on.
     *
     * @param editor the editor
     * @param message the message
     */
    public static void show(@NotNull final Editor editor, @NotNull final String message) {
        final int offset = editor.getCaretModel().getOffset();
        HintManager.getInstance().showErrorHint(editor, message, offset, offset, HintManager.ABOVE,
                HintManager.HIDE_BY_ANY_KEY | HintManager.HIDE_BY_TEXT_CHANGE | HintManager.UPDATE_BY_SCROLLING, 0);
    }

    /**
     * Reports whether a server was told about a file.
     *
     * @param client client of the server
     * @param file the file
     * @return whether it was
     */
    private synchronized boolean knows(@NotNull final LspClient client, @NotNull final VirtualFile file) {
        return this.known.getOrDefault(client, Set.of()).contains(file);
    }

    /**
     * Reports whether a server starts or runs.
     *
     * @return whether one does
     */
    private boolean isStarting() {
        return LspClientManager.getInstance(this.project).getClients(XiniLspIntegrationProvider.class).stream()
                .anyMatch(client -> client.getState() == LspServerState.Initializing
                        || client.getState() == LspServerState.Running);
    }
}
