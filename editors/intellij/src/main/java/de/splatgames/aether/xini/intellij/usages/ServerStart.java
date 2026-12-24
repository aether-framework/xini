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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.find.actions.FindUsagesAction;
import com.intellij.find.usages.api.SearchTarget;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.impl.ImaginaryEditor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.psi.PsiFile;
import com.intellij.util.TimeoutUtil;
import de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Waits for a language server that starts, so that a question asked right after opening a file gets its answer.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ServerStart {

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
     * Prevents instances.
     */
    private ServerStart() {
    }

    /**
     * Reports whether a server of the project runs.
     *
     * @param project the project
     * @return whether one does
     */
    static boolean isRunning(@NotNull final Project project) {
        return has(project, LspServerState.Running);
    }

    /**
     * Waits until the server can answer questions about a file. The caller must not hold the read lock.
     *
     * @param project project of the file
     * @param file file with the name
     * @param offset place in the name
     * @return whether the server can answer, {@code false} after a moment when none runs or starts
     */
    static boolean await(@NotNull final Project project, @NotNull final PsiFile file, final int offset) {
        final long start = System.nanoTime();
        while (!project.isDisposed()) {
            ProgressManager.checkCanceled();
            final boolean running = isRunning(project);
            final long waited = System.nanoTime() - start;
            // The platform tells the server about the open files a moment after it runs.
            if (running && !ReadAction.compute(() -> targets(project, file, offset)).isEmpty()) {
                return true;
            }
            if (!running && waited > APPEARS && !has(project, LspServerState.Initializing)) {
                return false;
            }
            if (waited > LONGEST) {
                return running;
            }
            TimeoutUtil.sleep(PAUSE);
        }
        return false;
    }

    /**
     * Finds what the platform would search with the caret at a place.
     *
     * @param project project of the file
     * @param file the file
     * @param offset place of the caret
     * @return the targets of the language server, none while it does not know the file
     */
    @NotNull
    static List<SearchTarget> targets(@NotNull final Project project, @NotNull final PsiFile file,
                                      final int offset) {
        if (!file.isValid() || offset > file.getFileDocument().getTextLength()) {
            return List.of();
        }
        final ImaginaryEditor editor = new ImaginaryEditor(project, file.getFileDocument());
        editor.getCaretModel().moveToOffset(offset);
        final Collection<SearchTarget> found = FindUsagesAction.SEARCH_TARGETS.getData(
                Utils.createAsyncDataContext(SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
                        .add(CommonDataKeys.EDITOR, editor).build()));
        return found == null ? List.of() : found.stream()
                .filter((@NotNull final SearchTarget target) -> !(target instanceof XiniDeclaredName)).toList();
    }

    /**
     * Reports whether a server of the project is in a state.
     *
     * @param project the project
     * @param state the state
     * @return whether one is
     */
    private static boolean has(@NotNull final Project project, @NotNull final LspServerState state) {
        return !project.isDisposed() && LspClientManager.getInstance(project)
                .getClients(XiniLspIntegrationProvider.class).stream()
                .anyMatch(client -> client.getState() == state);
    }
}
