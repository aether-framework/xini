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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.core.CoreApplicationEnvironment;
import com.intellij.core.CoreProjectEnvironment;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import de.splatgames.aether.xini.intellij.XiniFileType;
import org.jetbrains.annotations.NotNull;

/**
 * A project of the platform without an IDE: enough of it to build the trees of files.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class PlatformProject implements AutoCloseable {

    /**
     * Owner of everything the platform creates.
     */
    @NotNull
    private final Disposable owner = Disposer.newDisposable("XINI test");

    /**
     * The project.
     */
    @NotNull
    private final Project project;

    /**
     * Starts the platform with XINI as its only language.
     */
    public PlatformProject() {
        final CoreApplicationEnvironment application = new CoreApplicationEnvironment(this.owner);
        application.registerFileType(XiniFileType.INSTANCE, "xini");
        application.registerParserDefinition(new XiniParserDefinition());
        this.project = new CoreProjectEnvironment(this.owner, application).getProject();
    }

    /**
     * Returns the project.
     *
     * @return the project
     */
    @NotNull
    public Project project() {
        return this.project;
    }

    /**
     * Creates a file.
     *
     * @param name name of the file
     * @param text text of the file
     * @return the file, parsed when its tree is first asked for
     */
    @NotNull
    public PsiFile file(@NotNull final String name, @NotNull final String text) {
        return PsiFileFactory.getInstance(this.project).createFileFromText(name, XiniPsiLanguage.INSTANCE, text);
    }

    /**
     * Stops the platform.
     */
    @Override
    public void close() {
        ApplicationManager.getApplication().invokeAndWait(() -> Disposer.dispose(this.owner));
    }
}
