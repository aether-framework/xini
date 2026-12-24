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

import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.refactoring.rename.RenameHandler;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Starts Rename in a XINI file, or says why it cannot.
 *
 * <p>The platform renames with the language server, but it does nothing and says nothing when a file with a use is not
 * part of the project, and while the server does not know the file it offers a rename that changes one place only. So
 * this handler is the only one for XINI files. It checks what could go wrong before anything changes, and then hands
 * over to the handler of the platform, which {@link XiniRenameSupport} allows for that moment.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniRenameHandler implements RenameHandler {

    /**
     * Name that is asked for to learn which files a rename changes. No change of it is ever applied.
     */
    @NotNull
    private static final String TRIAL = "xini_name_on_trial";

    /**
     * Whether the platform takes over at the moment. Only the dispatch thread uses it.
     */
    private static boolean passing;

    /**
     * Creates the extension-point implementation.
     */
    public XiniRenameHandler() {
    }

    /**
     * Reports whether the platform may rename with the server at the moment.
     *
     * @return {@code true} while this handler hands over to it
     */
    static boolean isPassing() {
        return ApplicationManager.getApplication().isDispatchThread() && passing;
    }

    /**
     * Reports whether this handler takes care of a place.
     *
     * @param context the place
     * @return {@code true} in every editor with XINI, also where the server cannot rename
     */
    @Override
    public boolean isAvailableOnDataContext(@NotNull final DataContext context) {
        return !isPassing() && context.getData(CommonDataKeys.EDITOR) != null
                && context.getData(CommonDataKeys.PSI_FILE) instanceof XiniPsiFile;
    }

    /**
     * Renames the name at the caret.
     *
     * @param project project of the file
     * @param editor editor with the name
     * @param file file with the name
     * @param context the place
     */
    @Override
    public void invoke(@NotNull final Project project, @Nullable final Editor editor, @Nullable final PsiFile file,
                       @Nullable final DataContext context) {
        if (editor == null || file == null || context == null) {
            return;
        }
        final VirtualFile named = file.getViewProvider().getVirtualFile();
        final String[] problem = new String[1];
        if (XiniLibrary.address(named) != null) {
            problem[0] = "This name belongs to the XINI library and cannot be renamed.";
        } else {
            final XiniServerFiles files = XiniServerFiles.of(project);
            final LspClient client = files.client(named);
            if (client == null) {
                problem[0] = files.reason(named, "Rename again");
            } else {
                final Document document = editor.getDocument();
                final int offset = editor.getCaretModel().getOffset();
                final int line = document.getLineNumber(offset);
                final int character = offset - document.getLineStartOffset(line);
                final Runnable search = () -> problem[0] = problem(files, client,
                        XiniOverridesServer.renamed(client, named, line, character, TRIAL));
                if (!ProgressManager.getInstance().runProcessWithProgressSynchronously(search,
                        "Looking for the Files with This Name", true, project)) {
                    return;
                }
            }
        }
        if (problem[0] != null) {
            XiniServerFiles.show(editor, problem[0]);
        } else if (!pass(project, editor, file, context)) {
            XiniServerFiles.show(editor, XiniServerFiles.of(project).reason(named, "Rename again"));
        }
    }

    /**
     * Does nothing, because a name in a XINI file is renamed in an editor only.
     *
     * @param project the project
     * @param elements elements to rename
     * @param context the place
     */
    @Override
    public void invoke(@NotNull final Project project, @NotNull final PsiElement @NotNull [] elements,
                       @Nullable final DataContext context) {
    }

    /**
     * Hands over to the handler that is available only for this moment.
     *
     * @param project project of the file
     * @param editor editor with the name
     * @param file file with the name
     * @param context the place
     * @return whether there was one
     */
    private static boolean pass(@NotNull final Project project, @NotNull final Editor editor,
                                @NotNull final PsiFile file, @NotNull final DataContext context) {
        final List<RenameHandler> others = RenameHandler.EP_NAME.getExtensionList().stream()
                .filter((@NotNull final RenameHandler handler) -> !(handler instanceof XiniRenameHandler)
                        && !handler.isAvailableOnDataContext(context)).toList();
        passing = true;
        try {
            for (final RenameHandler handler : others) {
                if (handler.isAvailableOnDataContext(context)) {
                    handler.invoke(project, editor, file, context);
                    return true;
                }
            }
            return false;
        } finally {
            passing = false;
        }
    }

    /**
     * Looks for a file that the platform could not change.
     *
     * @param files files of the server
     * @param client client of the server
     * @param addresses addresses of the files with the name, none when the server refuses, which it says again when the
     *         platform asks, or {@code null} when it did not answer
     * @return what is wrong with the first such file or with the server, or {@code null}
     */
    @Nullable
    static String problem(@NotNull final XiniServerFiles files, @NotNull final LspClient client,
                          @Nullable final List<String> addresses) {
        if (addresses == null) {
            return "The XINI language server did not answer, so nothing was renamed. Rename again in a moment.";
        }
        for (final String address : addresses) {
            final VirtualFile file = XiniServerFiles.find(client, address);
            final String problem = ReadAction.compute(() -> {
                if (file == null || !file.isValid()) {
                    return "The file '" + address.substring(address.lastIndexOf('/') + 1) + "' was not found";
                }
                if (!files.isPart(file) && files.client(file) == null) {
                    return files.outside(file);
                }
                if (!file.isWritable()) {
                    return "The file '" + file.getName() + "' is read-only";
                }
                return FileDocumentManager.getInstance().getDocument(file) == null
                        ? "The file '" + file.getName() + "' cannot be edited here" : null;
            });
            if (problem != null) {
                return problem + ". It has this name too, so nothing was renamed.";
            }
        }
        return null;
    }
}
