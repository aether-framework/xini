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
 * moment after the search. It does not say which name it is about, so only the search that began last in a project may
 * wait for it.
 *
 * <p>Instances are thread-safe.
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
     * The search that began last in a project.
     */
    @NotNull
    private static final Key<XiniNoUsesHint> LAST = Key.create("xini.usages.hint");

    /**
     * Project of the search.
     */
    @NotNull
    private final Project project;

    /**
     * Waits for the hint, {@code null} while the search has no reason.
     */
    @Nullable
    private MessageBusConnection waiting;

    /**
     * Whether a later search has begun.
     */
    private boolean over;

    /**
     * Creates the hint of one search.
     *
     * @param project project of the search
     */
    private XiniNoUsesHint(@NotNull final Project project) {
        this.project = project;
    }

    /**
     * Begins a search. The search before no longer waits for a hint, also when it ends after this one.
     *
     * @param project project of the search
     * @return the hint of the new search
     */
    @NotNull
    static XiniNoUsesHint begin(@NotNull final Project project) {
        final XiniNoUsesHint next = new XiniNoUsesHint(project);
        final XiniNoUsesHint before;
        synchronized (LAST) {
            before = project.getUserData(LAST);
            project.putUserData(LAST, next);
        }
        if (before != null) {
            before.end();
        }
        return next;
    }

    /**
     * Waits for the hint of the platform in the editor of a file and replaces it.
     *
     * @param file file with the name
     * @param message why uses may be missing
     */
    void replace(@NotNull final VirtualFile file, @NotNull final String message) {
        this.replace(file, message, XiniServerFiles::show);
    }

    /**
     * Waits for the hint of the platform in the editor of a file and replaces it by a message shown in another way.
     *
     * @param file file with the name
     * @param message why uses may be missing
     * @param shown shows the message in the editor
     */
    synchronized void replace(@NotNull final VirtualFile file, @NotNull final String message,
                              @NotNull final BiConsumer<Editor, String> shown) {
        if (this.over) {
            return;
        }
        if (this.waiting != null) {
            this.waiting.disconnect();
        }
        final Project own = this.project;
        final MessageBusConnection connection =
                ApplicationManager.getApplication().getMessageBus().connect(XiniServerFiles.of(own));
        this.waiting = connection;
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
                // The bus belongs to all projects, and two of them can show the same file.
                if (!own.equals(editor.getProject()) || !file.equals(editor.getVirtualFile())
                        || !saysNone(hint.getComponent())) {
                    return;
                }
                connection.disconnect();
                // The platform is still showing its hint.
                ApplicationManager.getApplication().invokeLater(() -> {
                    hint.hide();
                    if (!editor.isDisposed()) {
                        shown.accept(editor, message);
                    }
                }, own.getDisposed());
            }
        });
        AppExecutorUtil.getAppScheduledExecutorService().schedule(connection::disconnect, LONGEST, TimeUnit.SECONDS);
    }

    /**
     * Ends the wait, also one that has not begun.
     */
    private synchronized void end() {
        this.over = true;
        if (this.waiting != null) {
            this.waiting.disconnect();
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
