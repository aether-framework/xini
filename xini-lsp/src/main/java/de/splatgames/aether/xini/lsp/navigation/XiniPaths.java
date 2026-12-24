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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * The paths of the functions and checks of a file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniPaths {

    /**
     * Prevents instances.
     */
    private XiniPaths() {
        throw new AssertionError("no instances");
    }

    /**
     * Maps the start of every section header that is read to its path.
     *
     * @param entries the entries of the file
     * @return the paths by the start of the header
     */
    @NotNull
    static Map<Integer, XiniPath> headers(@NotNull final FileEntries entries) {
        final Map<Integer, XiniPath> headers = new HashMap<>();
        for (final SectionDeclaration section : entries.sections()) {
            headers.put(section.span().start(), section.path());
        }
        return headers;
    }

    /**
     * Returns the path of a function or a check.
     *
     * @param item the node of the function or check
     * @param name its name as written, or {@code null}
     * @param headers the section paths by the start of their header
     * @return the path, or {@code null} when the section or the name gives none
     */
    @Nullable
    static XiniPath item(@NotNull final SyntaxNode item, @Nullable final String name,
                         @NotNull final Map<Integer, XiniPath> headers) {
        final XiniPath section = ScriptSites.sectionOf(item, headers);
        return section == null || name == null || name.isEmpty() || section.length() == XiniPath.MAX_LENGTH ? null
                : section.child(ScriptIdentifiers.normalize(name));
    }
}
