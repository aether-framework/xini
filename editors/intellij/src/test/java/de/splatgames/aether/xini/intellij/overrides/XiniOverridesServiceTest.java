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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests when the server is asked and what is kept, in a project on disk with a server that is a function.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The store of overriding keys")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniOverridesServiceTest extends OverridesTestCase {

    /**
     * Pause of the service in the tests in milliseconds.
     */
    private static final long PAUSE = 150;

    /**
     * Files the server was asked for, one name for each request.
     */
    @NotNull
    private final List<String> asked = new CopyOnWriteArrayList<>();

    /**
     * Requests that ran on the thread of the user interface or with read access.
     */
    @NotNull
    private final AtomicInteger misplaced = new AtomicInteger();

    /**
     * Number of times the gutter was drawn again.
     */
    @NotNull
    private final AtomicInteger redrawn = new AtomicInteger();

    /**
     * What the server answers for a file.
     */
    @NotNull
    private volatile Function<VirtualFile, @Nullable KeyOverrides> server = file -> answer(true, 2, "file:///a.xini");

    /**
     * Files that editors show side by side, or {@code null} for the one that is selected.
     */
    @Nullable
    private volatile List<VirtualFile> sideBySide;

    /**
     * What happens when the gutter is drawn again.
     */
    @NotNull
    private volatile Runnable onRedraw = () -> { };

    /**
     * Service under test.
     */
    private XiniOverridesService service;

    /**
     * Creates the service.
     */
    @BeforeEach
    void create() {
        this.service = new XiniOverridesService(this.ide.getProject(), () -> this.client, this::shown, (client, file) -> {
            this.asked.add(file.getName());
            if (ApplicationManager.getApplication().isDispatchThread()
                    || ApplicationManager.getApplication().isReadAccessAllowed()) {
                this.misplaced.incrementAndGet();
            }
            return this.server.apply(file);
        }, PAUSE, file -> {
            this.redrawn.incrementAndGet();
            this.onRedraw.run();
        });
    }

    /**
     * Ends the service.
     */
    @AfterEach
    void end() {
        EdtTestUtil.runInEdtAndWait(() -> Disposer.dispose(this.service));
        assertEquals(0, this.misplaced.get(), "requests on the UI thread or with read access");
    }

    @Test
    @DisplayName("asks once for a shown file and gives the key at its place")
    void asksOnce() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");

        assertEquals(List.of("db.port 13-17"), this.awaitMarks(file, 1));
        this.settle();
        assertEquals(List.of("db.port 13-17"), this.marks(file));
        assertEquals(List.of("app.xini"), this.asked);
        assertEquals(1, this.redrawn.get());
    }

    @Test
    @DisplayName("asks once for many keys that follow one another quickly, and draws nothing again")
    void asksOnceForManyKeys() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        // All in one step of the UI thread, so that a busy machine puts no pause between two of them.
        EdtTestUtil.runInEdtAndWait(() -> {
            for (int key = 0; key < 20; key++) {
                this.insert(file, TEXT.length() + key, "x");
            }
        });
        this.settle();

        assertEquals(List.of("app.xini", "app.xini"), this.asked);
        assertEquals(List.of("db.port 13-17"), this.marks(file));
        assertEquals(1, this.redrawn.get(), "the same answer looks the same");
    }

    @Test
    @DisplayName("moves a key with its line before the server answers again, and forgets a deleted one")
    void movesWithTheText() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.server = asked -> null;

        this.insert(file, 0, "\n");
        assertEquals(List.of("db.port 14-18"), this.marks(file));

        this.edit(file, document -> document.deleteString(14, 23));
        assertEquals(List.of(), this.marks(file));
    }

    @Test
    @DisplayName("draws nothing again when the new answer only follows the moved line")
    void followsAMovedLine() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.server = asked -> answer(true, 3, "file:///a.xini");

        this.insert(file, 0, "\n");
        this.settle();

        assertEquals(List.of("app.xini", "app.xini"), this.asked);
        assertEquals(List.of("db.port 14-18"), this.marks(file));
        assertEquals(1, this.redrawn.get());
    }

    @Test
    @DisplayName("throws an answer for an older text away and asks again")
    void throwsAnOldAnswerAway() throws Exception {
        final CountDownLatch working = new CountDownLatch(1);
        final CountDownLatch changed = new CountDownLatch(1);
        this.server = asked -> {
            if (this.asked.size() > 1) {
                return answer(true, 3, "file:///new.xini");
            }
            working.countDown();
            await(changed);
            return answer(true, 2, "file:///old.xini");
        };
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.marks(file);
        await(working);
        this.insert(file, 0, "\n");
        changed.countDown();

        assertEquals(List.of("db.port 14-18"), this.awaitMarks(file, 1));
        assertEquals(1, this.redrawn.get());
        assertEquals("file:///new.xini", ReadAction.compute(() -> this.service.marks(file).getFirst().key()
                .overrides().getFirst().uri()));
    }

    @Test
    @DisplayName("shows what is known of an incomplete answer and asks until it is complete")
    void asksUntilComplete() throws Exception {
        this.server = asked -> answer(this.asked.size() > 2, 2, "file:///a.xini");
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.settle();

        assertEquals(3, this.asked.size());
        assertTrue(ReadAction.compute(() -> this.service.marks(file).getFirst().complete()));
        assertEquals(2, this.redrawn.get(), "once for the first answer and once for the complete one");
    }

    @Test
    @DisplayName("keeps the keys when the server fails, and asks three times")
    void keepsTheKeysOnFailures() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.server = asked -> null;
        this.insert(file, TEXT.length(), "x");
        this.settle();

        assertEquals(4, this.asked.size());
        assertEquals(List.of("db.port 13-17"), this.marks(file));
    }

    @Test
    @DisplayName("clears the keys with a complete and empty answer")
    void clearsTheKeys() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.server = asked -> new KeyOverrides(true, List.of());
        this.insert(file, TEXT.length(), "x");

        assertEquals(List.of(), this.awaitMarks(file, 0));
    }

    @Test
    @DisplayName("asks a new server once more when its first answer is empty")
    void asksOnceMoreAfterAnEmptyAnswer() throws Exception {
        this.server = asked -> this.asked.size() == 1 ? new KeyOverrides(true, List.of())
                : answer(true, 2, "file:///a.xini");
        final VirtualFile file = this.show(this.inside, "app.xini");

        assertEquals(1, this.awaitMarks(file, 1).size());
        assertEquals(2, this.asked.size());
    }

    @Test
    @DisplayName("skips a key behind the end of the text and a line")
    void skipsKeysOutsideTheText() throws Exception {
        this.server = asked -> new KeyOverrides(true, List.of(key(90, 0, 4), key(2, 0, 99), key(2, 4, 4),
                key(3, 0, 4)));
        final VirtualFile file = this.show(this.inside, "app.xini");

        assertEquals(List.of("db.port 22-26"), this.awaitMarks(file, 1));
    }

    @Test
    @DisplayName("asks only for the file that is shown, and for the other one when it is selected")
    void asksForShownFiles() throws Exception {
        final VirtualFile first = this.show(this.inside, "first.xini");
        this.awaitMarks(first, 1);
        final VirtualFile second = this.show(this.inside, "second.xini");
        this.awaitMarks(second, 1);
        this.asked.clear();

        this.insert(second, 0, "\n");
        this.settle();
        assertEquals(List.of("second.xini"), this.asked);

        this.select("first.xini");
        this.settle();
        assertEquals(List.of("second.xini", "first.xini"), this.asked);

        this.select("second.xini");
        this.settle();
        assertEquals(2, this.asked.size(), "a complete answer is kept");
    }

    @ParameterizedTest(name = "while the server works: {0}")
    @DisplayName("waits for the pause before it asks for the second of two files when something changes")
    @ValueSource(booleans = {true, false})
    void pausesBetweenFiles(final boolean working) throws Exception {
        final VirtualFile first = this.show(this.inside, "first.xini");
        final VirtualFile second = this.show(this.inside, "second.xini");
        this.sideBySide = List.of(first, second);
        this.awaitMarks(first, 1);
        this.awaitMarks(second, 1);
        this.settle();
        this.asked.clear();
        final AtomicInteger changes = new AtomicInteger();
        final Runnable change = () -> {
            if (changes.getAndIncrement() == 0) {
                this.service.changed();
            }
        };
        if (!working) {
            this.onRedraw = change;
        }
        this.server = file -> {
            if (working) {
                change.run();
            }
            return answer(true, 2, "file:///b.xini");
        };

        this.service.changed();
        this.settle();

        assertEquals(List.of("first.xini", "first.xini", "second.xini"), this.asked);
    }

    @Test
    @DisplayName("asks after a change of an included file on disk, but not after one of another kind")
    void asksAfterChangesOnDisk() throws Exception {
        final Path included = Files.writeString(this.inside.resolve("base.INI"), "a = 1\n");
        final Path unrelated = Files.writeString(this.inside.resolve("notes.txt"), "a\n");
        final Path foreign = Files.writeString(this.outside.resolve("foreign.ini"), "a = 1\n");
        for (final Path path : List.of(included, unrelated, foreign)) {
            find(path);
        }
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.settle();
        this.asked.clear();

        this.replace(unrelated, "abc\n");
        this.replace(foreign, "a = 100\n");
        this.settle();
        assertEquals(List.of(), this.asked);

        this.replace(included, "a = 100\n");
        this.settle();
        assertEquals(List.of("app.xini"), this.asked);

        final VirtualFile gone = find(included);
        EdtTestUtil.runInEdtAndWait(() -> WriteAction.run(() -> gone.delete(this)));
        this.settle();
        assertEquals(List.of("app.xini", "app.xini"), this.asked);
    }

    @Test
    @DisplayName("asks after a file was copied into the project, but not after a copy out of it")
    void asksAfterACopy() throws Exception {
        final VirtualFile foreign = find(Files.writeString(this.outside.resolve("foreign.ini"), "a = 1\n"));
        final VirtualFile own = find(Files.writeString(this.inside.resolve("own.ini"), "a = 1\n"));
        final VirtualFile project = find(this.inside);
        final VirtualFile elsewhere = find(this.outside);
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        this.settle();
        this.asked.clear();

        EdtTestUtil.runInEdtAndWait(() -> WriteAction.run(() -> foreign.copy(this, project, "base.ini")));
        this.settle();
        assertEquals(List.of("app.xini"), this.asked);

        EdtTestUtil.runInEdtAndWait(() -> WriteAction.run(() -> own.copy(this, elsewhere, "copy.ini")));
        this.settle();
        assertEquals(List.of("app.xini"), this.asked);
    }

    @Test
    @DisplayName("asks nothing for a file outside the project, nor after its change")
    void ignoresFilesOutside() throws Exception {
        final VirtualFile app = this.show(this.inside, "app.xini");
        this.awaitMarks(app, 1);
        final VirtualFile foreign = this.show(this.outside, "foreign.xini");
        this.marks(foreign);
        this.settle();
        this.insert(foreign, 0, "\n");
        this.settle();

        assertEquals(List.of("app.xini"), this.asked);
        assertEquals(List.of(), this.marks(foreign));
    }

    @Test
    @DisplayName("gives no key without a running server, and asks the next one")
    void followsTheServer() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);

        this.state = LspServerState.ShutdownNormally;
        assertEquals(List.of(), this.marks(file));
        this.client = null;
        assertEquals(List.of(), this.marks(file));

        this.state = LspServerState.Running;
        this.client = this.newClient();
        this.server = asked -> answer(true, 3, "file:///a.xini");
        assertEquals(List.of("db.port 13-17"), this.marks(file), "the last answer until the new one is there");
        assertTrue(until(() -> this.marks(file).equals(List.of("db.port 22-26"))), () -> "" + this.marks(file));
    }

    @Test
    @DisplayName("waits for a server that starts slowly")
    void waitsForTheServer() throws Exception {
        this.state = LspServerState.Initializing;
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.marks(file);
        Thread.sleep(6 * PAUSE);
        assertEquals(List.of(), this.asked);

        this.state = LspServerState.Running;
        assertTrue(until(() -> !this.asked.isEmpty()), "asked although nobody looks at the file again");
        assertEquals(1, this.awaitMarks(file, 1).size());
    }

    @Test
    @DisplayName("forgets a closed file and asks nothing for it")
    void forgetsAClosedFile() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        final XiniOverridesService.Marked mark = ReadAction.compute(() -> this.service.marks(file).getFirst());
        EdtTestUtil.runInEdtAndWait(() -> FileEditorManager.getInstance(this.ide.getProject()).closeFile(file));

        assertFalse(mark.marker().isValid(), "the document holds no place for the key any more");
        assertEquals(List.of(), this.marks(file));
        this.insert(file, 0, "\n");
        this.settle();
        assertEquals(1, this.asked.size());
    }

    @Test
    @DisplayName("ends with the project, also while the server works")
    void endsWithTheProject() throws Exception {
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.awaitMarks(file, 1);
        final XiniOverridesService.Marked mark = ReadAction.compute(() -> this.service.marks(file).getFirst());
        final CountDownLatch working = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        this.server = asked -> {
            working.countDown();
            await(closed);
            return answer(true, 3, "file:///late.xini");
        };
        this.insert(file, 0, "\n");
        await(working);
        EdtTestUtil.runInEdtAndWait(() -> Disposer.dispose(this.service));
        closed.countDown();
        this.insert(file, 0, "\n");
        this.settle();

        assertFalse(mark.marker().isValid());
        assertEquals(List.of(), this.marks(file));
        assertEquals(2, this.asked.size());
        assertEquals(1, this.redrawn.get());
    }

    /**
     * Returns the files that editors show.
     *
     * @return those that a test has set, else the selected one
     */
    @NotNull
    private List<VirtualFile> shown() {
        final List<VirtualFile> files = this.sideBySide;
        return files != null ? files
                : List.of(FileEditorManager.getInstance(this.ide.getProject()).getSelectedFiles());
    }

    /**
     * Changes a file outside the editor and has the platform notice it.
     *
     * @param path the file
     * @param text its new text
     * @throws IOException if it cannot be written
     */
    private void replace(@NotNull final Path path, @NotNull final String text) throws IOException {
        Files.writeString(path, text);
        find(path).refresh(false, false);
    }

    /**
     * Returns the keys of a file as the gutter gets them.
     *
     * @param file the file
     * @return the name and the place of each key
     */
    @NotNull
    private List<String> marks(@NotNull final VirtualFile file) {
        return ReadAction.compute(() -> this.service.marks(file).stream().map(mark -> mark.key().name() + " "
                + mark.marker().getStartOffset() + "-" + mark.marker().getEndOffset()).toList());
    }

    /**
     * Waits until a file has a number of keys.
     *
     * @param file the file
     * @param count the number
     * @return the keys
     * @throws InterruptedException if the test ends
     */
    @NotNull
    private List<String> awaitMarks(@NotNull final VirtualFile file, final int count) throws InterruptedException {
        assertTrue(until(() -> this.marks(file).size() == count), () -> count + " expected, but " + this.marks(file));
        return this.marks(file);
    }

    /**
     * Selects a file that is open and waits until the platform has told the service about it, which may happen after
     * the editor is shown.
     *
     * @param name name of the file
     * @throws Exception if the test ends or the file is gone
     */
    private void select(@NotNull final String name) throws Exception {
        final CountDownLatch told = new CountDownLatch(1);
        final MessageBusConnection connection = this.ide.getProject().getMessageBus().connect();
        try {
            // The service listens already, so it hears of the selection before this listener does.
            connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
                @Override
                public void selectionChanged(@NotNull final FileEditorManagerEvent event) {
                    if (event.getNewFile() != null && event.getNewFile().getName().equals(name)) {
                        told.countDown();
                    }
                }
            });
            this.show(this.inside, name);
            await(told);
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Waits until the service has asked for everything and plans nothing more.
     *
     * @throws InterruptedException if the test ends
     */
    private void settle() throws InterruptedException {
        assertTrue(until(this.service::isIdle), "the service does not come to rest");
    }

    /**
     * Waits for a signal for at most 20 seconds.
     *
     * @param signal the signal
     */
    private static void await(@NotNull final CountDownLatch signal) {
        try {
            assertTrue(signal.await(20, TimeUnit.SECONDS), "no signal");
        } catch (final InterruptedException end) {
            throw new IllegalStateException(end);
        }
    }

    /**
     * Returns an answer with one key.
     *
     * @param complete whether it is complete
     * @param line line of the key
     * @param uri file the key overrides
     * @return the answer
     */
    @NotNull
    private static KeyOverrides answer(final boolean complete, final int line, @NotNull final String uri) {
        return new KeyOverrides(complete, List.of(new KeyOverrides.Key("db.port", new KeyOverrides.Place(line, 0, line,
                4), List.of(new KeyOverrides.Target(uri, 1, 0)), List.of())));
    }

    /**
     * Returns a key that leads to one place.
     *
     * @param line line of the key
     * @param start column of its start
     * @param end column of its end
     * @return the key
     */
    @NotNull
    private static KeyOverrides.Key key(final int line, final int start, final int end) {
        return new KeyOverrides.Key("db.port", new KeyOverrides.Place(line, start, line, end), List.of(),
                List.of(new KeyOverrides.Target("file:///a.xini", 1, 0)));
    }
}
