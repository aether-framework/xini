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
import com.intellij.find.usages.api.PsiUsage;
import com.intellij.find.usages.api.SearchTarget;
import com.intellij.find.usages.api.Usage;
import com.intellij.find.usages.api.UsageSearchParameters;
import com.intellij.find.usages.api.UsageSearcher;
import com.intellij.model.search.SearchService;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.impl.ImaginaryEditor;
import com.intellij.openapi.project.Project;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.psi.search.SearchScope;
import com.intellij.util.AbstractQuery;
import com.intellij.util.Processor;
import com.intellij.util.Query;
import de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Finds the uses of a declared name with the language server.
 *
 * <p>The platform already asks the server when a user runs Find Usages. This searcher hands the same search the place
 * of the declaration and leaves the declaration itself out of the answer, so that a name with one use leads straight
 * to it. Without a running server it says so, because the platform would report a name without uses.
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
     * Finds what the platform would search with the caret on a name.
     *
     * @param project project of the file
     * @param name the declared name
     * @return the targets of the language server, none while it does not know the file
     */
    @NotNull
    private static List<SearchTarget> targets(@NotNull final Project project, @NotNull final XiniDeclaredName name) {
        final Document document = name.file().getFileDocument();
        final ImaginaryEditor editor = new ImaginaryEditor(project, document);
        editor.getCaretModel().moveToOffset(name.range().getStartOffset() + name.caret());
        final Collection<SearchTarget> found = FindUsagesAction.SEARCH_TARGETS.getData(
                Utils.createAsyncDataContext(SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
                        .add(CommonDataKeys.EDITOR, editor).build()));
        return found == null ? List.of() : found.stream()
                .filter((@NotNull final SearchTarget target) -> !(target instanceof XiniDeclaredName)).toList();
    }

    /**
     * Reports whether a language server can answer.
     *
     * @param project project of the search
     * @return whether a server of the project runs
     */
    private static boolean isServed(@NotNull final Project project) {
        return LspClientManager.getInstance(project).getClients(XiniLspIntegrationProvider.class).stream()
                .anyMatch((@NotNull final LspClient client) -> client.getState() == LspServerState.Running);
    }

    /**
     * The search for the uses of one name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Uses extends AbstractQuery<Usage> {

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
            if (!isServed(project)) {
                NotificationGroupManager.getInstance().getNotificationGroup("XINI").createNotification(
                        "The XINI language server is not ready. Search again in a moment.",
                        NotificationType.WARNING).notify(project);
                return true;
            }
            for (final SearchTarget target : ReadAction.compute(() -> targets(project, this.name))) {
                final Query<? extends Usage> query = SearchService.getInstance().searchParameters(
                        new Delegated(project, target, this.parameters.getSearchScope()));
                if (!query.forEach((Processor<Usage>) (@NotNull final Usage use) ->
                        this.isDeclaration(use) || consumer.process(use))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Reports whether the server names the declaration itself.
         *
         * @param use a place from the server
         * @return whether it is the declared name
         */
        private boolean isDeclaration(@NotNull final Usage use) {
            return ReadAction.compute(() -> use instanceof final PsiUsage part
                    && this.name.file().equals(part.getFile())
                    && this.name.range().intersectsStrict(part.getRange()));
        }
    }

    /**
     * The search that the platform runs for the language server.
     *
     * @param getProject project of the search
     * @param getTarget target of the server
     * @param getSearchScope files the user wants to search
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Delegated(@NotNull Project getProject, @NotNull SearchTarget getTarget,
                             @NotNull SearchScope getSearchScope) implements UsageSearchParameters {

        /**
         * Tells whether the search still makes sense.
         *
         * @return {@code true} while the project is open
         */
        @Override
        public boolean areValid() {
            return !this.getProject.isDisposed();
        }
    }
}
