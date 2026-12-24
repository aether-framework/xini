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

import com.intellij.find.usages.api.PsiUsage;
import com.intellij.find.usages.api.Usage;
import com.intellij.find.usages.api.UsageSearchParameters;
import com.intellij.find.usages.api.UsageSearcher;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.util.AbstractQuery;
import com.intellij.util.Processor;
import com.intellij.util.Query;
import com.intellij.util.TimeoutUtil;
import de.splatgames.aether.xini.intellij.XiniServerFiles;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds the uses of a declared name with the language server.
 *
 * <p>The declaration itself is left out of the answer, so that a name with one use leads straight to it. While the
 * server starts, the search waits for it. When it cannot ask or gets no answer it says why, because the platform would
 * report a name without uses.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniUsageSearcher implements UsageSearcher {

    /**
     * Creates the extension-point implementation.
     */
    public XiniUsageSearcher() {
    }

    /**
     * Returns the search for a declared name.
     *
     * @param parameters what the platform searches
     * @return the search, or {@code null} for the target of another language or searcher
     */
    @Override
    @Nullable
    public Query<? extends Usage> collectSearchRequest(@NotNull final UsageSearchParameters parameters) {
        return parameters.getTarget() instanceof final XiniDeclaredName name ? new Uses(parameters, name) : null;
    }

    /**
     * The search for the uses of one name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Uses extends AbstractQuery<Usage> {

        /**
         * How often the server is asked until it answers. A change of the text can interrupt a request.
         */
        private static final int ATTEMPTS = 3;

        /**
         * Time between two attempts in milliseconds.
         */
        private static final long PAUSE = 200;

        /**
         * What the platform searches.
         */
        @NotNull
        private final UsageSearchParameters parameters;

        /**
         * The declared name.
         */
        @NotNull
        private final XiniDeclaredName name;

        /**
         * Creates the search.
         *
         * @param parameters what the platform searches
         * @param name the declared name
         */
        private Uses(@NotNull final UsageSearchParameters parameters, @NotNull final XiniDeclaredName name) {
            this.parameters = parameters;
            this.name = name;
        }

        /**
         * Asks the server and passes on every use.
         *
         * @param consumer takes the uses until it has enough
         * @return whether the consumer took all of them
         */
        @Override
        protected boolean processResults(@NotNull final Processor<? super Usage> consumer) {
            // A wait for the server under the read lock would stop typing. Only highlighting searches that way, and
            // the server highlights the names of a file by itself.
            if (ApplicationManager.getApplication().isReadAccessAllowed()) {
                return true;
            }
            final Project project = this.parameters.getProject();
            final XiniServerFiles files = XiniServerFiles.of(project);
            final VirtualFile file = this.name.file().getViewProvider().getVirtualFile();
            final LspClient client = files.await(file);
            if (client == null) {
                tell(project, files.reason(file, "Search again"));
                return true;
            }
            final int offset = ReadAction.compute(() -> this.name.range().getStartOffset() + this.name.caret());
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                final int[] place = ReadAction.compute(() -> place(this.name.file(), offset));
                final List<XiniOverridesServer.Use> uses = place == null ? null
                        : XiniOverridesServer.uses(client, file, place[0], place[1]);
                // An answer has at least the declaration. Without it the server found no name at this place.
                if (uses != null && !uses.isEmpty()) {
                    return this.show(client, uses, consumer);
                }
                ProgressManager.checkCanceled();
                TimeoutUtil.sleep(PAUSE);
            }
            tell(project, "The XINI language server gave no answer for this name, so uses may be missing. "
                    + "Search again in a moment.");
            return true;
        }

        /**
         * Passes on the uses without the declaration, and names the files that cannot be shown.
         *
         * @param client client of the server
         * @param uses places from the server
         * @param consumer takes the uses until it has enough
         * @return whether the consumer took all of them
         */
        private boolean show(@NotNull final LspClient client, @NotNull final List<XiniOverridesServer.Use> uses,
                             @NotNull final Processor<? super Usage> consumer) {
            final Set<String> missing = new TreeSet<>();
            for (final XiniOverridesServer.Use use : uses) {
                ProgressManager.checkCanceled();
                final VirtualFile file = XiniServerFiles.find(client, use.address());
                final PsiUsage shown = ReadAction.compute(() -> usage(this.parameters.getProject(), file, use));
                if (shown == null) {
                    missing.add(use.address().substring(use.address().lastIndexOf('/') + 1));
                } else if (!ReadAction.compute(() -> this.isDeclaration(shown) || consumer.process(shown))) {
                    return false;
                }
            }
            if (!missing.isEmpty()) {
                tell(this.parameters.getProject(),
                        "There are more uses in files that cannot be shown: " + String.join(", ", missing));
            }
            return true;
        }

        /**
         * Returns a place in a file as the server counts it.
         *
         * @param file the file
         * @param offset the place
         * @return the line and the character in it, or {@code null} when the file has become shorter
         */
        private static int @Nullable [] place(@NotNull final PsiFile file, final int offset) {
            final Document document = file.isValid() ? file.getFileDocument() : null;
            if (document == null || offset > document.getTextLength()) {
                return null;
            }
            final int line = document.getLineNumber(offset);
            return new int[] {line, offset - document.getLineStartOffset(line)};
        }

        /**
         * Finds a place from the server.
         *
         * @param project the project
         * @param found file of the place, or {@code null} when it does not exist
         * @param use the place
         * @return the use, or {@code null} when the file or the place in it is missing
         */
        @Nullable
        private static PsiUsage usage(@NotNull final Project project, @Nullable final VirtualFile found,
                                      @NotNull final XiniOverridesServer.Use use) {
            final PsiFile file = found == null || !found.isValid() ? null
                    : PsiManager.getInstance(project).findFile(found);
            if (file == null || use.endLine() >= file.getFileDocument().getLineCount()) {
                return null;
            }
            final Document document = file.getFileDocument();
            final int start = document.getLineStartOffset(use.line()) + use.character();
            final int end = document.getLineStartOffset(use.endLine()) + use.endCharacter();
            return start > end || end > document.getTextLength() ? null
                    : PsiUsage.textUsage(file, new TextRange(start, end));
        }

        /**
         * Shows a message about a search without an answer.
         *
         * @param project the project
         * @param message the message
         */
        private static void tell(@NotNull final Project project, @NotNull final String message) {
            NotificationGroupManager.getInstance().getNotificationGroup("XINI")
                    .createNotification(message, NotificationType.WARNING).notify(project);
        }

        /**
         * Reports whether the server names the declaration itself. Needs read access.
         *
         * @param use a place from the server
         * @return whether it is the declared name
         */
        private boolean isDeclaration(@NotNull final PsiUsage use) {
            return this.name.file().equals(use.getFile()) && this.name.range().intersectsStrict(use.getRange());
        }
    }
}
