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

import com.intellij.codeInsight.hint.EditorHintListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.HintHint;
import com.intellij.ui.LightweightHint;
import com.intellij.usageView.UsageViewBundle;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.messages.MessageBusConnection;
import com.intellij.util.ui.UIUtil;
import de.splatgames.aether.xini.intellij.XiniServerFiles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JLabel;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Puts the reason of an incomplete search in the place of the platform's hint that a name has no uses.
 *
 * <p>The platform counts what a search found and has no way to hear that something may be missing. Its hint comes a
 * moment after the search.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniNoUsesHint {

    /**
     * How long the platform may need for its hint, in seconds.
     */
    private static final long LONGEST = 10;

    /**
     * The wait of the last search in a project. The hint does not say which name it is about, so only one may wait.
     */
    @NotNull
    private static final Key<MessageBusConnection> WAITING = Key.create("xini.usages.hint");

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private XiniNoUsesHint() {
        throw new AssertionError("no instances");
    }

    /**
     * Waits for the hint of the platform in the editor of a file and replaces it. The wait of an earlier search in the
     * project ends.
     *
     * @param file file with the name
     * @param message why uses may be missing
     * @param project project of the search
     */
    static void replace(@NotNull final VirtualFile file, @NotNull final String message,
                        @NotNull final Project project) {
        replace(file, message, project, XiniServerFiles::show);
    }

    /**
     * Waits for the hint of the platform in the editor of a file and replaces it by a message shown in another way.
     * The wait of an earlier search in the project ends.
     *
     * @param file file with the name
     * @param message why uses may be missing
     * @param project project of the search
     * @param shown shows the message in the editor
     */
    static void replace(@NotNull final VirtualFile file, @NotNull final String message,
                        @NotNull final Project project, @NotNull final BiConsumer<Editor, String> shown) {
        final MessageBusConnection connection =
                ApplicationManager.getApplication().getMessageBus().connect(XiniServerFiles.of(project));
        waitWith(connection, project);
        connection.subscribe(EditorHintListener.TOPIC, new EditorHintListener() {

            /**
             * Replaces the hint when it says that there are no uses.
             *
             * @param editor editor with the hint
             * @param hint the hint
             * @param flags what closes it
             * @param place where it stands
             */
            @Override
            public void hintShown(@NotNull final Editor editor, @NotNull final LightweightHint hint, final int flags,
                                  @NotNull final HintHint place) {
                if (!file.equals(editor.getVirtualFile()) || !saysNone(hint.getComponent())) {
                    return;
                }
                connection.disconnect();
                // The platform is still showing its hint.
                ApplicationManager.getApplication().invokeLater(() -> {
                    hint.hide();
                    if (!editor.isDisposed()) {
                        shown.accept(editor, message);
                    }
                }, project.getDisposed());
            }
        });
        AppExecutorUtil.getAppScheduledExecutorService().schedule(connection::disconnect, LONGEST, TimeUnit.SECONDS);
    }

    /**
     * Forgets the reason of the search before, for which the platform showed no hint. Every search begins with this.
     *
     * @param project project of the search
     */
    static void forget(@NotNull final Project project) {
        waitWith(null, project);
    }

    /**
     * Ends the wait of the search before.
     *
     * @param next the connection that waits from now on, or {@code null} for none
     * @param project project of the searches
     */
    private static void waitWith(@Nullable final MessageBusConnection next, @NotNull final Project project) {
        final MessageBusConnection before;
        synchronized (WAITING) {
            before = project.getUserData(WAITING);
            project.putUserData(WAITING, next);
        }
        if (before != null) {
            before.disconnect();
        }
    }

    /**
     * Reports whether a hint says that a name has no uses.
     *
     * @param hint content of the hint
     * @return whether it does
     */
    private static boolean saysNone(@NotNull final Component hint) {
        final String none = UsageViewBundle.message("no.usages.found.in", "").strip();
        for (final Component part : UIUtil.uiTraverser(hint)) {
            final String text = part instanceof final JTextComponent area ? area.getText()
                    : part instanceof final JLabel label ? label.getText() : null;
            if (text != null && text.replaceAll("\\s+", " ").contains(none)) {
                return true;
            }
        }
        return false;
    }
}
