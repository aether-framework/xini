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

package de.splatgames.aether.xini.intellij.check;

import com.intellij.ide.GeneralSettings;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.ide.projectView.ViewSettings;
import com.intellij.ide.projectView.impl.nodes.ExternalLibrariesNode;
import com.intellij.ide.util.treeView.AbstractTreeNode;
import com.intellij.lang.folding.FoldingBuilder;
import com.intellij.lang.folding.FoldingBuilderEx;
import com.intellij.lang.folding.LanguageFolding;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.extensions.PluginDescriptor;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

/**
 * Opens two projects in an IDE without a window and looks at what the XINI plugin shows for its library.
 *
 * <p>The check sees the plugin from outside, through the platform. Each line it writes begins with {@code IDE-CHECK};
 * the last one is {@code IDE-CHECK passed} when every expectation held. Every wait has a bound, and the process ends in
 * any case.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibraryIdeCheck implements ApplicationStarter {

    /**
     * Address of the library text most expectations are about.
     */
    @NotNull
    private static final String LIST = "xini:prelude/collections/list";

    /**
     * Text of the file in the project that uses XINI.
     */
    @NotNull
    private static final String APP = "#xini 1\n[server]\nport: int = 8080\nhosts: List<string> = []\n";

    /**
     * Text of a file in the project that looks like a part of the library.
     */
    @NotNull
    private static final String CLOCK =
            "#xini 1.1\n#module xini.clock\nscript {\n    pub fn now() -> offsetdatetime;\n}\n";

    /**
     * Number of expectations that did not hold.
     */
    private int failures;

    /**
     * Creates the check.
     */
    public LibraryIdeCheck() {
    }

    /**
     * Asks for a thread of its own, so that the check may wait while the IDE works.
     *
     * @return {@code NOT_IN_EDT}
     */
    @Override
    public int getRequiredModality() {
        return NOT_IN_EDT;
    }

    /**
     * Runs the check and ends the process.
     *
     * @param arguments command line of the IDE, not used
     */
    @Override
    public void main(@NotNull final List<String> arguments) {
        try {
            this.check(Path.of(System.getProperty("xini.check.directory")));
        } catch (final Throwable broken) {
            broken.printStackTrace(System.out);
            this.expect("the check ran to its end", false, broken);
        }
        say(this.failures == 0 ? "passed" : "failed: " + this.failures);
        Runtime.getRuntime().halt(this.failures == 0 ? 0 : 1);
    }

    /**
     * Checks a project with XINI and one without.
     *
     * @param directory empty directory for the projects
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void check(@NotNull final Path directory) throws Exception {
        final Path plain = createProject(directory.resolve("plain"));
        final Path xini = createProject(directory.resolve("xini"));
        Files.writeString(Files.createDirectories(xini.resolve("config")).resolve("app.xini"), APP);
        // The project of XINI itself contains the sources of the library; they are files like any other.
        final List<Path> sources = List.of(xini.resolve("xini-model/src/main/stdlib/capability/clock.xini"),
                xini.resolve("xini-library/clock.xini"));
        for (final Path source : sources) {
            Files.createDirectories(source.getParent());
            Files.writeString(source, CLOCK);
        }

        GeneralSettings.getInstance().setConfirmOpenNewProject(GeneralSettings.OPEN_PROJECT_NEW_WINDOW);
        final Project other = open(plain);
        final Project project = open(xini);
        this.expect("a project with a XINI file lists four modules without opening one",
                await(() -> libraries(project).size() == 4), libraries(project));
        this.expect("the modules have their names", libraries(project).stream().map(LibraryIdeCheck::nameOf).toList()
                .containsAll(List.of("xini:prelude", "xini:clock", "xini:env", "xini:random")), libraries(project));
        for (final AbstractTreeNode<?> library : libraries(project)) {
            this.expect("the entry shows its content", read(() -> !library.getChildren().isEmpty()), nameOf(library));
        }

        final VirtualFile app = LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(xini.resolve("config/app.xini"));
        openEditor(project, app);
        final LspClient client = this.client(project);
        this.checkAddresses(project, client);
        this.checkList(project, client);
        this.checkOwnFile(project, client, app);
        for (final Path source : sources) {
            this.checkOwnFile(project, client,
                    LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source));
        }
        this.checkUntouched(xini);

        this.expect("a project without a XINI file lists no module", libraries(other).isEmpty(), libraries(other));
        final Path late = Files.writeString(plain.resolve("late.xini"), APP);
        openEditor(other, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(late));
        this.expect("the modules appear with the first XINI file that is opened",
                await(() -> libraries(other).size() == 4), libraries(other));

        final Path empty = createProject(directory.resolve("arrival"));
        final Project waiting = open(empty);
        this.expect("a project without a XINI file lists no module before one arrives", libraries(waiting).isEmpty(),
                libraries(waiting));
        final Path arrived = Files.writeString(empty.resolve("late.xini"), APP);
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(arrived);
        this.expect("the modules appear when a XINI file arrives that nobody opens",
                await(() -> libraries(waiting).size() == 4), libraries(waiting));
        this.checkLog(directory);
    }

    /**
     * Checks that the log of the IDE holds no severe entry that names the plugin or this check.
     *
     * @param directory directory of the projects, below which the IDE keeps its log
     * @throws IOException if the log cannot be read
     */
    private void checkLog(@NotNull final Path directory) throws IOException {
        final String logs = System.getProperty("idea.log.path");
        final Path log = logs == null ? null : Path.of(logs).resolve("idea.log");
        this.expect("the IDE log is found", log != null && Files.isRegularFile(log), logs);
        if (log == null || !Files.isRegularFile(log)) {
            return;
        }
        final List<String> severe = new ArrayList<>();
        final StringBuilder entry = new StringBuilder();
        boolean isSevere = false;
        for (final String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
            // An entry starts with a time stamp and goes on with its stack trace.
            if (line.length() > 4 && Character.isDigit(line.charAt(0)) && line.charAt(4) == '-') {
                this.collect(severe, isSevere, entry);
                entry.setLength(0);
                isSevere = line.contains("SEVERE");
            }
            entry.append(line).append('\n');
        }
        this.collect(severe, isSevere, entry);
        this.expect("the log has no severe entry of the plugin", severe.isEmpty(), severe);
    }

    /**
     * Adds a log entry to the list when it is severe and names the plugin or this check.
     *
     * @param severe list of the entries found
     * @param isSevere whether the entry is severe
     * @param entry text of the entry with its stack trace
     */
    private void collect(@NotNull final List<String> severe, final boolean isSevere,
                         @NotNull final StringBuilder entry) {
        final String text = entry.toString();
        if (isSevere && (text.contains("xini") || text.contains("Xini") || text.contains("LibraryIdeCheck"))) {
            severe.add(text);
        }
    }

    /**
     * Checks that every library text opens by its address, is read-only and has colours, and that its names lead
     * somewhere.
     *
     * @param project project with XINI
     * @param client running language client
     * @throws Exception if the IDE cannot answer
     */
    private void checkAddresses(@NotNull final Project project, @NotNull final LspClient client) throws Exception {
        final VirtualFile list = find(client, LIST);
        final VirtualFile root = list.getParent().getParent().getParent();
        final List<String> problems = new ArrayList<>();
        final int[] counts = new int[2];
        for (final VirtualFile file : read(() -> VfsUtil.collectChildrenRecursively(root))) {
            if (file.isDirectory() || !"xini".equals(file.getExtension())) {
                continue;
            }
            counts[0]++;
            final String path = VfsUtilCore.getRelativePath(file, root, '/');
            final String address = "xini:" + path.substring(0, path.length() - ".xini".length());
            if (!file.equals(client.getDescriptor().findFileByUri(address))) {
                problems.add("not found: " + address);
            }
            if (file.isWritable() || client.getDescriptor().isSupportedFile(file)) {
                problems.add("writable or served: " + address);
            }
            if (colours(project, file).stream().noneMatch(colour -> colour.contains("XINI_"))) {
                problems.add("no colours: " + address);
            }
            final List<String> dangling = read(() -> {
                final List<String> found = new ArrayList<>();
                for (final PsiReference reference : PsiManager.getInstance(project).findFile(file).getReferences()) {
                    counts[1]++;
                    if (reference.resolve() == null) {
                        found.add("leads nowhere: " + address + " " + reference.getRangeInElement());
                    }
                }
                return found;
            });
            problems.addAll(dangling);
        }
        say("looked at " + counts[0] + " texts with " + counts[1] + " references in " + root.getUrl());
        this.expect("every library text is found, read-only, coloured and linked",
                counts[0] == 32 && counts[1] > 0 && problems.isEmpty(), problems);
        for (final String unknown : List.of("xini:nothing", "xini:prelude", "xini:../modules", "xini:CLOCK")) {
            this.expect("an unknown address has no file", client.getDescriptor().findFileByUri(unknown) == null,
                    unknown);
        }
    }

    /**
     * Checks the text of {@code List<T>} in detail.
     *
     * @param project project with XINI
     * @param client running language client
     * @throws Exception if the IDE cannot answer
     */
    private void checkList(@NotNull final Project project, @NotNull final LspClient client) throws Exception {
        final VirtualFile list = find(client, LIST);
        this.expect("the external libraries contain the text", read(() -> externalLibraries(project).contains(list)),
                list);
        final Editor editor = openEditor(project, list);
        final String text = editor.getDocument().getText();
        final List<String> colours = colours(project, list);
        this.expect("fn is a keyword", colours.contains("fn XINI_KEYWORD"), colours);
        this.expect("len is a declared function", colours.contains("len XINI_FUNCTION_DECLARATION"), colours);

        final int use = text.indexOf("-> int;") + "-> ".length();
        final PsiFile file = read(() -> PsiManager.getInstance(project).findFile(list));
        final PsiElement target = read(() -> {
            final PsiReference reference = file.findReferenceAt(use + 1);
            return reference == null || !"int".equals(reference.getRangeInElement().substring(text)) ? null
                    : reference.resolve();
        });
        this.expect("int leads to a declaration", target != null, "no target for the range of the name");
        final VirtualFile declared = find(client, "xini:prelude/numeric/integer");
        final int name = read(() -> FileDocumentManager.getInstance().getDocument(declared).getText())
                .indexOf("type int;") + "type ".length();
        this.expect("the declaration is in its own text", target != null && read(() -> declared.equals(
                target.getContainingFile().getVirtualFile()) && target.getTextOffset() == name), target);
        this.expect("white space leads nowhere", read(() -> file.findReferenceAt(use - 1)) == null, use - 1);

        final String documentation = documentation(file, use + 1);
        this.expect("int has documentation", documentation.contains("int"), documentation);
        final int folds = folds(file, editor.getDocument());
        this.expect("the text can be folded", folds > 0, folds);

        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(use + 1);
            final AnAction action = ActionManager.getInstance().getAction(IdeActions.ACTION_GOTO_DECLARATION);
            // An editor without a window has no frame above it that would name the project.
            final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
                    .add(CommonDataKeys.EDITOR, editor).add(CommonDataKeys.PSI_FILE, file)
                    .add(CommonDataKeys.VIRTUAL_FILE, list).build();
            action.actionPerformed(AnActionEvent.createEvent(action, context, null, "", ActionUiKind.NONE, null));
        });
        this.expect("go to declaration opens the declaring text with the caret on the name", await(() -> {
            final boolean[] there = new boolean[1];
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final Editor selected = FileEditorManager.getInstance(project).getSelectedTextEditor();
                there[0] = selected != null && selected.getCaretModel().getOffset() == name
                        && declared.equals(FileDocumentManager.getInstance().getFile(selected.getDocument()));
            });
            return there[0];
        }), List.of(FileEditorManager.getInstance(project).getSelectedFiles()));
    }

    /**
     * Checks that a XINI file of the project is left to the language server.
     *
     * @param project project with XINI
     * @param client running language client
     * @param app file of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkOwnFile(@NotNull final Project project, @NotNull final LspClient client,
                              @NotNull final VirtualFile app) throws Exception {
        final Method serves = client.getClass()
                .getMethod("isSupportedFile$intellij_platform_lsp_impl", VirtualFile.class);
        openEditor(project, app);
        this.expect("the language server serves the file of the project",
                read(() -> (Boolean) serves.invoke(client, app)), app);
        final List<String> colours = colours(project, app);
        this.expect("the file of the project gets no colour from the index",
                colours.stream().noneMatch(colour -> colour.contains("XINI_")), colours);
        final PsiFile file = read(() -> PsiManager.getInstance(project).findFile(app));
        this.expect("the file of the project gets no reference", read(() -> file.getReferences().length) == 0, app);
        this.expect("the file of the project gets no documentation", documentation(file, 12).isEmpty(), app);
        final int folds = folds(file, read(() -> FileDocumentManager.getInstance().getDocument(app)));
        this.expect("the file of the project gets no folds", folds == 0, folds);
    }

    /**
     * Checks that the plugin has stored nothing about the library in the project.
     *
     * @param directory directory of the project
     * @throws IOException if a file cannot be read
     */
    private void checkUntouched(@NotNull final Path directory) throws IOException {
        for (final Project project : ProjectManager.getInstance().getOpenProjects()) {
            ApplicationManager.getApplication().invokeAndWait(project::save);
        }
        this.expect("the file of the project is unchanged",
                APP.equals(Files.readString(directory.resolve("config/app.xini"))), directory);
        try (Stream<Path> files = Files.walk(directory)) {
            for (final Path file : files.filter(Files::isRegularFile).toList()) {
                final boolean shared = !file.endsWith(Path.of(".idea", "workspace.xml"));
                this.expect("no shared file of the project names the library",
                        !shared || !Files.readString(file).contains("xini-library"), file);
            }
        }
    }

    /**
     * Returns the language client of a project once it runs.
     *
     * @param project project with an open XINI file
     * @return the running client
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private LspClient client(@NotNull final Project project) throws Exception {
        final PluginDescriptor plugin = PluginManagerCore.getPlugin(PluginId.getId("de.splatgames.aether.xini"));
        final Class<? extends LspIntegrationProvider> provider = Class.forName(
                "de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider", true, plugin.getPluginClassLoader())
                .asSubclass(LspIntegrationProvider.class);
        final LspClientManager manager = LspClientManager.getInstance(project);
        this.expect("the language server runs", await(() -> {
            final Collection<? extends LspClient> clients = manager.getClients(provider);
            return !clients.isEmpty() && "Running".equals(clients.iterator().next().getState().toString());
        }), manager.getClients(provider));
        return manager.getClients(provider).iterator().next();
    }

    /**
     * Returns the file of a library address the way a location of the server is opened.
     *
     * @param client language client
     * @param address library address
     * @return the file
     */
    @NotNull
    private static VirtualFile find(@NotNull final LspClient client, @NotNull final String address) {
        final VirtualFile file = client.getDescriptor().findFileByUri(address);
        if (file == null) {
            throw new IllegalStateException("no file for " + address);
        }
        return file;
    }

    /**
     * Returns the coloured parts of a file as the editor shows them.
     *
     * @param project project of the editor
     * @param file file to colour
     * @return for each part its text, a space and the names of its colours
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> colours(@NotNull final Project project, @NotNull final VirtualFile file)
            throws Exception {
        return read(() -> {
            final EditorHighlighter highlighter =
                    EditorHighlighterFactory.getInstance().createEditorHighlighter(project, file);
            final CharSequence text = FileDocumentManager.getInstance().getDocument(file).getImmutableCharSequence();
            highlighter.setText(text);
            final List<String> colours = new ArrayList<>();
            for (final HighlighterIterator part = highlighter.createIterator(0); !part.atEnd(); part.advance()) {
                final StringBuilder colour = new StringBuilder();
                for (final TextAttributesKey key : part.getTextAttributesKeys()) {
                    colour.append(' ').append(key.getExternalName());
                }
                if (!colour.isEmpty()) {
                    colours.add(text.subSequence(part.getStart(), part.getEnd()).toString() + colour);
                }
            }
            return colours;
        });
    }

    /**
     * Returns the documentation the XINI plugin offers at an offset.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @return the documentation, or an empty text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String documentation(@NotNull final PsiFile file, final int offset) throws Exception {
        return read(() -> {
            final StringBuilder text = new StringBuilder();
            for (final DocumentationTargetProvider provider : DocumentationTargetProvider.EP_NAME.getExtensionList()) {
                if (provider.getClass().getSimpleName().equals("XiniLibraryDocumentation")) {
                    for (final DocumentationTarget target : provider.documentationTargets(file, offset)) {
                        text.append(target.computeDocumentation());
                    }
                }
            }
            return text.toString();
        });
    }

    /**
     * Returns the number of parts the XINI plugin folds.
     *
     * @param file file of the editor
     * @param document document of the editor
     * @return the number of parts
     * @throws Exception if the IDE cannot answer
     */
    private static int folds(@NotNull final PsiFile file, @NotNull final Document document) throws Exception {
        return read(() -> {
            int count = 0;
            for (final FoldingBuilder builder : LanguageFolding.INSTANCE.allForLanguage(file.getLanguage())) {
                if (builder.getClass().getSimpleName().equals("XiniLibraryFolding")) {
                    count += ((FoldingBuilderEx) builder).buildFoldRegions(file, document, false).length;
                }
            }
            return count;
        });
    }

    /**
     * Returns the node of the external libraries.
     *
     * @param project open project
     * @return a new node
     */
    @NotNull
    private static ExternalLibrariesNode externalLibraries(@NotNull final Project project) {
        return new ExternalLibrariesNode(project, ViewSettings.DEFAULT);
    }

    /**
     * Returns the entries below the external libraries.
     *
     * @param project open project
     * @return the entries
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<AbstractTreeNode<?>> libraries(@NotNull final Project project) throws Exception {
        return read(() -> List.copyOf(externalLibraries(project).getChildren()));
    }

    /**
     * Returns the name an entry shows.
     *
     * @param node entry of the tree
     * @return the name
     */
    @NotNull
    private static String nameOf(@NotNull final AbstractTreeNode<?> node) {
        return ReadAction.nonBlocking(() -> {
            node.update();
            return String.valueOf(node.getPresentation().getPresentableText());
        }).executeSynchronously();
    }

    /**
     * Creates a project with one module, which the language client needs to serve a file.
     *
     * @param directory directory of the project
     * @return the directory
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private static Path createProject(@NotNull final Path directory) throws IOException {
        Files.createDirectories(directory.resolve(".idea"));
        Files.writeString(directory.resolve(".idea/modules.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4"><component name="ProjectModuleManager"><modules>
                <module fileurl="file://$PROJECT_DIR$/check.iml" filepath="$PROJECT_DIR$/check.iml" />
                </modules></component></project>
                """);
        Files.writeString(directory.resolve("check.iml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <module type="EMPTY_MODULE" version="4"><component name="NewModuleRootManager">
                <content url="file://$MODULE_DIR$" /><orderEntry type="sourceFolder" forTests="false" />
                </component></module>
                """);
        return directory;
    }

    /**
     * Opens a project and waits until it is indexed.
     *
     * @param directory directory of the project
     * @return the project
     * @throws Exception if it cannot be opened
     */
    @NotNull
    private static Project open(@NotNull final Path directory) throws Exception {
        final Project project = ProjectManager.getInstance().loadAndOpenProject(directory.toString());
        if (project == null) {
            throw new IllegalStateException("cannot open " + directory);
        }
        DumbService.getInstance(project).waitForSmartMode();
        return project;
    }

    /**
     * Opens a file in an editor.
     *
     * @param project project of the editor
     * @param file file to open
     * @return the editor
     */
    @NotNull
    private static Editor openEditor(@NotNull final Project project, @NotNull final VirtualFile file) {
        final Editor[] editor = new Editor[1];
        ApplicationManager.getApplication().invokeAndWait(() -> editor[0] = FileEditorManager.getInstance(project)
                .openTextEditor(new OpenFileDescriptor(project, file), true));
        return editor[0];
    }

    /**
     * Asks the IDE with read access.
     *
     * @param question question to ask
     * @param <T> type of the answer
     * @return the answer
     * @throws Exception if the question fails
     */
    private static <T> T read(@NotNull final Callable<T> question) throws Exception {
        return ReadAction.nonBlocking(question).executeSynchronously();
    }

    /**
     * Waits for a condition for at most 30 seconds.
     *
     * @param condition condition to wait for
     * @return whether it held in time
     * @throws Exception if the condition fails
     */
    private static boolean await(@NotNull final Callable<Boolean> condition) throws Exception {
        final long end = System.nanoTime() + 30_000_000_000L;
        while (System.nanoTime() < end) {
            if (condition.call()) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }

    /**
     * Records one expectation and reports it when it does not hold.
     *
     * @param expectation what is expected
     * @param holds whether it holds
     * @param seen what was seen instead
     */
    private void expect(@NotNull final String expectation, final boolean holds, final Object seen) {
        if (!holds) {
            this.failures++;
            final String detail = String.valueOf(seen);
            say("FAILED " + expectation + ": " + detail.substring(0, Math.min(detail.length(), 2000)));
        }
    }

    /**
     * Writes one line the build shows.
     *
     * @param line text of the line
     */
    private static void say(@NotNull final String line) {
        System.out.println("IDE-CHECK " + line.replace('\n', ' '));
        System.out.flush();
    }
}
