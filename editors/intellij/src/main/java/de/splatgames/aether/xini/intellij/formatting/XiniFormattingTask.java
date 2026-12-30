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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.diff.comparison.ComparisonManager;
import com.intellij.diff.comparison.ComparisonPolicy;
import com.intellij.diff.comparison.DiffTooBigException;
import com.intellij.diff.fragments.DiffFragment;
import com.intellij.diff.fragments.LineFragment;
import com.intellij.formatting.service.AsyncDocumentFormattingService;
import com.intellij.formatting.service.AsyncFormattingRequest;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.progress.impl.BackgroundableProcessIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.XiniServerFiles;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asks the server for the layout of one text and takes it over.
 *
 * <p>The platform would replace the whole text, outside of the undo steps of the user. The task therefore changes only
 * the places that differ, as one step, so the caret, the folds and the marks stay at their text. Only when the platform
 * waits for the answer, as before a commit, it gets the text itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniFormattingTask implements AsyncDocumentFormattingService.FormattingTask {

    /**
     * Name of the step in the undo menu.
     */
    @NotNull
    private static final String COMMAND = "Reformat Code";

    /**
     * Blanks and line ends that can end a text.
     */
    @NotNull
    private static final String SPACE = " \t\n";

    /**
     * The last task that a user started for a document. The reference is weak, because a document can outlive its
     * editor.
     */
    @NotNull
    private static final Key<WeakReference<XiniFormattingTask>> LAST = Key.create("xini.formatting.last");

    /**
     * Request of the platform.
     */
    @NotNull
    private final AsyncFormattingRequest request;

    /**
     * File with the text.
     */
    @NotNull
    private final VirtualFile file;

    /**
     * Document to change.
     */
    @NotNull
    private final Document document;

    /**
     * State of the document that the request belongs to.
     */
    private final long stamp;

    /**
     * Editor in which the user waits for a message, or {@code null} when nobody does.
     */
    @Nullable
    private final Editor asked;

    /**
     * First and last line of each part to format, or {@code null} for the whole text.
     */
    @Nullable
    private final List<int[]> lines;

    /**
     * Width of a level.
     */
    private final int width;

    /**
     * Whether blanks indent.
     */
    private final boolean blanks;

    /**
     * Whether the platform waits for the answer and changes the document itself.
     */
    private final boolean waits;

    /**
     * Whether the text is formatted because it is committed.
     */
    private final boolean commit;

    /**
     * Dialogs that were open at the start.
     */
    @NotNull
    private final ModalityState modality = ModalityState.defaultModalityState();

    /**
     * Whether the user stopped the task.
     */
    @NotNull
    private final AtomicBoolean cancelled = new AtomicBoolean();

    /**
     * Whether the platform has its answer.
     */
    @NotNull
    private final AtomicBoolean answered = new AtomicBoolean();

    /**
     * Creates the task.
     *
     * @param request request of the platform
     * @param file file with the text
     * @param document document to change
     * @param asked editor in which the user waits for a message, or {@code null}
     * @param lines first and last line of each part to format, or {@code null} for the whole text
     * @param width width of a level
     * @param blanks whether blanks indent
     * @param waits whether the platform waits for the answer
     * @param commit whether the text is formatted because it is committed
     */
    XiniFormattingTask(@NotNull final AsyncFormattingRequest request, @NotNull final VirtualFile file,
                       @NotNull final Document document, @Nullable final Editor asked,
                       @Nullable final List<int[]> lines, final int width, final boolean blanks,
                       final boolean waits, final boolean commit) {
        this.request = request;
        this.file = file;
        this.document = document;
        this.stamp = document.getModificationStamp();
        this.asked = asked;
        this.lines = lines;
        this.width = width;
        this.blanks = blanks;
        this.waits = waits;
        this.commit = commit;
        if (asked != null) {
            final WeakReference<XiniFormattingTask> last = document.getUserData(LAST);
            final XiniFormattingTask earlier = last == null ? null : last.get();
            if (earlier != null) {
                // It may still wait for the server. Of two that change the text the second one finds it changed.
                earlier.cancel();
            }
            document.putUserData(LAST, new WeakReference<>(this));
        }
    }

    /**
     * Reports whether nobody needs the answer any more.
     *
     * @return whether the task was stopped or replaced by a newer one, or its editor is closed
     */
    boolean isStopped() {
        return this.cancelled.get() || this.asked != null && this.asked.isDisposed();
    }

    /**
     * Stops the task. A request that already runs ends by itself, and its answer is not used.
     *
     * @return always {@code true}
     */
    @Override
    public boolean cancel() {
        this.cancelled.set(true);
        return true;
    }

    /**
     * Asks the server and takes over its answer.
     */
    @Override
    public void run() {
        try {
            this.format();
        } catch (final ProcessCanceledException stopped) {
            this.answer(null);
            throw stopped;
        }
    }

    /**
     * Waits for a server and formats the text.
     *
     * <p>A server starts only when no dialog of the platform is open, and the progress of this very request can be one.
     * A user who waits for the text therefore gets it a moment after the request has ended, and can stop the wait in
     * the status bar.
     */
    private void format() {
        final XiniServerFiles servers = XiniServerFiles.of(this.request.getContext().getProject());
        final LspClient client = servers.awaitAny(this::isStopped);
        if (client != null || this.isStopped() || this.asked == null || this.waits) {
            this.format(client);
            return;
        }
        this.answer(null);
        final Project project = this.request.getContext().getProject();
        final Task.Backgroundable wait =
                new Task.Backgroundable(project, "Waiting for the XINI language server", true) {
                    @Override
                    public void run(@NotNull final ProgressIndicator indicator) {
                        final LspClient started = servers.awaitAny(
                                () -> indicator.isCanceled() || XiniFormattingTask.this.isStopped());
                        indicator.checkCanceled();
                        XiniFormattingTask.this.format(started);
                    }
                };
        // An IDE without a screen would run the task on the dispatch thread, which the start of the server needs.
        ApplicationManager.getApplication().invokeLater(() -> ProgressManager.getInstance()
                .runProcessWithProgressAsynchronously(wait, new BackgroundableProcessIndicator(wait)),
                this.modality, project.getDisposed());
    }

    /**
     * Asks a server and takes over its answer.
     *
     * @param client the client of the server, or {@code null} when none runs
     */
    private void format(@Nullable final LspClient client) {
        if (this.isStopped()) {
            this.answer(null);
            return;
        }
        final String text = this.request.getDocumentText();
        final XiniOverridesServer.Layout layout = client == null ? null : XiniOverridesServer.format(client,
                this.file, text, this.lines, this.width, this.blanks);
        if (layout == null) {
            this.failed(client != null);
            return;
        }
        final String formatted = layout.text();
        final boolean taken;
        if (this.waits || formatted == null) {
            // The platform does not take over a text for a document that has changed, and does not say so.
            taken = formatted == null || this.document.getModificationStamp() == this.stamp;
            this.answer(formatted);
        } else {
            taken = this.change(changes(text, formatted));
            this.answer(null);
        }
        if (taken) {
            this.report(formatted != null, layout.reason());
        } else if (!this.isStopped()) {
            this.report(false, "the text changed in the meantime");
        }
    }

    /**
     * Changes the document as one step, unless it is no longer the text that was formatted.
     *
     * @param changes the changes in the order of the text
     * @return whether the document changed
     */
    private boolean change(@NotNull final List<Change> changes) {
        final Project project = this.request.getContext().getProject();
        final AtomicBoolean changed = new AtomicBoolean();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            if (project.isDisposed() || this.isStopped()
                    || this.document.getModificationStamp() != this.stamp) {
                return;
            }
            WriteCommandAction.writeCommandAction(project).withName(COMMAND).run(() -> {
                for (final Change change : changes.reversed()) {
                    this.document.replaceString(change.start(), change.end(), change.text());
                }
                changed.set(true);
            });
        }, this.modality);
        return changed.get();
    }

    /**
     * Ends the request of the platform, once.
     *
     * @param text the text that the platform takes over, or {@code null} for none
     */
    private void answer(@Nullable final String text) {
        if (this.answered.compareAndSet(false, true)) {
            this.request.onTextReady(text);
        }
    }

    /**
     * Says that there is no answer.
     *
     * @param running whether a server runs, which then needed too long or failed
     */
    private void failed(final boolean running) {
        final String reason = running ? "The XINI language server gave no answer. Try again in a moment."
                : "The XINI language server is not ready. Try again in a moment.";
        if (this.asked == null) {
            this.request.onError("'" + this.file.getName() + "' is not formatted", reason);
            return;
        }
        this.answer(null);
        this.say("Not formatted: " + reason, true);
    }

    /**
     * Tells how the formatting ended: in the editor to a user who asked for it, and as a notification when the text
     * goes into a commit. After a save it stays silent, because that happens all the time.
     *
     * @param changed whether the text changes
     * @param reason why a part keeps its layout, or {@code null}
     */
    private void report(final boolean changed, @Nullable final String reason) {
        if (this.asked != null) {
            this.say(message(changed, reason), reason != null);
        } else if (this.commit && reason != null) {
            final String title = "'" + this.file.getName() + "' is "
                    + (changed ? "formatted only in part" : "not formatted");
            NotificationGroupManager.getInstance().getNotificationGroup("XINI").createNotification(
                    StringUtil.escapeXmlEntities(title),
                    StringUtil.escapeXmlEntities(StringUtil.capitalize(reason)), NotificationType.WARNING)
                    .notify(this.request.getContext().getProject());
        }
    }

    /**
     * Returns the message for the user.
     *
     * @param changed whether the text changes
     * @param reason why a part keeps its layout, or {@code null}
     * @return the message, or {@code null} when the change speaks for itself
     */
    @Nullable
    static String message(final boolean changed, @Nullable final String reason) {
        if (reason != null) {
            return (changed ? "Formatted only in part: " : "Not formatted: ") + reason;
        }
        return changed ? null : "The layout is already right";
    }

    /**
     * Shows a message to a user who asked for the formatting.
     *
     * @param message the message, or {@code null} for none
     * @param problem whether it names something that is wrong
     */
    private void say(@Nullable final String message, final boolean problem) {
        final Editor editor = this.asked;
        if (editor == null || message == null) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            if (editor.isDisposed()) {
                return;
            }
            if (problem) {
                XiniServerFiles.show(editor, message);
            } else {
                HintManager.getInstance().showInformationHint(editor, message);
            }
        }, this.modality);
    }

    /**
     * Returns the places at which two texts differ.
     *
     * @param before the text of the document
     * @param after the formatted text
     * @return the changes in the order of the text
     */
    @NotNull
    static List<Change> changes(@NotNull final String before, @NotNull final String after) {
        final int end = CharArrayUtil.shiftBackward(before, before.length() - 1, SPACE) + 1;
        final int last = CharArrayUtil.shiftBackward(after, after.length() - 1, SPACE) + 1;
        final List<Change> changes = new ArrayList<>(inner(before.substring(0, end), after.substring(0, last)));
        if (!before.substring(end).equals(after.substring(last))) {
            // The comparison counts lines, and the one behind the last line end has no text to replace.
            changes.add(new Change(end, before.length(), after.substring(last)));
        }
        final StringBuilder text = new StringBuilder(before);
        for (final Change change : changes.reversed()) {
            text.replace(change.start(), change.end(), change.text());
        }
        return after.contentEquals(text) ? changes : List.of(new Change(0, before.length(), after));
    }

    /**
     * Returns the places at which two texts differ that do not end with a blank or a line end.
     *
     * @param before the text of the document
     * @param after the formatted text
     * @return the changes in the order of the text; they can miss the line end in front of a new or removed last line
     */
    @NotNull
    private static List<Change> inner(@NotNull final String before, @NotNull final String after) {
        final List<Change> changes = new ArrayList<>();
        try {
            for (final LineFragment lines : ComparisonManager.getInstance().compareLinesInner(before, after,
                    ComparisonPolicy.DEFAULT, new EmptyProgressIndicator())) {
                final int start = lines.getStartOffset1();
                final int from = lines.getStartOffset2();
                final List<DiffFragment> parts = lines.getInnerFragments();
                if (parts == null) {
                    changes.add(new Change(start, lines.getEndOffset1(),
                            after.substring(from, lines.getEndOffset2())));
                    continue;
                }
                for (final DiffFragment part : parts) {
                    changes.add(new Change(start + part.getStartOffset1(), start + part.getEndOffset1(),
                            after.substring(from + part.getStartOffset2(), from + part.getEndOffset2())));
                }
            }
        } catch (final DiffTooBigException tooBig) {
            return List.of(new Change(0, before.length(), after));
        }
        return changes;
    }

    /**
     * One change of the document.
     *
     * @param start start of the replaced part
     * @param end its end
     * @param text the new part
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Change(int start, int end, @NotNull String text) {
    }
}
