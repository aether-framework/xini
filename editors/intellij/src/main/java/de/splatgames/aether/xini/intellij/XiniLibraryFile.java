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

import com.intellij.testFramework.LightVirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shows one text of the XINI library as a read-only file that exists in memory only.
 *
 * <p>Each address has one file for as long as the plugin is loaded, so that a second navigation returns to the open
 * editor tab. The number of files is bounded by the number of library texts in the plugin. The language server is never
 * told about these files; see {@link XiniClientDescriptor#supports(com.intellij.openapi.vfs.VirtualFile)}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryTexts
 */
final class XiniLibraryFile extends LightVirtualFile {

    /**
     * Files by address. Only addresses with a text are stored.
     */
    @NotNull
    private static final Map<String, XiniLibraryFile> FILES = new ConcurrentHashMap<>();

    /**
     * Address of the text, such as {@code xini:clock}.
     */
    @NotNull
    private final String address;

    /**
     * Creates the read-only file of one library text.
     *
     * @param address address of the text
     * @param text complete text with line feeds as line ends
     */
    private XiniLibraryFile(@NotNull final String address, @NotNull final String text) {
        super(address.substring(Math.max(address.lastIndexOf('/'), address.indexOf(':')) + 1) + "."
                + XiniIdentity.FILE_EXTENSION, XiniFileType.INSTANCE, text);
        this.address = address;
        this.setWritable(false);
    }

    /**
     * Returns the file of one library address.
     *
     * @param uri address sent by the language server
     * @return the same read-only file on every call, or {@code null} when the plugin has no text for the address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    static XiniLibraryFile find(@NotNull final String uri) {
        return FILES.computeIfAbsent(Objects.requireNonNull(uri, "uri"), (@NotNull final String address) -> {
            final String text = XiniLibraryTexts.find(address);
            return text == null ? null : new XiniLibraryFile(address, text);
        });
    }

    /**
     * Returns the address of the text, which the IDE shows where it would show the path of a file on disk.
     *
     * @return the library address
     */
    @Override
    @NotNull
    public String getPresentableUrl() {
        return this.address;
    }
}
