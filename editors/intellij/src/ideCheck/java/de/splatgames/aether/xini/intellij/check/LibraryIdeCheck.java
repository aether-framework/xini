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

import java.io.UncheckedIOException;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.ExactFileNameMatcher;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.documentation.render.DocRenderItem;
import com.intellij.codeInsight.documentation.render.DocRenderItemManager;
import com.intellij.codeInsight.documentation.render.DocRenderManager;
import com.intellij.codeInsight.documentation.render.DocRenderPassFactory;
import com.intellij.find.actions.FindUsagesAction;
import com.intellij.find.usages.api.PsiUsage;
import com.intellij.find.usages.api.SearchTarget;
import com.intellij.find.usages.api.Usage;
import com.intellij.find.usages.api.UsageOptions;
import com.intellij.find.usages.impl.AllSearchOptions;
import com.intellij.find.usages.impl.ImplKt;
import com.intellij.ide.GeneralSettings;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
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
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorAction;
import com.intellij.openapi.editor.actionSystem.EditorActionManager;
import com.intellij.openapi.editor.actionSystem.TypedAction;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.extensions.PluginDescriptor;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.backend.documentation.DocumentationLinkHandler;
import com.intellij.platform.backend.documentation.DocumentationTarget;
import com.intellij.platform.backend.documentation.DocumentationTargetProvider;
import com.intellij.platform.backend.documentation.InlineDocumentation;
import com.intellij.platform.backend.documentation.InlineDocumentationProvider;
import com.intellij.platform.backend.documentation.LinkResolveResult;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiReference;
import com.intellij.psi.impl.DebugUtil;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Opens projects in an IDE without a window and looks at what the XINI plugin does there.
 *
 * <p>The system property {@code xini.check.part} names the part of the check that runs. Each part has an IDE and
 * projects of its own, so parts can run at the same time.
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
     * First version of the platform, as the first number of its build, that highlights a file only in a shown editor.
     */
    private static final int HIGHLIGHTS_WHEN_SHOWN = 263;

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
     * Text of a file whose key another file reads.
     */
    @NotNull
    private static final String SHARED = "#xini 1\n# A sentense.\n[server]\nport: int = 8080\n";

    /**
     * Text of the file that reads the key.
     */
    @NotNull
    private static final String READER =
            "#xini 1\n#scripts allow\n#include \"shared.xini\"\ncopy = ${ root.server.port }\n";

    /**
     * Text of the file that is edited.
     */
    @NotNull
    private static final String TYPED = """
            #xini 1.1
            #scripts allow
            /// The server.
            [server]
            port: int = 8080 # one
            hosts = ["a", "b", { name = "c" }]

            script {
                fn twice(x: int) -> int {
                    return x * 2;
                }
            }
            copy = ${ twice(root.server.port) }
            """;

    /**
     * Text of the file in which declarations are selected and moved.
     */
    @NotNull
    private static final String MOVED = """
            #xini 1.1
            #scripts allow
            [a]
            x = 1
            last = 2

            [b]
            y = 1

            script {
                /// Doubles.
                fn twice(n: int) -> int {
                    let x = n * 2;
                    x
                }

                fn one() -> int { 1 }
            }
            """;

    /**
     * Parts of a text that are typed into another one.
     */
    private static final List<String> TYPING = List.of("a", " ", "\n", "=", "[", "]", "{", "}", "\"", "#", "/// d\n",
            "${ 1 }", "script {\n", ", ", "\n[x]\n", "#xini 1\n");

    /**
     * Text of a file in the project that looks like a part of the library.
     */
    @NotNull
    private static final String CLOCK =
            "#xini 1.1\n#module xini.clock\nscript {\n    pub fn now() -> offsetdatetime;\n}\n";

    /**
     * Providers of rendered documentation comments.
     */
    @NotNull
    private static final ExtensionPointName<InlineDocumentationProvider> INLINE_PROVIDERS =
            ExtensionPointName.create("com.intellij.platform.backend.documentation.inlineDocumentationProvider");

    /**
     * Handlers of links in documentation.
     */
    @NotNull
    private static final ExtensionPointName<DocumentationLinkHandler> LINK_HANDLERS =
            ExtensionPointName.create("com.intellij.platform.backend.documentation.linkHandler");

    /**
     * Text of a file in the project with documentation comments.
     */
    @NotNull
    private static final String DOCUMENTED = """
            #xini 1

            [server]
            port: int = 8080

            script {
                /// Greatest load of the **server**.
                ///
                /// @author Ada Example <https://example.org/ada>
                /// @since 2.1
                const LIMIT = 10;

                /// Returns the double of a number, see [List::push].
                ///
                /// @param n the number
                fn double(n: int) -> int { n * 2 }
            }
            """;

    /**
     * Text of a file in the project whose configuration is documented.
     */
    @NotNull
    private static final String CONFIGURATION = """
            #xini 1.1
            //! Settings of the **shop**.
            //!
            //! @author Ada Example <https://example.org/ada>

            /// Where the shop listens.
            [server]
            /// Port of the shop, see [other] and <img src="https://example.org/x.png">.
            ///
            /// @since 2.1
            port: int = 8080
            // no documentation
            /// Opens [a script](javascript:alert(1)).
            hosts = [
                "a",
                "b"
            ]
            """;

    /**
     * Factor for every time limit of the check, 1 on the machine of a developer and more on a slow or shared one.
     */
    static final int PATIENCE = Integer.getInteger("xini.check.patience", 1);

    /**
     * Number of expectations that did not hold.
     */
    private int failures;

    /**
     * Number of waits for colours of the server.
     */
    private int waits;

    /**
     * Number of those waits after which the file had to be opened again.
     */
    private int reopened;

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
        CheckClock.start();
        try {
            final Path directory = Path.of(System.getProperty("xini.check.directory"));
            final String part = System.getProperty("xini.check.part", "");
            GeneralSettings.getInstance().setConfirmOpenNewProject(GeneralSettings.OPEN_PROJECT_NEW_WINDOW);
            switch (part) {
                case "library" -> this.checkLibrary(directory);
                case "view" -> this.checkView(directory);
                case "completion" -> this.checkCompletion(directory);
                case "navigation" -> this.checkNavigation(directory);
                case "editing" -> this.checkEditing(directory);
                default -> throw new IllegalArgumentException("there is no part '" + part + "'");
            }
            this.checkReopened();
            this.checkLog(directory);
        } catch (final CheckClock.OutOfTimeException late) {
            say("FAILED every step runs: the check stopped in the step '" + CheckClock.step() + "', because "
                    + late.getMessage());
        } catch (final Throwable broken) {
            broken.printStackTrace(System.out);
            this.expect("the step '" + CheckClock.step() + "' ran to its end", false, broken);
        }
        say(this.failures == 0 ? "passed" : "failed: " + this.failures);
        Runtime.getRuntime().halt(this.failures == 0 ? 0 : 1);
    }

    /**
     * Creates a project with one XINI file, opens both and waits for the language server.
     *
     * @param folder directory of the new project
     * @return the project
     * @throws Exception if the IDE cannot open it
     */
    @NotNull
    private Project serve(@NotNull final Path folder) throws Exception {
        createProject(folder);
        Files.writeString(Files.createDirectories(folder.resolve("config")).resolve("app.xini"), APP);
        final Project project = open(folder);
        openEditor(project, LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(folder.resolve("config/app.xini")));
        this.client(project);
        this.awaitIndexes(project);
        return project;
    }

    /**
     * Waits until the IDE has indexed a project and stays that way for a moment.
     *
     * <p>While it indexes, the IDE opens no completion list by itself, so a key typed then is answered with nothing.
     * Indexing starts again a moment after the first run, when the library becomes a part of the project.
     *
     * @param project open project
     * @throws Exception if the IDE cannot answer
     */
    private void awaitIndexes(@NotNull final Project project) throws Exception {
        final long[] since = {System.nanoTime()};
        this.expect("the indexing ends", await(() -> {
            if (DumbService.isDumb(project)) {
                since[0] = System.nanoTime();
                return false;
            }
            return System.nanoTime() - since[0] >= 2_000_000_000L;
        }), "the IDE still indexes");
    }

    /**
     * Checks Rename, Reformat Code, the hints in a line, the parameters of a call and a search without a server.
     *
     * @param directory empty directory for the project
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkEditing(@NotNull final Path directory) throws Exception {
        final Path folder = directory.resolve("editing");
        final Project project = this.serve(folder);
        new ServerFeatureChecks(this, project, folder).checkMore(find(this.client(project), LIST));
        CheckClock.step("hints", () -> new InlayHintChecks(this).check(project, folder));
        final RenameChecks rename =
                new RenameChecks(this, project, Files.createDirectories(folder.resolve("rename")));
        final ReloadChecks reload =
                new ReloadChecks(this, project, Files.createDirectories(folder.resolve("reload")));
        CheckClock.step("reload", reload::check);
        CheckClock.step("messages after a reload", reload::checkMessages);
        CheckClock.step("rename", () -> reload.expectNone("rename", () -> {
            rename.check();
            return null;
        }));
        final FormattingChecks formatting =
                new FormattingChecks(this, project, Files.createDirectories(folder.resolve("layout")));
        CheckClock.step("formatting", () -> reload.expectNone("Reformat Code", () -> {
            formatting.check();
            return null;
        }));
        CheckClock.step("formatting without the server", formatting::checkWithoutServer);
        CheckClock.step("a search without the server", () ->
                new UsageChecks(this, project, Files.createDirectories(folder.resolve("uses"))).checkWithoutServer());
        CheckClock.step("a rename without the server", rename::checkWithoutServer);
    }

    /**
     * Checks completion with the server and without it.
     *
     * @param directory empty directory for the project
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkCompletion(@NotNull final Path directory) throws Exception {
        final Path folder = directory.resolve("completion");
        final Project project = this.serve(folder);
        final ServerFeatureChecks features = new ServerFeatureChecks(this, project, folder);
        features.check();
        CheckClock.step("the files of the project", () -> this.checkUntouched(folder));
        // Stops the server of the project, so nothing that needs it may follow.
        CheckClock.step("completion without the server", features::checkWithoutServer);
    }

    /**
     * Checks the ways from a use to its declaration and back, and the quick fixes.
     *
     * @param directory empty directory for the project
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkNavigation(@NotNull final Path directory) throws Exception {
        final Path folder = directory.resolve("navigation");
        final Project project = this.serve(folder);
        final ServerFeatureChecks features = new ServerFeatureChecks(this, project, folder);
        features.prepare();
        CheckClock.step("uses", new UsageChecks(this, project, features.folder())::check);
        CheckClock.step("moments", new NavigationStateChecks(this, project, features.folder())::check);
        final VirtualFile library = find(this.client(project), LIST);
        CheckClock.step("quick fixes", () -> new QuickFixChecks(this, project, features.folder()).check(library));
        CheckClock.step("the files of the project", () -> this.checkUntouched(folder));
    }

    /**
     * Checks the structure, the colours and the icons of a file, with the server and without it.
     *
     * @param directory empty directory for the project
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkView(@NotNull final Path directory) throws Exception {
        final Path folder = directory.resolve("view");
        final Project project = this.serve(folder);
        final StructureChecks structure = new StructureChecks(this);
        CheckClock.step("structure", () -> structure.check(project, folder));
        CheckClock.step("colours", () -> new ColourChecks(this).check(project, folder));
        final OverrideChecks overrides = new OverrideChecks(this);
        CheckClock.step("overrides", () -> overrides.check(project, folder));
        CheckClock.step("documentation", () -> new HoverChecks(this).check(project, folder,
                directory.resolveSibling("pictures")));
        CheckClock.step("keys", () -> this.checkKeys(project,
                Files.writeString(folder.resolve("config/typed.xini"), TYPED)));
        CheckClock.step("a renamed file", () -> this.checkRename(project, folder));
        CheckClock.step("the files of the project", () -> this.checkUntouched(folder));
        // Stops the server of the project, so nothing that needs it may follow.
        CheckClock.step("structure without the server", () -> structure.checkWithoutServer(project));
        CheckClock.step("overrides without the server", () -> overrides.checkWithoutServer(project, folder));
    }

    /**
     * Checks the library in a project with XINI and in one without, and what the editor does without the server.
     *
     * @param directory empty directory for the projects
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkLibrary(@NotNull final Path directory) throws Exception {
        this.checkColors();
        final Path plain = createProject(directory.resolve("plain"));
        final Path xini = createProject(directory.resolve("xini"));
        Files.writeString(Files.createDirectories(xini.resolve("config")).resolve("app.xini"), APP);
        final Path documented = Files.writeString(xini.resolve("config/documented.xini"), DOCUMENTED);
        final Path configuration = Files.writeString(xini.resolve("config/configuration.xini"), CONFIGURATION);
        final Path legacy = Files.writeString(xini.resolve("config/legacy.ini"), "/// Text.\na = 1\n");
        final Path shared = Files.writeString(xini.resolve("config/shared.xini"), SHARED);
        final Path reader = Files.writeString(xini.resolve("config/reader.xini"), READER);
        final Path typed = Files.writeString(xini.resolve("config/typed.xini"), TYPED);
        final Path module = Files.createDirectories(xini.resolve("sources/clock"));
        Files.writeString(xini.resolve("sources/.xini-library"), "");
        Files.writeString(module.resolve("module.xini"),
                "#xini 1.1\n#![stable(version = \"1.0\")]\n//! The module.\n");
        final Path part = Files.writeString(module.resolve("part.xini"),
                "#xini 1.1\n//! One part.\nscript {\n    /// A function.\n    pub fn f() -> int;\n}\n");
        // The project of XINI itself contains the sources of the library; they are files like any other.
        final List<Path> sources = List.of(xini.resolve("xini-model/src/main/stdlib/clock/time.xini"),
                xini.resolve("xini-library/clock/time.xini"));
        for (final Path source : sources) {
            Files.createDirectories(source.getParent());
            Files.writeString(source, CLOCK);
        }

        final Project other = open(plain);
        final Project project = open(xini);
        this.expect("a project with a XINI file lists six modules without opening one",
                await(() -> libraries(project).size() == 6), libraries(project));
        this.expect("the modules have their names", libraries(project).stream().map(LibraryIdeCheck::nameOf).toList()
                .containsAll(List.of("xini:prelude", "xini:clock", "xini:env", "xini:random", "xini:units",
                        "xini:checks")),
                libraries(project));
        for (final AbstractTreeNode<?> library : libraries(project)) {
            this.expect("the entry shows its content", read(() -> !library.getChildren().isEmpty()), nameOf(library));
        }

        final VirtualFile app = LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(xini.resolve("config/app.xini"));
        openEditor(project, app);
        final LspClient client = this.client(project);
        CheckClock.step("addresses", () -> this.checkAddresses(project, client));
        CheckClock.step("a library text", () -> this.checkList(project, client));
        CheckClock.step("comments of the library", () -> this.checkLibraryComments(project, client));
        CheckClock.step("own comments", () -> this.checkOwnComments(project, documented, legacy, part));
        CheckClock.step("comments of a configuration", () -> this.checkConfiguration(project, configuration));
        CheckClock.step("own files", () -> {
            this.checkOwnFile(project, client, app);
            for (final Path source : sources) {
                this.checkOwnFile(project, client,
                        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source));
            }
        });
        CheckClock.step("two files", () -> this.checkTwoFiles(project, shared, reader));
        CheckClock.step("spelling", () -> this.checkSpelling(project, shared));
        CheckClock.step("typing", () -> this.checkTyping(project, typed));
        CheckClock.step("selecting", () -> this.checkSelecting(project, xini));
        CheckClock.step("moving", () -> this.checkMoving(project, xini));
        CheckClock.step("a long file", () -> this.checkLongFile(project, xini));
        CheckClock.step("the files of the project", () -> this.checkUntouched(xini));
        CheckClock.step("a first file", () -> this.checkFirstFile(directory, plain, other));
    }

    /**
     * Checks that the modules appear with the first XINI file of a project, opened or not.
     *
     * @param directory directory of the projects
     * @param plain directory of the project without XINI
     * @param other that project
     * @throws Exception if the IDE cannot open a project or answer a question
     */
    private void checkFirstFile(@NotNull final Path directory, @NotNull final Path plain,
                                @NotNull final Project other) throws Exception {
        this.expect("a project without a XINI file lists no module", libraries(other).isEmpty(), libraries(other));
        final Path late = Files.writeString(plain.resolve("late.xini"), APP);
        openEditor(other, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(late));
        this.expect("the modules appear with the first XINI file that is opened",
                await(() -> libraries(other).size() == 6), libraries(other));

        final Path empty = createProject(directory.resolve("arrival"));
        final Project waiting = open(empty);
        this.expect("a project without a XINI file lists no module before one arrives", libraries(waiting).isEmpty(),
                libraries(waiting));
        final Path arrived = Files.writeString(empty.resolve("late.xini"), APP);
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(arrived);
        this.expect("the modules appear when a XINI file arrives that nobody opens",
                await(() -> libraries(waiting).size() == 6), libraries(waiting));
    }

    /**
     * Waits for colours of the language server and, if they do not come, closes the file and opens it again.
     *
     * <p>The platform now and then receives the server's colours and does not paint them, and then asks again only
     * after an edit. The check counts how often it had to open a file again, and {@link #checkReopened()} fails when
     * that happens too often. Only colours of the server are waited for like this. More patience opens the file more
     * often instead of waiting longer, because colours that were lost never come.
     *
     * @param expectation what is expected
     * @param project project of the editor
     * @param editor editor of the file
     * @param arrived whether the colours of the server, each a text, a space and a name, are those awaited
     * @return the editor that shows the file now, which is a new one after the file was opened again
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    Editor awaitServerColours(@NotNull final String expectation, @NotNull final Project project,
                              @NotNull final Editor editor, @NotNull final Predicate<List<String>> arrived)
            throws Exception {
        this.waits++;
        if (await(30, () -> arrived.test(serverColours(project, editor)))) {
            return editor;
        }
        this.reopened++;
        final VirtualFile file = read(() -> FileDocumentManager.getInstance().getFile(editor.getDocument()));
        Editor shown = editor;
        for (int attempt = 0; attempt < PATIENCE; attempt++) {
            say("no colours of the server, opening again: " + file.getName() + " " + serverColours(project, shown));
            ApplicationManager.getApplication().invokeAndWait(() ->
                    FileEditorManager.getInstance(project).closeFile(file));
            final Editor again = openEditor(project, file);
            if (await(30, () -> arrived.test(serverColours(project, again)))) {
                return again;
            }
            shown = again;
        }
        this.expect(expectation, false, serverColours(project, shown));
        return shown;
    }

    /**
     * Fails when more than one wait in ten needed its file opened again; one is allowed for fewer than ten waits.
     * Patience multiplies what is allowed, but at least one wait has to do without.
     */
    private void checkReopened() {
        final String count = this.reopened + " of " + this.waits + " waits for the server's colours";
        say("files opened again: " + count);
        this.expect("few files have to be opened again for the server's colours",
                this.reopened <= Math.max(1, Math.min(this.waits - 1, PATIENCE * Math.max(1, this.waits / 10))), count);
    }

    /**
     * Checks that the colours of XINI load beside those of the Java plugin.
     *
     * <p>Both name the same entries of a colour scheme, and the IDE reports an error when an entry is registered a
     * second time with another fallback. That error is found in the log at the end. Each class is loaded with the
     * loader of its own plugin, as the IDE does.
     */
    private void checkColors() {
        final List<String> loaded = new ArrayList<>();
        try {
            for (final String[] entry : new String[][]{
                    {"com.intellij.java", "com.intellij.ide.highlighter.JavaHighlightingColors"},
                    {"de.splatgames.aether.xini", "de.splatgames.aether.xini.intellij.XiniColors"}}) {
                final IdeaPluginDescriptor plugin = PluginManagerCore.getPlugin(PluginId.getId(entry[0]));
                if (plugin == null) {
                    loaded.add("no plugin " + entry[0]);
                    continue;
                }
                Class.forName(entry[1], true, plugin.getPluginClassLoader());
                loaded.add(entry[0]);
            }
        } catch (final ClassNotFoundException | LinkageError failure) {
            final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            loaded.add(cause.toString());
        }
        this.expect("the colours load beside those of Java",
                loaded.equals(List.of("com.intellij.java", "de.splatgames.aether.xini")), loaded);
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
                counts[0] == 42 && counts[1] > 0 && problems.isEmpty(), problems);
        for (final String unknown : List.of("xini:nothing", "xini:prelude", "xini:clock", "xini:../modules",
                "xini:CLOCK/time")) {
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

        final List<String> documentation = pages(file, use + 1);
        this.expect("int has one page of documentation", documentation.size() == 1
                && documentation.getFirst().contains("int"), documentation);
        final int folds = folds(file, editor.getDocument());
        this.expect("the text can be folded", folds > 0, folds);
        final List<String> outline = StructureChecks.outlineOf(file, editor);
        this.expect("the structure view lists the methods of a library text", outline.contains("List<T>")
                && outline.contains("len(self)"), outline);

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
     * Checks that the IDE renders the documentation comments of all library texts and follows their links.
     *
     * @param project project with XINI
     * @param client running language client
     * @throws Exception if the IDE cannot answer
     */
    private void checkLibraryComments(@NotNull final Project project, @NotNull final LspClient client)
            throws Exception {
        final VirtualFile list = find(client, LIST);
        final VirtualFile root = list.getParent().getParent().getParent();
        final List<String> problems = new ArrayList<>();
        int count = 0;
        for (final VirtualFile file : read(() -> VfsUtil.collectChildrenRecursively(root))) {
            if (file.isDirectory() || !"xini".equals(file.getExtension())) {
                continue;
            }
            final List<String> texts = rendered(project, openEditor(project, file), file);
            count += texts.size();
            // The comment of a file has the version that stands in the module.xini of its folder.
            final String module = VfsUtilCore.getRelativePath(file, root, '/').split("/")[0];
            final String version = "units".equals(module) || "checks".equals(module) ? "XINI 1.1" : "XINI 1.0";
            if (texts.isEmpty() || !texts.getFirst().contains(version)
                    || texts.stream().anyMatch(text -> text.contains("///") || text.contains("//!"))) {
                problems.add(file.getPath() + " " + texts);
            }
        }
        say("rendered " + count + " comments of the library");
        this.expect("every library text has rendered comments and its version",
                count > 200 && problems.isEmpty(), problems);

        final Editor editor = openEditor(project, list);
        final List<String> texts = rendered(project, editor, list);
        this.expect("the first comment documents the file and has the version of the prelude",
                texts.getFirst().contains("Since:") && texts.getFirst().contains("XINI 1.0"), texts.getFirst());
        this.checkToggle(project, editor, list);
        this.checkLinks(project, list);
    }

    /**
     * Checks that a link in the documentation of a library text leads to a declaration.
     *
     * @param project project with XINI
     * @param file library text with links
     * @throws Exception if the IDE cannot answer
     */
    private void checkLinks(@NotNull final Project project, @NotNull final VirtualFile file) throws Exception {
        final Pattern address = Pattern.compile("psi_element://[^\"]++");
        final List<String> seen = new ArrayList<>();
        final List<String> dead = new ArrayList<>();
        final int[] good = new int[1];
        read(() -> {
            // The IDE stops a read action for a write action and starts it again from the beginning.
            seen.clear();
            dead.clear();
            good[0] = 0;
            for (final InlineDocumentation item : items(PsiManager.getInstance(project).findFile(file))) {
                final String html = item.renderText();
                final Matcher link = address.matcher(html == null ? "" : html);
                while (link.find()) {
                    seen.add(link.group());
                    final DocumentationTarget target = follow(item.getOwnerTarget(), link.group());
                    if (target != null && target.getNavigatable() instanceof final OpenFileDescriptor place
                            && place.getOffset() > 0 && target.computeDocumentation() != null) {
                        good[0]++;
                    } else {
                        dead.add(link.group() + " " + target + " " + (target == null ? null : target.getNavigatable()
                                + " " + target.computeDocumentation()));
                    }
                }
            }
            return null;
        });
        this.expect("every link of the documentation leads to a declaration",
                good[0] > 0 && good[0] == seen.size(), good[0] + " of " + seen.size() + ", not " + dead);
    }

    /**
     * Follows a link the way the IDE does.
     *
     * @param source documentation that holds the link
     * @param url address of the link
     * @return the documentation it leads to, or {@code null} for none
     * @throws ReflectiveOperationException if the answer of the platform has another form
     */
    @Nullable
    static DocumentationTarget follow(@NotNull final DocumentationTarget source, @NotNull final String url)
            throws ReflectiveOperationException {
        for (final DocumentationLinkHandler handler : LINK_HANDLERS.getExtensionList()) {
            final LinkResolveResult result = handler.resolveLink(source, url);
            if (result != null) {
                final Method target = result.getClass().getMethod("getTarget");
                target.setAccessible(true);
                return (DocumentationTarget) target.invoke(result);
            }
        }
        return null;
    }

    /**
     * Checks the documentation comments of files in the project.
     *
     * @param project project with XINI
     * @param documented file with two comments
     * @param legacy plain INI file with three slashes
     * @param part source of the library below a marked directory
     * @throws Exception if the IDE cannot answer
     */
    private void checkOwnComments(@NotNull final Project project, @NotNull final Path documented,
                                  @NotNull final Path legacy, @NotNull final Path part) throws Exception {
        final VirtualFile own = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(documented);
        final Editor editor = openEditor(project, own);
        final List<String> texts = rendered(project, editor, own);
        this.expect("both comments of the project file are rendered", texts.size() == 2, texts);
        this.expect("the comment of the constant names its author, with a link",
                texts.getFirst().contains("<b>server</b>") && texts.getFirst().contains("Author:")
                        && texts.getFirst().contains("href=\"https://example.org/ada\"")
                        && texts.getFirst().contains("2.1"), texts);
        this.expect("the comment of the function has its parameter and no dead link",
                texts.getLast().contains("Params:") && !texts.getLast().contains("href"), texts);
        this.checkToggle(project, editor, own);

        final VirtualFile plain = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(legacy);
        final List<String> none = rendered(project, openEditor(project, plain), plain);
        this.expect("a plain INI file has no documentation comments", none.isEmpty(), none);

        final VirtualFile source = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(part);
        final List<String> library = rendered(project, openEditor(project, source), source);
        this.expect("a source of the library takes the version of its module for the file only",
                library.size() == 2 && library.getFirst().contains("XINI 1.0")
                        && !library.getLast().contains("Since:"), library);
    }

    /**
     * Checks the documentation of a file, a section and keys, in the rendered view and in the hover.
     *
     * @param project project of the file
     * @param configuration the file
     * @throws Exception if the IDE or the server cannot answer
     */
    private void checkConfiguration(@NotNull final Project project, @NotNull final Path configuration)
            throws Exception {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(configuration);
        final Editor editor = openEditor(project, file);
        final List<String> texts = rendered(project, editor, file);
        this.expect("the comments of the file, the section and both keys are rendered", texts.size() == 4, texts);
        this.expect("the comment of the file names its author, with a link",
                texts.getFirst().contains("<b>shop</b>") && texts.getFirst().contains("Author:")
                        && texts.getFirst().contains("href=\"https://example.org/ada\""), texts);
        this.expect("a comment of a key shows HTML as text and its names without a link",
                texts.get(2).contains("&lt;img") && !texts.get(2).contains("<img")
                        && !texts.get(2).contains("href") && texts.get(2).contains("2.1"), texts);
        this.expect("an address of another kind is no link", !texts.getLast().contains("href"), texts);
        this.checkToggle(project, editor, file);

        final PsiFile source = read(() -> PsiManager.getInstance(project).findFile(file));
        for (final String[] entry : new String[][]{{"[server]", "Where the shop listens."},
                {"port:", "Port of the shop"}, {"hosts", "Opens "}}) {
            final String hover = documentation(source, CONFIGURATION.indexOf(entry[0]) + 1, "XiniDocumentation");
            // The icon of the file at the foot is the only picture; a comment cannot add one.
            final String foreign = hover.replace("<div class=\"bottom\"><img src=\"data:image/svg+xml;base64,", "");
            this.expect("the hover of " + entry[0] + " has its documentation", hover.contains(entry[1])
                    && !hover.contains("href=\"javascript") && !foreign.contains("<img"), hover);
        }
    }

    /**
     * Checks that the rendered view of all comments in an editor can be switched off and on.
     *
     * @param project project of the editor
     * @param editor editor
     * @param file file of the editor
     * @throws Exception if the IDE cannot answer
     */
    private void checkToggle(@NotNull final Project project, @NotNull final Editor editor,
                             @NotNull final VirtualFile file) throws Exception {
        ApplicationManager.getApplication().invokeAndWait(() -> DocRenderManager.setDocRenderingEnabled(editor, true));
        final DocRenderPassFactory.Items items = read(() -> DocRenderPassFactory.calculateItemsToRender(editor,
                PsiManager.getInstance(project).findFile(file)));
        final List<String> states = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            DocRenderPassFactory.applyItemsToRender(editor, project, items, true);
            final Collection<? extends DocRenderItem> shown = DocRenderItemManager.getInstance().getItems(editor);
            for (final DocRenderItem item : shown == null ? List.<DocRenderItem>of() : shown) {
                final boolean before = item.getFoldRegion() != null;
                item.toggle();
                final boolean between = item.getFoldRegion() != null;
                item.toggle();
                states.add(before + " " + between + " " + (item.getFoldRegion() != null) + " "
                        + (item.getHighlighter().getGutterIconRenderer() != null));
            }
        });
        this.expect("each comment is rendered, shown as text and rendered again, with an icon beside it",
                !states.isEmpty() && states.stream().allMatch("true false true true"::equals),
                file.getName() + " " + states);
    }

    /**
     * Returns the comments of a file as the rendered view of the IDE gets them.
     *
     * @param project project of the editor
     * @param editor editor of the file
     * @param file file of the editor
     * @return the HTML of each comment
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> rendered(@NotNull final Project project, @NotNull final Editor editor,
                                         @NotNull final VirtualFile file) throws Exception {
        ApplicationManager.getApplication().invokeAndWait(() -> DocRenderManager.setDocRenderingEnabled(editor, true));
        return read(() -> {
            final List<String> texts = new ArrayList<>();
            for (final DocRenderPassFactory.Item item : DocRenderPassFactory.calculateItemsToRender(editor,
                    PsiManager.getInstance(project).findFile(file))) {
                texts.add(item.textToRender);
            }
            return texts;
        });
    }

    /**
     * Returns the documentation comments the XINI plugin finds.
     *
     * @param file file of the editor
     * @return the comments
     */
    @NotNull
    private static List<InlineDocumentation> items(@NotNull final PsiFile file) {
        final List<InlineDocumentation> items = new ArrayList<>();
        for (final InlineDocumentationProvider provider : INLINE_PROVIDERS.getExtensionList()) {
            if (provider.getClass().getSimpleName().equals("XiniInlineDocumentation")) {
                items.addAll(provider.inlineDocumentationItems(file));
            }
        }
        return items;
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
        this.expect("the file of the project has the colours of the lexer and none from the index",
                ColourChecks.onlyLexerColours(colours), colours);
        final PsiFile file = read(() -> PsiManager.getInstance(project).findFile(app));
        this.expect("the file of the project gets no reference", read(() -> file.getReferences().length) == 0, app);
        this.expect("the file of the project gets no documentation", documentation(file, 12).isEmpty(), app);
        final int folds = folds(file, read(() -> FileDocumentManager.getInstance().getDocument(app)));
        this.expect("the file of the project gets no folds", folds == 0, folds);
    }

    /**
     * Checks that a name leads to its declaration and its uses once, although its file has a tree of its own, and that
     * the server colours the file.
     *
     * @param project project of the files
     * @param shared file that declares a key
     * @param reader file that reads the key
     * @throws Exception if the IDE or the server cannot answer
     */
    private void checkTwoFiles(@NotNull final Project project, @NotNull final Path shared, @NotNull final Path reader)
            throws Exception {
        final VirtualFile declaring = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(shared);
        final VirtualFile reading = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(reader);
        final Editor opened = openEditor(project, reading);
        final int use = READER.indexOf("root.server.port");
        final int name = SHARED.indexOf("port:");
        final Editor editor = this.awaitServerColours("the server colours a file of the project", project, opened,
                (@NotNull final List<String> colours) -> colours.contains("copy XINI_KEY"));
        // The order matters. When the second file opens right after the first, the first sometimes gets no colours, and
        // the platform does not ask again before the next edit. So the second file opens only once the first has its
        // colours.
        openEditor(project, declaring);

        final PsiFile file = read(() -> PsiManager.getInstance(project).findFile(reading));
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
                .add(CommonDataKeys.EDITOR, editor).add(CommonDataKeys.PSI_FILE, file)
                .add(CommonDataKeys.VIRTUAL_FILE, reading).build();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(READER.indexOf("port }"));
            final AnAction action = ActionManager.getInstance().getAction(IdeActions.ACTION_GOTO_DECLARATION);
            // The platform asks the server only while it knows which action runs. A second target would open a list.
            ActionUtil.performAction(action,
                    AnActionEvent.createEvent(action, context, null, "", ActionUiKind.NONE, null));
        });
        this.expect("go to declaration leads to the one declaration in the other file", await(() -> {
            final boolean[] there = new boolean[1];
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final Editor selected = FileEditorManager.getInstance(project).getSelectedTextEditor();
                there[0] = selected != null && selected.getCaretModel().getOffset() == name
                        && declaring.equals(FileDocumentManager.getInstance().getFile(selected.getDocument()));
            });
            return there[0];
        }), List.of(FileEditorManager.getInstance(project).getSelectedFiles()));

        final Collection<? extends SearchTarget> targets = read(() -> {
            final Collection<? extends SearchTarget> found = FindUsagesAction.SEARCH_TARGETS.getData(
                    Utils.createAsyncDataContext(context));
            return found == null ? List.<SearchTarget>of() : found;
        });
        this.expect("find usages has one target", targets.size() == 1, targets);
        final List<String> uses = new ArrayList<>();
        for (final SearchTarget target : targets) {
            final AllSearchOptions options = new AllSearchOptions(
                    UsageOptions.createOptions(GlobalSearchScope.projectScope(project)), false);
            for (final Usage usage : ImplKt.buildQuery(project, target, options).findAll()) {
                uses.add(read(() -> usage instanceof PsiUsage part
                        ? part.getFile().getName() + " " + part.getRange().getStartOffset() : usage.toString()));
            }
        }
        this.expect("find usages lists the declaration and the use once each",
                uses.stream().sorted().toList().equals(List.of("reader.xini " + use, "shared.xini " + name)), uses);
    }

    /**
     * Returns the coloured parts of an editor that come from the language server.
     *
     * @param project project of the editor
     * @param editor editor
     * @return for each part its text, a space and the name of its colour
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    static List<String> serverColours(@NotNull final Project project, @NotNull final Editor editor)
            throws Exception {
        return read(() -> ColourChecks.texts(editor, ColourChecks.serverParts(project, editor)));
    }

    /**
     * Checks that the IDE checks the spelling of a comment, but not of a key or a value.
     *
     * @param project project of the file
     * @param shared file with a comment and a key
     * @throws Exception if the IDE cannot answer
     */
    private void checkSpelling(@NotNull final Project project, @NotNull final Path shared) throws Exception {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(shared);
        final PsiFile source = read(() -> PsiManager.getInstance(project).findFile(file));
        // The spell checker is a module of its own, which the check is not compiled against.
        final ClassLoader plugin = PluginManagerCore.getPlugin(PluginId.getId("de.splatgames.aether.xini"))
                .getPluginClassLoader();
        final Class<?> spelling = Class.forName("com.intellij.spellchecker.tokenizer.SpellcheckingStrategy", true,
                plugin);
        final Method strategyOf = spelling.getMethod("getSpellcheckingStrategy", PsiElement.class);
        final Method tokenizer = spelling.getMethod("getTokenizer", PsiElement.class);
        final Object nothing = spelling.getField("EMPTY_TOKENIZER").get(null);
        for (final String text : List.of("sentense", "port", "8080")) {
            final PsiElement element = read(() -> source.findElementAt(SHARED.indexOf(text)));
            final Object way = read(() -> tokenizer.invoke(strategyOf.invoke(null, element), element));
            this.expect("the IDE checks the spelling of the comment only, not of " + text,
                    way.equals(nothing) != text.equals("sentense"), way);
        }
    }

    /**
     * Checks that the tree after an edit is the one a new file with the same text has.
     *
     * @param project project of the file
     * @param typed file to edit
     * @throws Exception if the IDE cannot answer
     */
    private void checkTyping(@NotNull final Project project, @NotNull final Path typed) throws Exception {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(typed);
        final Document document = openEditor(project, file).getDocument();
        final PsiFile source = read(() -> PsiManager.getInstance(project).findFile(file));
        final Random random = new Random(20_261_222L);
        final List<String> wrong = new ArrayList<>();
        for (int edit = 0; edit < 200; edit++) {
            final int start = random.nextInt(document.getTextLength() + 1);
            final int end = Math.min(document.getTextLength(), start + random.nextInt(4));
            final String part = TYPING.get(random.nextInt(TYPING.size()));
            final String place = edit + " at " + start;
            ApplicationManager.getApplication().invokeAndWait(() -> {
                WriteCommandAction.runWriteCommandAction(project, () -> {
                    document.replaceString(start, end, part);
                    PsiDocumentManager.getInstance(project).commitDocument(document);
                });
                final PsiFile fresh = PsiFileFactory.getInstance(project).createFileFromText("typed.xini",
                        source.getLanguage(), document.getText());
                if (!DebugUtil.psiToString(source, true, true).equals(DebugUtil.psiToString(fresh, true, true))) {
                    wrong.add(place);
                }
            });
        }
        this.expect("the tree after each edit equals a fresh one", wrong.isEmpty(), wrong);
    }

    /**
     * Checks the steps of a growing and a shrinking selection, right after the file was opened.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkSelecting(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor editor = openText(project, directory.resolve("config/selected.xini"), MOVED);
        final String function = MOVED.substring(MOVED.indexOf("fn twice"), MOVED.indexOf("\n\n    fn one"));
        final List<String> steps = List.of("n", "n * 2", "let x = n * 2;", "let x = n * 2;\n        x",
                function.substring(function.indexOf('{')), function, "/// Doubles.\n    " + function);
        final List<String> grown = new ArrayList<>();
        final List<String> shrunk = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(MOVED.indexOf("n * 2"));
            for (int step = 0; step < steps.size(); step++) {
                press(project, editor, IdeActions.ACTION_EDITOR_SELECT_WORD_AT_CARET);
                grown.add(editor.getSelectionModel().getSelectedText());
            }
            for (int step = 1; step < steps.size(); step++) {
                press(project, editor, IdeActions.ACTION_EDITOR_UNSELECT_WORD_AT_CARET);
                shrunk.add(editor.getSelectionModel().getSelectedText());
            }
        });
        final List<String> brace = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getSelectionModel().removeSelection();
            editor.getCaretModel().moveToOffset(MOVED.indexOf("}\n\n    fn one"));
            press(project, editor, IdeActions.ACTION_EDITOR_SELECT_WORD_AT_CARET);
            brace.add(editor.getSelectionModel().getSelectedText());
            press(project, editor, IdeActions.ACTION_EDITOR_SELECT_WORD_AT_CARET);
            brace.add(editor.getSelectionModel().getSelectedText());
        });
        this.expect("the selection grows from a closing brace to the block and the function",
                brace.equals(steps.subList(4, 6)), brace);
        this.expect("the selection grows from a name to the function with its comment", grown.equals(steps), grown);
        this.expect("the selection shrinks by the same steps", shrunk.equals(steps.reversed().subList(1, steps.size())),
                shrunk);
    }

    /**
     * Checks that a function moves with its comment and back in one step, that a key stays in its section, and that
     * moving a line does not ask for sections.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkMoving(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor editor = openText(project, directory.resolve("config/moved.xini"), MOVED);
        final List<String> texts = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(MOVED.indexOf("fn twice"));
            press(project, editor, IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION);
            texts.add(editor.getDocument().getText());
            UndoManager.getInstance(project).undo(TextEditorProvider.getInstance().getTextEditor(editor));
            texts.add(editor.getDocument().getText());
            editor.getCaretModel().moveToOffset(MOVED.indexOf("fn one"));
            press(project, editor, IdeActions.ACTION_MOVE_STATEMENT_UP_ACTION);
            texts.add(editor.getDocument().getText());
            UndoManager.getInstance(project).undo(TextEditorProvider.getInstance().getTextEditor(editor));
            editor.getCaretModel().moveToOffset(MOVED.indexOf("last"));
            press(project, editor, IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION);
            texts.add(editor.getDocument().getText());
            press(project, editor, IdeActions.ACTION_MOVE_LINE_DOWN_ACTION);
            press(project, editor, IdeActions.ACTION_MOVE_LINE_DOWN_ACTION);
            texts.add(editor.getDocument().getText());
        });
        final String one = "    fn one() -> int { 1 }\n";
        final String twice = MOVED.substring(MOVED.indexOf("    /// Doubles"), MOVED.indexOf("\n" + one));
        final String swapped = MOVED.replace(twice + "\n" + one, one + "\n" + twice);
        this.expect("a function moves down with its comment", texts.get(0).equals(swapped), texts.get(0));
        this.expect("one step takes the move back", texts.get(1).equals(MOVED), texts.get(1));
        this.expect("a function moves up over another one with its comment", texts.get(2).equals(swapped),
                texts.get(2));
        this.expect("the last key of a section stays", texts.get(3).equals(MOVED), texts.get(3));
        this.expect("moving a line takes it over a header", texts.get(4).contains("x = 1\n\n[b]\nlast = 2\ny = 1\n"),
                texts.get(4));
    }

    /**
     * Measures both actions in the middle of a file with 5,000 lines.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkLongFile(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int section = 0; section < 500; section++) {
            text.append("[section").append(section).append("]\n");
            for (int key = 0; key < 9; key++) {
                text.append("key").append(key).append(" = [").append(key).append(", 2]\n");
            }
        }
        final Editor editor = openText(project, directory.resolve("config/long.xini"), text.toString());
        for (final String action : List.of(IdeActions.ACTION_EDITOR_SELECT_WORD_AT_CARET,
                IdeActions.ACTION_MOVE_STATEMENT_DOWN_ACTION, IdeActions.ACTION_MOVE_STATEMENT_UP_ACTION)) {
            final List<Long> times = new ArrayList<>();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                for (int round = 0; round < 21; round++) {
                    editor.getSelectionModel().removeSelection();
                    editor.getCaretModel().moveToOffset(
                            editor.getDocument().getText().indexOf("key4", text.length() / 2));
                    final long start = System.nanoTime();
                    press(project, editor, action);
                    times.add((System.nanoTime() - start) / 1_000);
                }
            });
            final long first = times.getFirst();
            times.sort(null);
            final long median = times.get(times.size() / 2);
            say(action + " in 5,000 lines: first " + first + " us, median " + median + " us, longest "
                    + times.getLast() + " us");
            this.expectQuick(action + " in a long file", 1_000, median);
        }
    }

    /**
     * Creates a file and opens it.
     *
     * @param project project of the file
     * @param path path of the new file
     * @param text text of the file
     * @return the editor
     * @throws IOException if the file cannot be written
     */
    @NotNull
    static Editor openText(@NotNull final Project project, @NotNull final Path path, @NotNull final String text)
            throws IOException {
        Files.writeString(path, text);
        return openEditor(project, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path));
    }

    /**
     * Runs an action as its keys do.
     *
     * @param project project of the editor
     * @param editor editor with the caret
     * @param action identifier of the action
     */
    private static void press(@NotNull final Project project, @NotNull final Editor editor,
                              @NotNull final String action) {
        ((EditorAction) ActionManager.getInstance().getAction(action))
                .actionPerformed(editor, context(project, editor));
    }

    /**
     * Returns what an action needs to know about an editor.
     *
     * @param project project of the editor
     * @param editor editor with an open file
     * @return the project, the editor and its file
     */
    @NotNull
    static DataContext context(@NotNull final Project project, @NotNull final Editor editor) {
        return SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(CommonDataKeys.EDITOR, editor)
                .add(CommonDataKeys.VIRTUAL_FILE, FileDocumentManager.getInstance().getFile(editor.getDocument()))
                .build();
    }

    /**
     * Checks that a closing bracket and Enter change their own line only, also after the server had time to answer.
     *
     * @param project project of the file
     * @param typed file to edit
     * @throws Exception if the IDE cannot answer
     */
    private void checkKeys(@NotNull final Project project, @NotNull final Path typed) throws Exception {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(typed);
        final Editor editor = openEditor(project, file);
        final Document document = editor.getDocument();
        final DataContext context = context(project, editor);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            WriteCommandAction.runWriteCommandAction(project, () -> document.setText("k   =   ${\n 1+1\n    "));
            editor.getCaretModel().moveToOffset(document.getTextLength());
            CommandProcessor.getInstance().executeCommand(project, () -> {
                TypedAction.getInstance().actionPerformed(editor, '}', context);
                EditorActionManager.getInstance().getActionHandler(IdeActions.ACTION_EDITOR_ENTER)
                        .execute(editor, editor.getCaretModel().getCurrentCaret(), context);
            }, "Keys", null);
        });
        // An edit by the server would answer an earlier request than these colours do.
        this.awaitServerColours("the server colours the text after the keys", project, editor,
                (@NotNull final List<String> colours) -> colours.stream()
                        .anyMatch((@NotNull final String colour) -> colour.startsWith("k ")));
        final String text = read(document::getText);
        this.expect("a bracket and Enter change their own line only", text.equals("k   =   ${\n 1+1\n}\n"), text);
    }

    /**
     * Checks that a file that was INI reads as XINI in its tree and its editor once its name ends in {@code .xini},
     * although its file type stays the same.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkRename(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final String text = "a = [1, 2]\n";
        final Path ini = Files.writeString(directory.resolve("config/renamed.ini"), text);
        final Path twin = Files.writeString(directory.resolve("config/twin.xini"), text);
        ApplicationManager.getApplication().invokeAndWait(() -> ApplicationManager.getApplication()
                .runWriteAction(() -> FileTypeManager.getInstance().associate(
                        FileTypeManager.getInstance().findFileTypeByName("XINI"),
                        new ExactFileNameMatcher("renamed.ini"))));
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(ini);
        final Editor editor = openEditor(project, file);
        final Editor fresh = openEditor(project, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(twin));
        final String tree = treeOf(project, fresh);
        final List<String> tokens = tokensOf(fresh);
        this.expect("a list in an INI file is one value", !treeOf(project, editor).equals(tree),
                treeOf(project, editor));
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(project,
                () -> {
                    try {
                        file.rename(this, "renamed.xini");
                    } catch (final IOException failed) {
                        throw new UncheckedIOException(failed);
                    }
                }));
        final Editor renamed = openEditor(project, file);
        this.expect("the tree of a renamed file has the language of its new name",
                await(() -> treeOf(project, renamed).equals(tree)), treeOf(project, renamed));
        this.expect("the editor of a renamed file splits the text by its new name",
                await(() -> tokensOf(renamed).equals(tokens)), tokensOf(renamed));
    }

    /**
     * Returns the tree of the file in an editor, without the name of the file.
     *
     * @param project project of the editor
     * @param editor editor
     * @return the elements below the file
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String treeOf(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        return read(() -> {
            final StringBuilder tree = new StringBuilder();
            final PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
            for (PsiElement child = file.getFirstChild(); child != null; child = child.getNextSibling()) {
                tree.append(DebugUtil.psiToString(child, true, false));
            }
            return tree.toString();
        });
    }

    /**
     * Returns the tokens of the highlighter of an editor.
     *
     * @param editor editor
     * @return the text of each token
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> tokensOf(@NotNull final Editor editor) throws Exception {
        return read(() -> {
            final List<String> tokens = new ArrayList<>();
            final CharSequence text = editor.getDocument().getImmutableCharSequence();
            for (final HighlighterIterator token = ((EditorEx) editor).getHighlighter().createIterator(0);
                    !token.atEnd(); token.advance()) {
                tokens.add(text.subSequence(token.getStart(), token.getEnd()).toString());
            }
            return tokens;
        });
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
     * Stops the language server of a project.
     *
     * <p>The platform starts it again as soon as a XINI file is opened or its editor is selected.
     *
     * @param project the project
     * @throws Exception if the IDE cannot answer
     */
    void stopServer(@NotNull final Project project) throws Exception {
        final Class<? extends LspIntegrationProvider> provider = provider();
        final LspClientManager manager = LspClientManager.getInstance(project);
        ApplicationManager.getApplication().invokeAndWait(() -> manager.stopClients(provider));
        this.expect("the language server is stopped", await(() -> manager.getClients(provider).stream()
                .noneMatch(client -> "Running".equals(client.getState().toString()))), manager.getClients(provider));
    }

    /**
     * Returns the class that brings the language server of XINI.
     *
     * @return the class, loaded by the XINI plugin
     * @throws ClassNotFoundException if the plugin has no such class
     */
    @NotNull
    static Class<? extends LspIntegrationProvider> provider() throws ClassNotFoundException {
        final PluginDescriptor plugin = PluginManagerCore.getPlugin(PluginId.getId("de.splatgames.aether.xini"));
        return Class.forName("de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider", true,
                plugin.getPluginClassLoader()).asSubclass(LspIntegrationProvider.class);
    }

    /**
     * Returns the language client of a project once it runs.
     *
     * @param project project with an open XINI file
     * @return the running client
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    LspClient client(@NotNull final Project project) throws Exception {
        final Class<? extends LspIntegrationProvider> provider = provider();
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
     * Returns all pages of documentation the IDE shows for an offset.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @return the pages of all providers
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    static List<String> pages(@NotNull final PsiFile file, final int offset) throws Exception {
        return read(() -> {
            final List<String> pages = new ArrayList<>();
            for (final DocumentationTargetProvider provider : DocumentationTargetProvider.EP_NAME.getExtensionList()) {
                for (final DocumentationTarget target : provider.documentationTargets(file, offset)) {
                    pages.add(target.getClass().getSimpleName() + " of " + provider.getClass().getSimpleName() + ": "
                            + target.computeDocumentation());
                }
            }
            return pages;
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
        return documentation(file, offset, "XiniLibraryDocumentation");
    }

    /**
     * Returns the documentation that some providers offer at an offset.
     *
     * @param file file of the editor
     * @param offset offset in the file
     * @param name beginning of the simple class names of the providers
     * @return the documentation, or an empty text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String documentation(@NotNull final PsiFile file, final int offset, @NotNull final String name)
            throws Exception {
        return read(() -> {
            final StringBuilder text = new StringBuilder();
            for (final DocumentationTargetProvider provider : DocumentationTargetProvider.EP_NAME.getExtensionList()) {
                if (provider.getClass().getSimpleName().startsWith(name)) {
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
     * Creates a project with one module, which the language client needs to serve a file. Its folder {@code excluded}
     * is not part of the module.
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
                <content url="file://$MODULE_DIR$"><excludeFolder url="file://$MODULE_DIR$/excluded" /></content>
                <orderEntry type="sourceFolder" forTests="false" />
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
     * <p>Up to IDEA 2026.2 the IDE highlighted a file as soon as its editor opened. From 2026.3 on it starts only when
     * the editor is shown, and without a window no editor ever is: the file got neither the colours of the server nor
     * its intentions, which the IDE collects while it highlights. So from 2026.3 on the check starts the highlighting
     * of the file itself, as a shown editor does.
     *
     * @param project project of the editor
     * @param file file to open
     * @return the editor
     */
    @NotNull
    static Editor openEditor(@NotNull final Project project, @NotNull final VirtualFile file) {
        final Editor[] editor = new Editor[1];
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor[0] = FileEditorManager.getInstance(project).openTextEditor(new OpenFileDescriptor(project, file),
                    true);
            if (ApplicationInfo.getInstance().getBuild().getBaselineVersion() >= HIGHLIGHTS_WHEN_SHOWN) {
                final PsiFile source = ReadAction.compute(() -> PsiManager.getInstance(project).findFile(file));
                if (source != null) {
                    DaemonCodeAnalyzer.getInstance(project).restart(source, "the check opened the file");
                }
            }
        });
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
    static <T> T read(@NotNull final Callable<T> question) throws Exception {
        return ReadAction.nonBlocking(question).executeSynchronously();
    }

    /**
     * Waits for a condition for at most 30 seconds, times the patience.
     *
     * @param condition condition to wait for
     * @return whether it held in time
     * @throws Exception if the condition fails
     */
    static boolean await(@NotNull final Callable<Boolean> condition) throws Exception {
        return await(30 * PATIENCE, condition);
    }

    /**
     * Waits for a condition.
     *
     * @param seconds longest time to wait; after a failure it can be less, see {@link CheckClock}
     * @param condition condition to wait for
     * @return whether it held in time
     * @throws Exception if the condition fails
     */
    static boolean await(final int seconds, @NotNull final Callable<Boolean> condition) throws Exception {
        return CheckClock.await(seconds, condition);
    }

    /**
     * Expects that something took less than a time, times the patience.
     *
     * @param what what was measured
     * @param limit limit in milliseconds
     * @param micros measured time in microseconds
     */
    void expectQuick(@NotNull final String what, final int limit, final long micros) {
        final long allowed = (long) limit * PATIENCE;
        this.expect(what + " takes less than " + allowed + " ms", micros < allowed * 1_000, micros + " us");
    }

    /**
     * Records one expectation and reports it when it does not hold.
     *
     * @param expectation what is expected
     * @param holds whether it holds
     * @param seen what was seen instead
     */
    void expect(@NotNull final String expectation, final boolean holds, final Object seen) {
        if (!holds) {
            this.failures++;
            CheckClock.fail();
            final String detail = String.valueOf(seen);
            say("FAILED " + expectation + ": " + detail.substring(0, Math.min(detail.length(), 2000)));
        }
    }

    /**
     * Writes one line the build shows.
     *
     * @param line text of the line
     */
    static void say(@NotNull final String line) {
        System.out.println("IDE-CHECK " + line.replace('\n', ' '));
        System.out.flush();
    }
}
