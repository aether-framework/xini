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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the files that a document includes declare, directly or through each other.
 *
 * @param files the entries of the files, the one whose values win first
 * @param sealed the paths of the sections that a file declares as {@code final}
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record IncludedFiles(@NotNull @Unmodifiable List<FileEntries> files,
                     @NotNull @Unmodifiable Set<XiniPath> sealed) {

    /**
     * Copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    IncludedFiles {
        files = List.copyOf(Objects.requireNonNull(files, "files"));
        sealed = Set.copyOf(Objects.requireNonNull(sealed, "sealed"));
    }

    /**
     * Reads the files that the document of a caret includes.
     *
     * @param at the caret
     * @return the files
     */
    @NotNull
    static IncludedFiles of(@NotNull final LoadedCaret at) {
        final List<FileEntries> files = new ArrayList<>();
        final Set<XiniPath> sealed = new HashSet<>();
        for (final ResourceId file : at.load().graph().visibleFrom(at.file().resource()).reversed()) {
            at.context().cancellation().checkCancelled();
            if (!file.equals(at.file().resource())) {
                final FileEntries entries = at.of(XiniModelQueries.FILE_ENTRIES, file);
                files.add(entries);
                for (final SectionDeclaration section : entries.sections()) {
                    if (section.modifiers().contains(XiniModifier.FINAL)) {
                        sealed.add(section.path());
                    }
                }
            }
        }
        return new IncludedFiles(files, sealed);
    }

    /**
     * Reports whether a {@code final} section holds a path, so that the document cannot set anything there.
     *
     * @param path the path of a key or section
     * @return whether the path is the one of such a section or lies below it
     */
    boolean isSealed(@NotNull final XiniPath path) {
        if (this.sealed.isEmpty()) {
            return false;
        }
        for (XiniPath part = path; !part.isRoot(); part = part.parent()) {
            if (this.sealed.contains(part)) {
                return true;
            }
        }
        return false;
    }
}
