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

import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.MergeableLineMarkerInfo;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.SyntaxTraverser;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.swing.JLabel;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the icons of overriding keys, their texts and the places they lead to.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The icons of overriding keys")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniOverridesMarkersTest extends OverridesTestCase {

    /**
     * What the server answers.
     */
    @NotNull
    private volatile KeyOverrides answer = new KeyOverrides(true, List.of());

    /**
     * What the server does before it answers.
     */
    @NotNull
    private volatile Runnable server = () -> { };

    /**
     * Service that takes the place of the project's own.
     */
    private XiniOverridesService service;

    /**
     * Replaces the service of the project by one with a server that is a function.
     */
    @BeforeEach
    void create() {
        this.service = new XiniOverridesService(this.ide.getProject(), () -> this.client,
                () -> List.of(FileEditorManager.getInstance(this.ide.getProject()).getSelectedFiles()),
                (client, file) -> {
                    this.server.run();
                    return this.answer;
                }, 10, file -> { });
        ServiceContainerUtil.replaceService(this.ide.getProject(), XiniOverridesService.class, this.service,
                this.ide.getTestRootDisposable());
    }

    /**
     * Ends the service.
     */
    @AfterEach
    void end() {
        EdtTestUtil.runInEdtAndWait(() -> Disposer.dispose(this.service));
    }

    @Test
    @DisplayName("stand at the key, one for each direction")
    void bothDirections() throws Exception {
        final String base = this.write("base.xini");
        final String local = this.write("sub/local.xini");
        this.answer = new KeyOverrides(true, List.of(key("db.port", 0, List.of(target(base, 2)),
                List.of(target(local, 2)))));
        final List<LineMarkerInfo<?>> icons = this.icons(this.show(this.inside, "app.xini"), 2);

        assertEquals(List.of(AllIcons.Gutter.OverridingMethod, AllIcons.Gutter.OverridenMethod),
                icons.stream().map(LineMarkerInfo::getIcon).toList());
        assertEquals(List.of(13, 13), icons.stream().map(icon -> icon.startOffset).toList());
        assertEquals(List.of("<html>Overrides db.port in base.xini</html>",
                        "<html>Overridden in sub/local.xini</html>"),
                icons.stream().map(XiniOverridesMarkersTest::tooltip).toList());
        assertEquals(List.of("Overrides db.port in base.xini", "Overridden in sub/local.xini"),
                icons.stream().map(icon -> icon.createGutterRenderer().getAccessibleName()).toList());
    }

    @Test
    @DisplayName("are gone when the server stops")
    void goneWithoutServer() throws Exception {
        this.answer = new KeyOverrides(true, List.of(key("db.port", 0, List.of(target(this.write("base.xini"), 2)),
                List.of())));
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.icons(file, 1);
        this.state = LspServerState.ShutdownUnexpectedly;

        assertEquals(List.of(), this.icons(file));
    }

    @Test
    @DisplayName("show a name with markup as it is")
    void escapesNames() throws Exception {
        this.answer = new KeyOverrides(true, List.of(key("<b>&", 0, List.of(target(this.write("base.xini"), 2)),
                List.of())));

        assertEquals("<html>Overrides &lt;b&gt;&amp; in base.xini</html>",
                tooltip(this.icons(this.show(this.inside, "app.xini"), 1).getFirst()));
    }

    @Test
    @DisplayName("become one for keys of one line and one direction")
    void merges() throws Exception {
        final List<KeyOverrides.Target> targets = List.of(target(this.write("base.xini"), 2));
        this.answer = new KeyOverrides(true, List.of(key("a", 0, targets, List.of()), key("b", 7, targets, targets)));
        final List<MergeableLineMarkerInfo<?>> icons = new ArrayList<>();
        for (final LineMarkerInfo<?> icon : this.icons(this.show(this.inside, "app.xini"), 3)) {
            icons.add((MergeableLineMarkerInfo<?>) icon);
        }

        assertEquals(List.of("Overrides a in base.xini", "Overrides b in base.xini", "b is overridden in base.xini"),
                ReadAction.compute(() -> icons.stream().map(icon -> icon.getElementPresentation(icon.getElement()))
                        .toList()));
        final List<LineMarkerInfo<?>> merged = ReadAction.compute(() -> MergeableLineMarkerInfo.merge(icons, 0));
        assertEquals(2, merged.size());
        assertTrue(merged.stream().map(LineMarkerInfo::getIcon).toList().containsAll(
                List.of(AllIcons.Gutter.OverridingMethod, AllIcons.Gutter.OverridenMethod)));
    }

    @Test
    @DisplayName("say in how many files or places the other entries are")
    void describesPlaces() throws Exception {
        final String first = this.write("first.xini");
        final String second = this.write("sub/second.xini");
        final Path foreign = Files.writeString(this.outside.toRealPath().resolve("foreign.xini"), TEXT);
        find(foreign);

        assertEquals("in first.xini", this.describe(true, target(first, 1)));
        assertEquals("in 2 files", this.describe(true, target(first, 1), target(second, 1)));
        assertEquals("in 2 places of sub/second.xini", this.describe(true, target(second, 1), target(second, 2)));
        assertEquals("in 3 places of 2 files", this.describe(true, target(first, 1), target(second, 1),
                target(second, 2)));
        assertEquals("in at least 1 place", this.describe(false, target(first, 1)));
        assertEquals("in at least 2 places", this.describe(false, target(first, 1), target(second, 1)));
        assertEquals("in " + foreign, this.describe(true, target(foreign.toUri().toString(), 1)));
        assertEquals("in gone file.xini", this.describe(true, target("file:///nowhere/gone%20file.xini", 1)));
        assertEquals("in no address", this.describe(true, target("no address", 1)));
    }

    @Test
    @DisplayName("list the places in the order of the server with their lines")
    void listsPlaces() throws Exception {
        final String first = this.write("first.xini");
        final OverridePlaces places = this.places(true, target(first, 3), target("file:///nowhere/gone.xini", 4),
                target(first, 2), target(first, 90));

        assertEquals(List.of("first.xini:4 | host = 2 | true", "gone.xini:5 | not found | false",
                "first.xini:3 | port = 1 | true", "first.xini:91 |  | true"), rows(places));
    }

    @Test
    @DisplayName("list the text of the editor and not of the disk")
    void listsUnsavedText() throws Exception {
        final VirtualFile file = this.show(this.inside, "first.xini");
        this.insert(file, 13, "my_");

        assertEquals(List.of("first.xini:3 | my_port = 1 | true"),
                rows(this.places(true, target(file.toNioPath().toUri().toString(), 2))));
    }

    @Test
    @DisplayName("list at most 200 places and say how many there are besides")
    void listsManyPlaces() throws Exception {
        final KeyOverrides.Target target = target(this.write("first.xini"), 2);
        final List<String> exact = rows(new OverridePlaces(this.ide.getProject(), this.service,
                Collections.nCopies(200, target), true));
        final List<String> more = rows(new OverridePlaces(this.ide.getProject(), this.service,
                Collections.nCopies(203, target), true));

        assertEquals(200, exact.size());
        assertEquals("first.xini:3 | port = 1 | true", exact.getLast());
        assertEquals(201, more.size());
        assertEquals("and 3 more |  | false", more.getLast());
    }

    @Test
    @DisplayName("open the only place with a click, also behind the end of a file that became shorter")
    void opensThePlace() throws Exception {
        final String base = this.write("base.xini");
        this.click(this.places(true, new KeyOverrides.Target(base, 2, 5)));
        assertTrue(until(() -> "base.xini 18".equals(this.caret())), this::caret);

        this.click(this.places(true, new KeyOverrides.Target(this.write("short.xini"), 90, 5)));
        assertTrue(until(() -> ("short.xini " + TEXT.length()).equals(this.caret())), this::caret);
    }

    @Test
    @DisplayName("open the place the server means behind tabs and an emoji, and the end of a line that became shorter")
    void opensThePlaceBehindTabs() throws Exception {
        final Path path = this.inside.toRealPath().resolve("tabs.xini");
        Files.writeString(path, "#xini 1\n[db]\n\t\tport = 1\n\t\"\uD83D\uDE00\".host = 2\n");
        final String uri = path.toUri().toString();
        find(path);

        this.click(this.places(true, new KeyOverrides.Target(uri, 2, 2)));
        assertTrue(until(() -> "tabs.xini 15".equals(this.caret())), this::caret);

        this.click(this.places(true, new KeyOverrides.Target(uri, 3, 6)));
        assertTrue(until(() -> "tabs.xini 30".equals(this.caret())), this::caret);

        this.click(this.places(true, new KeyOverrides.Target(uri, 2, 40)));
        assertTrue(until(() -> "tabs.xini 23".equals(this.caret())), this::caret);
    }

    @Test
    @DisplayName("have an action that leads from the line of a key to the entry it overrides")
    void goesToSuper() throws Exception {
        final String base = this.write("base.xini");
        final String other = this.write("other.xini");
        this.answer = new KeyOverrides(true, List.of(key("port", 0, List.of(new KeyOverrides.Target(base, 2, 5)),
                List.of()), key("late", 7, List.of(target(other, 3)), List.of())));
        final VirtualFile file = this.show(this.inside, "app.xini");
        this.icons(file, 2);

        assertFalse(this.goToSuper(file, 9), "another line leads nowhere");
        assertTrue(this.goToSuper(file, 15));
        assertTrue(until(() -> "base.xini 18".equals(this.caret())), this::caret);
        assertTrue(this.goToSuper(this.show(this.inside, "app.xini"), 21));
        assertTrue(until(() -> "other.xini 22".equals(this.caret())), this::caret);

        this.answer = new KeyOverrides(true, List.of(key("port", 0, List.of(), List.of(target(base, 2)))));
        this.service.changed();
        this.icons(this.show(this.inside, "app.xini"), 1);
        assertFalse(this.goToSuper(file, 15), "a key that is only overridden leads nowhere");
    }

    @Test
    @DisplayName("have an action that waits for the first answer when no icon has asked before")
    void goesToSuperWithoutIcons() throws Exception {
        this.answer = new KeyOverrides(true, List.of(key("port", 0, List.of(new KeyOverrides.Target(
                this.write("base.xini"), 2, 5)), List.of())));
        final VirtualFile file = this.show(this.inside, "app.xini");

        assertTrue(this.goToSuper(file, 15));
        assertTrue(until(() -> "base.xini 18".equals(this.caret())), this::caret);
    }

    @Test
    @DisplayName("have an action that opens nothing when the caret has moved before the answer")
    void goesNowhereAfterAMove() throws Exception {
        this.answer = new KeyOverrides(true, List.of(key("port", 0, List.of(new KeyOverrides.Target(
                this.write("base.xini"), 2, 5)), List.of())));
        final CountDownLatch asked = new CountDownLatch(1);
        final CountDownLatch moved = new CountDownLatch(1);
        this.server = () -> {
            asked.countDown();
            await(moved);
        };
        final VirtualFile file = this.show(this.inside, "app.xini");

        assertTrue(this.goToSuper(file, 15));
        await(asked);
        EdtTestUtil.runInEdtAndWait(() -> FileEditorManager.getInstance(this.ide.getProject())
                .getSelectedTextEditor().getCaretModel().moveToOffset(16));
        moved.countDown();
        this.icons(file, 1);
        EdtTestUtil.runInEdtAndWait(UIUtil::dispatchAllInvocationEvents);
        assertEquals("app.xini 16", this.caret());
    }

    /**
     * Waits for a step of another thread.
     *
     * @param latch latch that the step opens
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS), "the step comes in time");
        } catch (final InterruptedException interrupted) {
            throw new AssertionError(interrupted);
        }
    }

    /**
     * Runs the action <em>Go to Super Method</em> where it is offered.
     *
     * @param file file that is shown
     * @param offset place of the caret
     * @return whether it is offered
     */
    private boolean goToSuper(@NotNull final VirtualFile file, final int offset) {
        final boolean[] offered = new boolean[1];
        EdtTestUtil.runInEdtAndWait(() -> {
            final Project project = this.ide.getProject();
            final Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
            editor.getCaretModel().moveToOffset(offset);
            final PsiFile shown = PsiManager.getInstance(project).findFile(file);
            final XiniGotoSuper action = new XiniGotoSuper();
            offered[0] = action.isValidFor(editor, shown);
            action.invoke(project, editor, shown);
        });
        return offered[0];
    }

    /**
     * Clicks on an icon that leads to some places.
     *
     * @param places the places
     */
    private void click(@NotNull final OverridePlaces places) {
        EdtTestUtil.runInEdtAndWait(() -> places.open(new RelativePoint(
                new MouseEvent(new JLabel(), MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, 1, false)), "Places"));
    }

    /**
     * Returns where the caret is.
     *
     * @return the name of the selected file and the offset, or an empty text without an editor
     */
    @NotNull
    private String caret() {
        final String[] caret = {""};
        EdtTestUtil.runInEdtAndWait(() -> {
            final Editor editor = FileEditorManager.getInstance(this.ide.getProject()).getSelectedTextEditor();
            if (editor != null) {
                caret[0] = editor.getVirtualFile().getName() + " " + editor.getCaretModel().getOffset();
            }
        });
        return caret[0];
    }

    /**
     * Writes a file of the project.
     *
     * @param name path of the file in the project
     * @return its address
     * @throws Exception if it cannot be written
     */
    @NotNull
    private String write(@NotNull final String name) throws Exception {
        final Path path = this.inside.toRealPath().resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, TEXT);
        find(path);
        return path.toUri().toString();
    }

    /**
     * Returns the places of an icon.
     *
     * @param complete whether there are no more
     * @param targets the places
     * @return the places
     */
    @NotNull
    private OverridePlaces places(final boolean complete, @NotNull final KeyOverrides.Target... targets) {
        return new OverridePlaces(this.ide.getProject(), this.service, List.of(targets), complete);
    }

    /**
     * Returns what a tooltip says about some places.
     *
     * @param complete whether there are no more
     * @param targets the places
     * @return the end of the tooltip
     */
    @NotNull
    private String describe(final boolean complete, @NotNull final KeyOverrides.Target... targets) {
        return ReadAction.compute(() -> this.places(complete, targets).describe());
    }

    /**
     * Returns the lines of a list.
     *
     * @param places the places of the list
     * @return for each line the place, the text and whether it can be opened
     */
    @NotNull
    private static List<String> rows(@NotNull final OverridePlaces places) {
        return ReadAction.compute(() -> places.rows().stream()
                .map(row -> row.place() + " | " + row.text() + " | " + (row.file() != null)).toList());
    }

    /**
     * Returns the tooltip of an icon.
     *
     * @param icon the icon
     * @return the tooltip
     */
    @NotNull
    private static String tooltip(@NotNull final LineMarkerInfo<?> icon) {
        return ReadAction.compute(icon::getLineMarkerTooltip);
    }

    /**
     * Waits until a file has a number of icons.
     *
     * @param file the file
     * @param count the number
     * @return the icons
     * @throws InterruptedException if the test ends
     */
    @NotNull
    private List<LineMarkerInfo<?>> icons(@NotNull final VirtualFile file, final int count)
            throws InterruptedException {
        assertTrue(until(() -> this.icons(file).size() == count), () -> count + " expected: " + this.icons(file));
        return this.icons(file);
    }

    /**
     * Returns the icons of a file as the gutter gets them.
     *
     * @param file the file
     * @return the icons
     */
    @NotNull
    private List<LineMarkerInfo<?>> icons(@NotNull final VirtualFile file) {
        return ReadAction.compute(() -> {
            final XiniOverridesMarkers markers = new XiniOverridesMarkers();
            final List<PsiElement> elements = SyntaxTraverser.psiTraverser(
                    PsiManager.getInstance(this.ide.getProject()).findFile(file)).toList();
            final List<LineMarkerInfo<?>> icons = new ArrayList<>();
            markers.collectSlowLineMarkers(elements, icons);
            elements.forEach(element -> assertNull(markers.getLineMarkerInfo(element)));
            return icons;
        });
    }

    /**
     * Returns a key in the third line.
     *
     * @param name name of the key
     * @param column column of its start
     * @param overrides entries it overrides
     * @param overriddenBy entries that override it
     * @return the key
     */
    @NotNull
    private static KeyOverrides.Key key(@NotNull final String name, final int column,
                                        @NotNull final List<KeyOverrides.Target> overrides,
                                        @NotNull final List<KeyOverrides.Target> overriddenBy) {
        return new KeyOverrides.Key(name, new KeyOverrides.Place(2, column, 2, column + 1), overrides, overriddenBy);
    }

    /**
     * Returns the start of a line.
     *
     * @param uri address of the file
     * @param line zero-based line
     * @return the place
     */
    @NotNull
    private static KeyOverrides.Target target(@NotNull final String uri, final int line) {
        return new KeyOverrides.Target(uri, line, 0);
    }
}
