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

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Names of sections.
 *
 * <p>A section that no header names, because only a deeper one is written, is offered too. A section that a file
 * declares and one that an included file declares stand in one list, sorted by name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SectionItems {

    /**
     * Prevents construction of the source.
     */
    private SectionItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the sections below the part of the path that stands before the caret.
     *
     * @param at the caret
     * @param caret the part of a section's path
     * @return the items by name, those of sections that the file of the caret already writes behind all others, because
     *         writing one again reopens it; only the next part of each path when more of a path follows the caret
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@NotNull final LoadedCaret at,
                                                    @NotNull final CaretContext.SectionName caret) {
        final int depth = caret.parent().length() + (isFollowed(at, caret) ? 1 : XiniPath.MAX_LENGTH);
        final Map<String, String> names = new TreeMap<>(ItemData.BY_NAME);
        final Set<String> written = new HashSet<>();
        for (final SectionDeclaration section : at.own(XiniModelQueries.FILE_ENTRIES).sections()) {
            if (caret.header() < section.span().start() || caret.header() >= section.span().end()) {
                add(section.path(), caret.parent(), depth, "", names);
                if (section.path().length() > caret.parent().length() && section.path().startsWith(caret.parent())) {
                    written.add(section.path().relativeTo(caret.parent()).toString());
                }
            }
        }
        final IncludedFiles included = IncludedFiles.of(at);
        for (final FileEntries file : included.files()) {
            at.context().cancellation().checkCancelled();
            final String place = ItemTexts.in(file.file().resource()).strip();
            for (final SectionDeclaration section : file.sections()) {
                if (!included.isSealed(section.path())) {
                    add(section.path(), caret.parent(), depth, place, names);
                }
            }
        }
        final List<CompletionItem> items = new ArrayList<>(names.size());
        final List<CompletionItem> again = new ArrayList<>();
        for (final Map.Entry<String, String> name : names.entrySet()) {
            final CompletionItem item = CompletionItem.of(name.getKey(), CompletionKind.MODULE);
            (written.contains(name.getKey()) ? again : items)
                    .add(name.getValue().isEmpty() ? item : item.withDetail(name.getValue()));
        }
        items.addAll(again);
        return List.copyOf(items);
    }

    /**
     * Adds a section and the sections above it that lie below a path.
     *
     * @param section the path of the section
     * @param parent the path that the sections lie below
     * @param depth the greatest length of a path to add
     * @param place the file that declares the section, empty for the file of the caret
     * @param names receives the relative paths with their files; a path that is there keeps a file that it has
     */
    private static void add(@NotNull final XiniPath section, @NotNull final XiniPath parent, final int depth,
                            @NotNull final String place, @NotNull final Map<String, String> names) {
        if (section.length() <= parent.length() || !section.startsWith(parent)) {
            return;
        }
        for (XiniPath path = section; path.length() > parent.length(); path = path.parent()) {
            if (path.length() <= depth) {
                names.putIfAbsent(path.relativeTo(parent).toString(), path.length() == section.length() ? place : "");
            }
        }
    }

    /**
     * Reports whether a dot follows the part of the path at the caret.
     *
     * @param at the caret
     * @param caret the part of the path
     * @return whether more of the path is written
     */
    private static boolean isFollowed(@NotNull final LoadedCaret at, @NotNull final CaretContext.SectionName caret) {
        final String text = at.document().text();
        int next = caret.word().end();
        while (next < text.length() && (text.charAt(next) == ' ' || text.charAt(next) == '\t')) {
            next++;
        }
        return next < text.length() && text.charAt(next) == '.';
    }
}
