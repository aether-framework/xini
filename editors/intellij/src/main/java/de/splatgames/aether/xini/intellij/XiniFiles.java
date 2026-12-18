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

import org.jetbrains.annotations.Nullable;

/**
 * Decides which files start the XINI language server.
 *
 * <p>The plugin claims {@code .xini} files only. Other INI dialects use {@code .ini} for files that XINI should not
 * serve, so an {@code .ini} file is served only when the user has mapped its name to the XINI file type under
 * <em>Settings | Editor | File Types</em>. The decision is pure and thread-safe; the caller supplies the association,
 * read by file name so that no file content is loaded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniClientDescriptor
 */
final class XiniFiles {

    /**
     * Prevents construction of the stateless decision function.
     */
    private XiniFiles() {
    }

    /**
     * Tests whether a file with an extension and an association is served by the XINI language server.
     *
     * @param extension file extension without the leading dot, or {@code null} when the name has none
     * @param associated whether the user mapped the file name to the XINI file type
     * @return {@code true} when the extension is {@code xini}, compared with ASCII case folding only, or when the
     *         file is associated with the XINI file type
     */
    static boolean supports(@Nullable final String extension, final boolean associated) {
        return associated || extension != null && extension.length() == XiniIdentity.FILE_EXTENSION.length()
                && extension.regionMatches(true, 0, XiniIdentity.FILE_EXTENSION, 0, extension.length())
                && extension.chars().allMatch(character -> character < 0x80);
    }
}
