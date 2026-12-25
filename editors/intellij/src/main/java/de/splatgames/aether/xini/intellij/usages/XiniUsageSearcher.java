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
import com.intellij.openapi.util.text.StringUtil;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds the uses of a declared name with the language server.
 *
 * <p>The declaration itself is left out of the answer, so that a name with one use leads straight to it. While the
 * server starts, the search waits for it. When it cannot ask, gets no answer or gets an incomplete one it says why,
 * because the platform would report a name without uses.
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
     * Says why uses may be missing. It is one message, because only one can take the place of the platform's hint.
     *
     * @param missing names of the files with uses that cannot be shown
     * @param reason reason of the server, or {@code null} when its answer is complete
     * @return the message, or {@code null} when no use is missing
     */
    @Nullable
    static String reason(@NotNull final Set<String> missing, @Nullable final String reason) {
        final List<String> reasons = new ArrayList<>();
        if (!missing.isEmpty()) {
            reasons.add("There are more uses in files that cannot be shown: " + String.join(", ", missing));
        }
        if (reason != null) {
            reasons.add(reason);
        }
        return reasons.isEmpty() ? null : String.join(". ", reasons);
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
            final XiniNoUsesHint hint = XiniNoUsesHint.begin(project);
            final XiniServerFiles files = XiniServerFiles.of(project);
            final VirtualFile file = this.name.file().getViewProvider().getVirtualFile();
            final LspClient client = files.await(file);
            if (client == null) {
                this.tell(files.reason(file, "Search again"), hint);
                return true;
            }
            final int offset = ReadAction.compute(() -> this.name.range().getStartOffset() + this.name.caret());
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                final int[] place = ReadAction.compute(() -> place(this.name.file(), offset));
                final XiniOverridesServer.Uses uses = place == null ? null
                        : XiniOverridesServer.uses(client, file, place[0], place[1]);
                // A complete answer has at least the declaration. Without it the server found no name at this place.
                if (uses != null && (!uses.places().isEmpty() || uses.reason() != null)) {
                    return this.show(client, uses, hint, consumer);
                }
                ProgressManager.checkCanceled();
                TimeoutUtil.sleep(PAUSE);
            }
            this.tell("The XINI language server gave no answer for this name, so uses may be missing. "
                    + "Search again in a moment.", hint);
            return true;
        }

        /**
         * Passes on the uses without the declaration, and says which are missing.
         *
         * @param client client of the server
         * @param uses answer of the server
         * @param hint hint of this search
         * @param consumer takes the uses until it has enough
         * @return whether the consumer took all of them
         */
        private boolean show(@NotNull final LspClient client, @NotNull final XiniOverridesServer.Uses uses,
                             @NotNull final XiniNoUsesHint hint,
                             @NotNull final Processor<? super Usage> consumer) {
            final Set<String> missing = new TreeSet<>();
            boolean none = true;
            boolean more = true;
            for (final XiniOverridesServer.Use use : uses.places()) {
                ProgressManager.checkCanceled();
                final VirtualFile file = XiniServerFiles.find(client, use.address());
                final XiniUse shown = ReadAction.compute(() -> usage(this.parameters.getProject(), file, use));
                if (shown == null) {
                    missing.add(use.address().substring(use.address().lastIndexOf('/') + 1));
                } else if (!ReadAction.compute(() -> this.isDeclaration(shown))) {
                    none = false;
                    more = ReadAction.compute(() -> consumer.process(shown));
                    if (!more) {
                        break;
                    }
                }
            }
            final String reason = reason(missing, uses.reason());
            if (reason != null) {
                this.tell(reason, none ? hint : null);
            }
            return more;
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
        private static XiniUse usage(@NotNull final Project project, @Nullable final VirtualFile found,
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
                    : new XiniUse(file, new TextRange(start, end), use.inactive());
        }

        /**
         * Shows why uses may be missing.
         *
         * @param message the message
         * @param hint takes the place of the platform's hint that the name has no uses, or {@code null} when the
         *             search found one
         */
        private void tell(@NotNull final String message, @Nullable final XiniNoUsesHint hint) {
            final Project project = this.parameters.getProject();
            NotificationGroupManager.getInstance().getNotificationGroup("XINI")
                    .createNotification(StringUtil.escapeXmlEntities(message), NotificationType.WARNING)
                    .notify(project);
            if (hint != null) {
                hint.replace(this.name.file().getViewProvider().getVirtualFile(), message);
            }
        }

        /**
         * Reports whether the server names the declaration itself. Needs read access.
         *
         * @param use a place from the server
         * @return whether it is the declared name
         */
        private boolean isDeclaration(@NotNull final XiniUse use) {
            return this.name.file().equals(use.file()) && this.name.range().intersectsStrict(use.range());
        }
    }
}
