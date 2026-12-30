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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What one file holds beside the names that a load finds in it: its branches, and the keys that it gives a value more
 * than once.
 *
 * @param resource the file
 * @param file the file as the editor knows it
 * @param text its text as written
 * @param items its branches
 * @param groups the branches of each condition, in the order of the text
 * @param lines the lines of the keys that have several, active or not
 * @param includes the places of the include lines that are not active
 * @param known the names whose meaning the load as written knows, as packed ranges
 * @author Erik Pförtner
 * @since 0.2.0
 */
record FileView(@NotNull ResourceId resource, @NotNull FileId file, @NotNull String text, @NotNull ActiveItems items,
                @NotNull Map<Integer, List<ConditionResult>> groups, @NotNull @Unmodifiable List<Line> lines,
                @NotNull @Unmodifiable List<Integer> includes, @NotNull Set<Long> known) {

    /**
     * Looks at a file.
     *
     * @param load a load that reads the file as it is written
     * @param document the file
     * @param written whether every file of the load is read as it is written, so that what it knows holds without a
     *                choice of branches
     * @return the view, or {@code null} when the editor cannot place the file
     */
    @Nullable
    static FileView of(@NotNull final NavigationLoad load, @NotNull final XiniDocument document,
                       final boolean written) {
        final XiniEditorLoad model = load.load();
        final ResourceId resource = document.unit().resource();
        final FileRange start = resource == null ? null : model.locate(Span.empty(document.unit().id(), 0));
        if (start == null) {
            return null;
        }
        final FileKey key = new FileKey(model.key(), resource);
        final ActiveItems items = model.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
        final Map<Integer, List<ConditionResult>> groups = new TreeMap<>();
        for (final ConditionResult condition : items.conditions()) {
            groups.computeIfAbsent(condition.group(), _ -> new ArrayList<>()).add(condition);
        }
        groups.values().forEach(members ->
                members.sort(Comparator.comparingInt(member -> member.directive().start())));
        final List<Integer> includes = new ArrayList<>();
        if (!items.inactiveRanges().isEmpty()) {
            for (final SyntaxNode node : document.syntax().root().descendants()) {
                if (node.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind()) && !items.isActive(node.range().start())) {
                    includes.add(node.range().start());
                }
            }
        }
        final List<Line> lines = repeated(model.evaluator().get(XiniModelQueries.FILE_ENTRIES, key));
        // what another file hides can leave a name here without a meaning, so the names of every file are noted
        final Set<Long> known = written ? NameScan.known(load.index(resource)) : Set.of();
        return new FileView(resource, start.file(), document.text(), items, groups, lines, List.copyOf(includes),
                known);
    }

    /**
     * Collects the lines of the keys that have several.
     *
     * @param entries the entries of the file
     * @return the lines
     */
    @NotNull
    @Unmodifiable
    private static List<Line> repeated(@NotNull final FileEntries entries) {
        final Map<XiniPath, List<Line>> all = new HashMap<>();
        for (final List<Declaration> declarations : List.of(SiteIndex.lines(entries), entries.inactive())) {
            for (final Declaration declaration : declarations) {
                all.computeIfAbsent(declaration.path(), _ -> new ArrayList<>())
                        .add(new Line(declaration.path(), declaration.span().range()));
            }
        }
        return all.values().stream().filter(lines -> lines.size() > 1).flatMap(List::stream).toList();
    }

    /**
     * Finds the line of a repeated key.
     *
     * @param offset an offset
     * @return the line around it, or {@code null} when none is
     */
    @Nullable
    Line lineAt(final int offset) {
        for (final Line line : this.lines) {
            if (line.range().start() <= offset && offset < line.range().end()) {
                return line;
            }
        }
        return null;
    }

    /**
     * Reports whether a load as written may pass over what stands at an offset.
     *
     * @param offset the offset
     * @return whether it stands in a branch that is not active, or in a line of a key that has several
     */
    boolean isPassedOver(final int offset) {
        return !this.items.isActive(offset) || this.lineAt(offset) != null;
    }

    /**
     * Reports whether the load as written knows what a name means.
     *
     * @param name the place of the name
     * @return whether it does
     */
    boolean knows(@NotNull final TextRange name) {
        return this.known.contains(name.packed());
    }

    /**
     * Reports whether a load as written may pass over anything in the file.
     *
     * @return whether it has a branch that is not active or a key with several lines
     */
    boolean hidesSomething() {
        return !this.lines.isEmpty() || !this.items.inactiveRanges().isEmpty();
    }

    /**
     * One line of a key.
     *
     * @param path the key
     * @param range the whole line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Line(@NotNull XiniPath path, @NotNull TextRange range) {
    }
}
