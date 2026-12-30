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

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.util.io.OSAgnosticPathUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.eel.EelDescriptor;
import com.intellij.platform.eel.provider.EelProviderUtil;
import com.intellij.platform.eel.provider.LocalEelDescriptor;
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor;
import com.intellij.platform.lsp.api.customization.LspCustomization;
import com.intellij.util.EnvironmentUtil;
import com.intellij.util.io.URLUtil;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Describes the project-wide XINI language client and its server process.
 *
 * <p>A file is served when its extension is {@code xini} or when the user mapped its name to the XINI file type. The
 * association is looked up by file name: {@code VirtualFile.getFileType()} may read file content to detect a type,
 * which the platform's support query must not do. The default descriptor supplies standard-I/O communication, the
 * language identifier {@code xini} and the platform's normal feature
 * handling; the one customization colours the server's {@code unit} token type like an enum constant.
 *
 * <p>Instances carry the immutable project roots held by the platform descriptor, the extension-provided plugin
 * directory and one customization. They are safe for the platform's concurrent client queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniLspIntegrationProvider
 * @see ProjectWideLspClientDescriptor
 */
final class XiniClientDescriptor extends ProjectWideLspClientDescriptor {

    /**
     * Beginning of the address of a text that is no file on the disk.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String VIEW = "untitled:view/";

    /**
     * Numbers that views have been given. An identity hash is not unique, so two open views could share an address.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final AtomicLong VIEWS = new AtomicLong();

    /**
     * The number of one view, kept with it so that its address stays the same.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Key<Long> VIEW_NUMBER = Key.create("xini.viewNumber");

    /**
     * Directory holding the installed plugin, provided by the extension framework when available.
     */
    @Nullable
    private final Path pluginDirectory;

    /**
     * Customization returned on every call, so the platform sees one semantic-token support per client.
     */
    @NotNull
    private final XiniLspCustomization customization = new XiniLspCustomization();

    /**
     * Creates a project-wide descriptor presented under the XINI display name.
     *
     * @param project project whose base directories become the language-server roots
     * @param pluginDirectory directory holding the installed plugin, or {@code null} when it is unavailable
     * @throws NullPointerException if {@code project} is {@code null}
     */
    XiniClientDescriptor(@NotNull final Project project, @Nullable final Path pluginDirectory) {
        super(Objects.requireNonNull(project, "project"), XiniIdentity.DISPLAY_NAME);
        this.pluginDirectory = pluginDirectory;
    }

    /**
     * Tests whether the XINI language server handles a file, by its extension and its name-based file-type mapping.
     *
     * <p>A text of the XINI library is never served: it belongs to no project, and {@link XiniLibraryIndex}
     * already holds
     * what the server has to say about it.
     *
     * @param file file considered by the LSP client manager or opened in the editor
     * @return {@code true} when the extension is {@code xini} in any ASCII case, or when the file name is mapped to the
     *         XINI file type
     * @throws NullPointerException if {@code file} is {@code null}
     */
    static boolean supports(@NotNull final VirtualFile file) {
        Objects.requireNonNull(file, "file");
        if (XiniLibrary.address(file) != null) {
            return false;
        }
        final boolean associated = FileTypeRegistry.getInstance().getFileTypeByFileName(file.getNameSequence())
                == XiniFileType.INSTANCE;
        return XiniFiles.supports(file.getExtension(), associated);
    }

    /**
     * Tests whether a file is one on the disk that the project does not exclude.
     *
     * <p>Until version 2026.2 the platform tests this itself. Later it also asks about texts that only have a view,
     * such as an old revision, and about files in archives, whose addresses would name no file.
     *
     * @param project project that shows the file
     * @param file the file
     * @return {@code true} when the server can know it by its address
     * @since 0.2.0
     */
    static boolean isReal(@NotNull final Project project, @NotNull final VirtualFile file) {
        return file.isInLocalFileSystem() && !ProjectFileIndex.getInstance(project).isExcluded(file);
    }

    /**
     * Tests whether the XINI language server handles a file.
     *
     * <p>The platform remembers the path of a file that is refused, and an old revision has the path of the file
     * itself. So such a view is served too, under the address that {@link #getFileUri} gives it, or the file would get
     * no help from the server any more.
     *
     * @param file file considered by the LSP client manager
     * @return {@code true} when the file has the {@code xini} extension or a name mapped to the XINI file type, and
     *         when it is on the disk or has the full path of a file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    public boolean isSupportedFile(@NotNull final VirtualFile file) {
        return supports(file) && (isReal(this.getProject(), file) || isView(file));
    }

    /**
     * Returns the address under which the server knows a file.
     *
     * @param file the file
     * @return the address of the file on the disk, or one of its own for a view with the path of such a file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    @NotNull
    public String getFileUri(@NotNull final VirtualFile file) {
        return isView(file) ? VIEW + viewNumber(file) + "/" + URLUtil.encodePath(file.getName())
                : super.getFileUri(file);
    }

    /**
     * Returns the number of a view, which is given to it at its first use.
     *
     * @param file the view
     * @return a number that no other view of this run of the IDE has
     * @since 0.2.0
     */
    private static long viewNumber(@NotNull final VirtualFile file) {
        final Long known = file.getUserData(VIEW_NUMBER);
        return known != null ? known : file.putUserDataIfAbsent(VIEW_NUMBER, VIEWS.incrementAndGet());
    }

    /**
     * Reports whether a file only shows a text under the path of another file, such as an old revision.
     *
     * <p>The path alone decides. The platform asks on the dispatch thread, where the disk is not read, and it remembers
     * the path of a file that is refused for good, so a file that the IDE does not know yet would get no help later.
     *
     * @param file the file
     * @return {@code true} for a text with the full path of a file; a text without a file has only its name as a path,
     *         and a file in an archive has the path of the archive
     * @since 0.2.0
     */
    private static boolean isView(@NotNull final VirtualFile file) {
        final String path = file.getPath();
        return !file.isInLocalFileSystem() && !path.contains(URLUtil.JAR_SEPARATOR)
                && OSAgnosticPathUtil.isAbsolute(path) && !path.equals("/" + file.getName());
    }

    /**
     * Finds the file a location of the server points to, in the project's environment or in the XINI library.
     *
     * <p>A declaration of the library has an address with the scheme {@code xini}, which opens as a read-only file. An
     * address the library has no text for gives no file, and the IDE then offers no target.
     *
     * @param fileUri address sent by the language server
     * @return the file, or {@code null} when there is none
     * @throws NullPointerException if {@code fileUri} is {@code null}
     */
    @Override
    @Nullable
    public VirtualFile findFileByUri(@NotNull final String fileUri) {
        return fileUri.startsWith(VIEW) ? null : find(fileUri, super::findFileByUri);
    }

    /**
     * Finds the file of an address: a library address by the texts of the plugin, every other address by the platform.
     *
     * @param fileUri address of the file
     * @param platform finds the file of an address that is no library address
     * @return the file, or {@code null} when there is none
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    static VirtualFile find(@NotNull final String fileUri,
                            @NotNull final Function<String, VirtualFile> platform) {
        Objects.requireNonNull(fileUri, "fileUri");
        Objects.requireNonNull(platform, "platform");
        return XiniLibrary.isLibrary(fileUri) ? XiniLibrary.file(fileUri) : platform.apply(fileUri);
    }

    /**
     * Returns the customization that adds the {@code unit} token type and colours it like an enum constant.
     *
     * @return the same {@code XiniLspCustomization} on every call
     */
    @Override
    @NotNull
    public LspCustomization getLspCustomization() {
        return this.customization;
    }

    /**
     * Names the interface the platform reaches the server through, which adds the request for overridden keys.
     *
     * @return the interface with the requests of the protocol and the one of XINI
     */
    @Override
    @NotNull
    public Class<XiniOverridesServer> getLsp4jServerClass() {
        return XiniOverridesServer.class;
    }

    /**
     * Asks the server for marks in its messages, by which a name or a value may hold a backquote.
     *
     * <p>The marks are invisible characters. {@link XiniOverridesServer.Problems} takes them out of every text that the
     * IDE shows.
     *
     * @return the initialization options of the server
     */
    @Override
    @NotNull
    public Object createInitializationOptions() {
        return Map.of("markInnerBackquotes", true);
    }

    /**
     * Returns the language identifier {@code xini} for every served file, including associated {@code .ini} files.
     *
     * @param file file served by the client
     * @return {@code xini}
     */
    @Override
    @NotNull
    public String getLanguageId(@NotNull final VirtualFile file) {
        return XiniIdentity.LANGUAGE_ID;
    }

    /**
     * Creates the Java command that launches the bundled or explicitly configured server over standard I/O.
     *
     * <p>The platform starts the server in the project's environment. For a local project the IDE runtime supplies
     * Java unless {@code XINI_JAVA_HOME} is non-blank, and the bundled jar {@code server/xini-lsp-all.jar} is used
     * unless {@code XINI_SERVER_JAR} is non-blank; both variables are read from the IDE's environment. For a project
     * in a dev container, a WSL distribution or on an SSH host, every path of the command is a path inside that
     * environment: see {@link XiniServerLocation#remoteCommand(XiniTargetEnvironment, Path)}. The working directory
     * of a non-local command is the project's base directory, which also tells the platform's process launcher which
     * environment runs it. Invalid overrides and missing executables fail visibly and never fall back.
     *
     * @return a command line containing Java, {@code -jar}, the server jar and {@code --stdio}
     * @throws ExecutionException if the selected Java executable or language-server jar is missing or invalid, or the
     *                            project's environment cannot be queried
     */
    @Override
    @NotNull
    public GeneralCommandLine createCommandLine() throws ExecutionException {
        final EelDescriptor environment = EelProviderUtil.getEelDescriptor(this.getProject());
        if (environment instanceof LocalEelDescriptor) {
            return this.createLocalCommandLine();
        }
        return this.createRemoteCommandLine(environment);
    }

    /**
     * Creates the command for a project on the machine that runs the IDE.
     *
     * @return a command line of host paths
     * @throws ExecutionException if the selected Java executable or language-server jar is missing or invalid
     */
    @NotNull
    private GeneralCommandLine createLocalCommandLine() throws ExecutionException {
        final String configuredHome = EnvironmentUtil.getValue(XiniIdentity.JAVA_HOME_VARIABLE);
        final String configuredJar = EnvironmentUtil.getValue(XiniIdentity.SERVER_JAR_VARIABLE);
        final String runtimeHome = System.getProperty("java.home");
        final Path pluginDirectory = this.pluginDirectory;
        final boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        try {
            final Path java = XiniServerLocation.javaExecutable(configuredHome, runtimeHome, windows);
            final Path jar = XiniServerLocation.serverJar(configuredJar, pluginDirectory);
            return new GeneralCommandLine(XiniServerLocation.command(java, jar));
        } catch (final XiniServerLocation.OldJavaException exception) {
            throw this.oldJava(exception);
        } catch (final FileNotFoundException exception) {
            throw new ExecutionException(exception.getMessage());
        }
    }

    /**
     * Creates the command for a project whose environment is not the machine that runs the IDE.
     *
     * @param environment descriptor of the project's environment
     * @return a command line of paths inside that environment, working in the project's base directory
     * @throws ExecutionException if Java or the jar cannot be found in the environment, an override there is invalid,
     *                            or the environment cannot be queried or written
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    private GeneralCommandLine createRemoteCommandLine(@NotNull final EelDescriptor environment)
            throws ExecutionException {
        Objects.requireNonNull(environment, "environment");
        try {
            final List<String> command = XiniServerLocation.remoteCommand(new XiniEelEnvironment(environment),
                    this.pluginDirectory);
            final GeneralCommandLine commandLine = new GeneralCommandLine(command);
            final String basePath = this.getProject().getBasePath();
            if (basePath != null) {
                commandLine.withWorkingDirectory(Path.of(basePath));
            }
            return commandLine;
        } catch (final XiniServerLocation.OldJavaException exception) {
            throw this.oldJava(exception);
        } catch (final FileNotFoundException exception) {
            throw new ExecutionException(exception.getMessage());
        } catch (final IOException exception) {
            throw new ExecutionException("The XINI language server cannot be prepared in the project environment "
                    + environment.getName() + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Tells the user that the Java runtime is too old, which the server would only report by dying. The balloon is
     * shown once for each project and runtime; every attempt to start the server fails with the same message.
     *
     * @param exception says which runtime and what to do
     * @return the failure that ends the start of the server
     * @since 0.2.0
     */
    @NotNull
    private ExecutionException oldJava(@NotNull final XiniServerLocation.OldJavaException exception) {
        if (XiniServerLocation.firstRefusal(this.getProject().getLocationHash(), exception.getMessage())) {
            NotificationGroupManager.getInstance().getNotificationGroup("XINI")
                    .createNotification(StringUtil.escapeXmlEntities(exception.getMessage()), NotificationType.ERROR)
                    .notify(this.getProject());
        }
        return new ExecutionException(exception.getMessage());
    }
}
