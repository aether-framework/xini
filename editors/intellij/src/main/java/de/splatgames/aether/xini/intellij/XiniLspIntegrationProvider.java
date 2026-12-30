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

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.extensions.PluginAware;
import com.intellij.openapi.extensions.PluginDescriptor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Starts the project-wide XINI language client when a supported file is opened.
 *
 * <p>The callback performs only a name-based support check and creates a descriptor. Executable and jar validation
 * happens later in the descriptor's background command-line creation. The read-lock callback remains cheap, and start
 * failures are retained by the platform's Language Services status and log.
 *
 * <p>The extension framework supplies the plugin directory before file callbacks. Its volatile reference is read safely
 * by background descriptor creation; the provider does not retain the starter beyond the callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspIntegrationProvider
 */
public final class XiniLspIntegrationProvider implements LspIntegrationProvider, PluginAware {

    /**
     * Point at which the platform holds the one instance that knows the installation directory.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final ExtensionPointName<LspIntegrationProvider> EXTENSIONS =
            ExtensionPointName.create("com.intellij.platform.lsp.integrationProvider");

    /**
     * Plugin installation directory injected by the extension framework before file-open callbacks.
     */
    @Nullable
    private volatile Path pluginDirectory;

    /**
     * Creates the extension-point implementation.
     */
    public XiniLspIntegrationProvider() {
    }

    /**
     * Receives the descriptor of the plugin that owns this extension.
     *
     * @param pluginDescriptor descriptor injected by the IntelliJ extension framework
     * @throws NullPointerException if {@code pluginDescriptor} is {@code null}
     */
    @Override
    public void setPluginDescriptor(@NotNull final PluginDescriptor pluginDescriptor) {
        this.pluginDirectory = Objects.requireNonNull(pluginDescriptor, "pluginDescriptor").getPluginPath();
    }

    /**
     * Ensures that a XINI language client exists for a newly opened supported file and that the project shows the
     * XINI library.
     *
     * <p>Only a file of the project, or one that an editor of the project shows, counts. From IDEA 2026.3 on the
     * platform also reports to a project the files that another project opens; such a file neither starts a server
     * nor brings the library into this project.
     *
     * @param project project containing the opened file
     * @param file opened file
     * @param clientStarter callback valid only for the duration of this method
     * @throws NullPointerException if {@code project}, {@code file} or {@code clientStarter} is {@code null}
     */
    @Override
    public void fileOpened(@NotNull final Project project, @NotNull final VirtualFile file,
                           @NotNull final LspIntegrationProvider.LspClientStarter clientStarter) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(clientStarter, "clientStarter");
        if (XiniClientDescriptor.supports(file) && XiniClientDescriptor.isReal(project, file)
                && (XiniServerFiles.of(project).isPart(file)
                || FileEditorManager.getInstance(project).isFileOpen(file))) {
            XiniReloadedFiles.watch(project);
            clientStarter.ensureClientStarted(new XiniClientDescriptor(project, this.pluginDirectory));
            XiniLibraryPresence.of(project).show();
        }
    }

    /**
     * Starts the language server of a project that shows no XINI file. The platform does nothing when one runs or when
     * the project is not trusted.
     *
     * @param project the project
     * @since 0.2.0
     */
    static void start(@NotNull final Project project) {
        final XiniLspIntegrationProvider provider =
                EXTENSIONS.findExtension(XiniLspIntegrationProvider.class);
        if (provider != null) {
            LspClientManager.getInstance(project).ensureClientStarted(XiniLspIntegrationProvider.class,
                    new XiniClientDescriptor(project, provider.pluginDirectory));
        }
    }
}
