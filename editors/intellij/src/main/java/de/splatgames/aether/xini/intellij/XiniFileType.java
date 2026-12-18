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

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.util.IconLoader;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/**
 * Associates {@code *.xini} files with XINI while retaining the plain-text language.
 *
 * <p>The IntelliJ Platform requests LSP semantic tokens for plain-text and TextMate files. Implementing
 * {@code LanguageFileType} would give the file a custom language and disable that default request, so the file type
 * stays a plain {@link FileType}. A user who maps further names to this type, for example {@code *.ini}, has those
 * files served by the language server too.
 *
 * <p>The single instance is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileType
 */
public final class XiniFileType implements FileType {

    /**
     * Icon of XINI files; the IDE loads {@code xini_dark.svg} beside it for dark themes.
     */
    @NotNull
    private static final Icon ICON = IconLoader.getIcon("/icons/xini.svg", XiniFileType.class);

    /**
     * File-type instance named by the {@code fieldName} attribute in {@code plugin.xml}.
     */
    @NotNull
    public static final XiniFileType INSTANCE = new XiniFileType();

    /**
     * Prevents creation of additional immutable file-type instances.
     */
    private XiniFileType() {
    }

    /**
     * Returns the stable name that must equal the file-type registration name.
     *
     * @return {@code XINI}
     */
    @Override
    @NotNull
    public String getName() {
        return XiniIdentity.DISPLAY_NAME;
    }

    /**
     * Returns the human-readable description used by file-type settings.
     *
     * @return the description of the XINI configuration format
     */
    @Override
    @NotNull
    public String getDescription() {
        return "XINI configuration";
    }

    /**
     * Returns the extension registered for XINI files, without a leading dot.
     *
     * @return {@code xini}
     */
    @Override
    @NotNull
    public String getDefaultExtension() {
        return XiniIdentity.FILE_EXTENSION;
    }

    /**
     * Returns the XINI file icon: a teal page with a node on its corner, with a variant the IDE picks for dark themes.
     *
     * @return the file icon
     */
    @Override
    @NotNull
    public Icon getIcon() {
        return ICON;
    }

    /**
     * Reports that XINI files contain text.
     *
     * @return {@code false}
     */
    @Override
    public boolean isBinary() {
        return false;
    }
}
