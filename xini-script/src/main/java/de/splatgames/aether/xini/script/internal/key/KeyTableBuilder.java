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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds the key table of one load.
 *
 * <p>The model hands the protective modifiers of sections and other definitions down to keys. Functions are not part of
 * the model's entries, so the builder does the same for them: a function is secret or deprecated when its own line, a
 * section around it in any file, or another public function of the same path says so. For a {@code local} key or
 * function only its own line and the sections of its own file count, because it is unrelated to the public definitions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyTableBuilder {

    /**
     * Active query context.
     */
    @NotNull private final QueryContext context;
    /**
     * Files in rank order.
     */
    @NotNull private final List<ResourceId> resources = new ArrayList<>();
    /**
     * Ranks by file.
     */
    @NotNull private final Map<ResourceId, Integer> ranks = new HashMap<>();
    /**
     * Entries by rank.
     */
    @NotNull private final List<FileEntries> entries = new ArrayList<>();
    /**
     * Functions and checks by rank.
     */
    @NotNull private final List<SectionItems> items = new ArrayList<>();
    /**
     * Modifiers of the written headers.
     */
    @NotNull private final Scope headers = new Scope();
    /**
     * Protective modifiers of the public functions by path.
     */
    @NotNull private final Map<XiniPath, Marks> functions = new HashMap<>();

    /**
     * Stores the context.
     *
     * @param context active query context
     */
    private KeyTableBuilder(@NotNull final QueryContext context) {
        this.context = context;
    }

    /**
     * Builds the table.
     *
     * @param context active query context
     * @param key load key
     * @return the table
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static KeyTable build(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        return new KeyTableBuilder(context).build(Objects.requireNonNull(key, "key"));
    }

    /**
     * Reads every file and merges the results.
     *
     * @param key load key
     * @return the table
     */
    @NotNull
    private KeyTable build(@NotNull final LoadKey key) {
        final XiniSourceGraph graph = this.context.get(XiniModelQueries.SOURCE_GRAPH, key);
        for (final XiniDocument document : graph.documents()) {
            if (document.image() == null) {
                continue;
            }
            final FileKey file = new FileKey(key, document.image().resource());
            this.resources.add(file.resource());
            this.entries.add(this.context.get(XiniModelQueries.FILE_ENTRIES, file));
            this.items.add(this.context.get(KeyQueries.SECTION_ITEMS, file));
        }
        this.collectModifiers();
        final List<KeyTable.FileKeys> files = new ArrayList<>(this.resources.size());
        for (int rank = 0; rank < this.resources.size(); rank++) {
            this.ranks.put(this.resources.get(rank), rank);
        }
        for (int rank = 0; rank < this.resources.size(); rank++) {
            files.add(this.file(graph, rank));
        }
        return KeyTable.of(files, !graph.isComplete(), this.modules(key));
    }

    /**
     * Finds the modules of several files, whose keys a path through the module reads from any of them.
     *
     * @param key load key
     * @return files of each such module by the file that stands for it
     * @since 0.2.0
     */
    @NotNull
    private Map<ResourceId, List<ResourceId>> modules(@NotNull final LoadKey key) {
        final ModuleTable table = this.context.get(XiniModelQueries.MODULE_TABLE, key);
        final Map<ResourceId, List<ResourceId>> modules = new HashMap<>();
        for (final ResourceId resource : this.resources) {
            this.context.checkCancelled();
            final ModuleName name = table.nameOf(resource);
            final List<ResourceId> files = name == null ? List.of() : table.filesOf(name);
            if (files.size() > 1) {
                modules.put(files.getFirst(), files);
            }
        }
        return modules;
    }

    /**
     * Collects the modifiers that reach functions from sections and from definitions of the same path.
     */
    private void collectModifiers() {
        for (int rank = 0; rank < this.entries.size(); rank++) {
            for (final SectionDeclaration section : this.entries.get(rank).sections()) {
                this.context.checkCancelled();
                this.headers.add(section.path(), rank, Marks.of(section.modifiers()));
            }
        }
        for (int rank = 0; rank < this.items.size(); rank++) {
            for (final SectionItems.Item item : this.items.get(rank).items()) {
                this.context.checkCancelled();
                if (item.active() && item.kind().isFunction()) {
                    final Marks written = this.marks(item, rank);
                    if (!written.local()) {
                        this.functions.merge(item.path(), written, Marks::with);
                    }
                }
            }
        }
    }

    /**
     * Lists what one file contributes.
     *
     * @param graph the include graph
     * @param rank rank of the file
     * @return the keys, sections and visible files
     */
    @NotNull
    private KeyTable.FileKeys file(@NotNull final XiniSourceGraph graph, final int rank) {
        final FileEntries found = this.entries.get(rank);
        final Map<XiniPath, Slot> published = new TreeMap<>();
        final Map<XiniPath, Slot> local = new TreeMap<>();
        for (final Declaration declaration : found.declarations()) {
            this.context.checkCancelled();
            this.add(declaration, rank, published, local);
        }
        for (final XiniPath path : found.withheldPaths()) {
            this.context.checkCancelled();
            found.findWithheld(path).forEach(declaration -> this.add(declaration, rank, published, local));
        }
        final Set<XiniPath> inactive = new HashSet<>();
        for (final Declaration declaration : found.inactive()) {
            if (!declaration.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                inactive.add(declaration.path());
            }
        }
        for (final SectionItems.Item item : this.items.get(rank).items()) {
            this.context.checkCancelled();
            Marks marks = this.marks(item, rank);
            if (!item.active()) {
                if (!marks.local()) {
                    inactive.add(item.path());
                }
                continue;
            }
            final Marks others = item.kind().isFunction() && !marks.local() ? this.functions.get(item.path()) : null;
            marks = others == null ? marks : marks.with(others);
            final boolean declared = item.secret() || this.headers.at(item.path(), rank, false).secret();
            Slot.put(marks.local() ? local : published, new KeyTable.Item(item.path(), item.kind(), marks.local(),
                    marks.secret(), declared, marks.deprecated(), false, false), item.start());
        }
        published.keySet().forEach(inactive::remove);
        final List<KeyTable.Item> result = new ArrayList<>(published.size() + local.size());
        published.values().forEach(slot -> result.add(slot.item()));
        local.values().forEach(slot -> result.add(slot.item()));
        final List<Integer> visible = graph.visibleFrom(this.resources.get(rank)).stream()
                .map(this.ranks::get).filter(Objects::nonNull).sorted().toList();
        return new KeyTable.FileKeys(this.resources.get(rank), result, sections(found),
                inactive.stream().sorted().toList(), visible, found.isTruncated());
    }

    /**
     * Unites the written marks of an item with those of the sections around it.
     *
     * @param item the function or check
     * @param rank rank of the file
     * @return the marks; those of other files are left out for a {@code local} item
     */
    @NotNull
    private Marks marks(@NotNull final SectionItems.Item item, final int rank) {
        final Marks written = new Marks(item.local(), item.secret(), item.deprecated());
        final Marks own = this.headers.at(item.path(), rank, false).with(written);
        return own.local() ? own : this.headers.at(item.path(), rank, true).with(written);
    }

    /**
     * Adds a key.
     *
     * @param declaration the definition
     * @param rank rank of the file
     * @param published public definitions by path
     * @param local local definitions by path
     */
    private void add(@NotNull final Declaration declaration, final int rank,
                     @NotNull final Map<XiniPath, Slot> published, @NotNull final Map<XiniPath, Slot> local) {
        final boolean isLocal = declaration.effectiveModifiers().contains(XiniModifier.LOCAL);
        final boolean secret = declaration.isSecret()
                || this.headers.at(declaration.path(), rank, !isLocal).secret();
        final KeyTable.Kind kind = declaration.value() instanceof XiniValue.Script ? KeyTable.Kind.COMPUTED
                : KeyTable.Kind.DATA;
        // the effective modifiers carry marks of other files too, so only the written word and own headers count
        final boolean declared = declaration.modifiers().contains(XiniModifier.SECRET)
                || this.headers.at(declaration.path(), rank, false).secret();
        Slot.put(isLocal ? local : published, new KeyTable.Item(declaration.path(), kind, isLocal, secret, declared,
                null, declaration.effectiveModifiers().contains(XiniModifier.READ_ONLY),
                declaration.value() instanceof final XiniValue.Script script && namesAnother(script.script().source())),
                declaration.span().start());
    }

    /**
     * Reports whether the text of a computed value names something that it could depend on. The answer errs on the
     * side of a dependency, because it only decides whether a report offers the key.
     *
     * @param source the text of the script
     * @return {@code true} for a text with an anchor or a qualified name
     * @since 0.2.0
     */
    private static boolean namesAnother(@NotNull final String source) {
        return source.contains("self") || source.contains("root") || source.contains("super")
                || source.contains("::");
    }

    /**
     * Lists the written sections of a file.
     *
     * @param found entries of the file
     * @return the sections sorted by path
     */
    @NotNull
    private static List<KeyTable.Section> sections(@NotNull final FileEntries found) {
        final Map<XiniPath, Boolean> result = new TreeMap<>();
        for (final SectionDeclaration section : found.sections()) {
            result.merge(section.path(), section.modifiers().contains(XiniModifier.LOCAL), Boolean::logicalAnd);
        }
        return result.entrySet().stream().map(entry -> new KeyTable.Section(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * Couples a definition with its position, to find the last one of a path.
     *
     * @param item the definition
     * @param start offset of the definition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Slot(@NotNull KeyTable.Item item, int start) {

        /**
         * Stores a definition unless a later one is known. A secret mark, written or inherited, survives from both:
         * when one file writes a path twice and only one of the lines says {@code secret}, the path is secret,
         * whichever line comes last. Masking too much is the safe side.
         *
         * @param target definitions by path
         * @param item the definition
         * @param start its offset
         */
        static void put(@NotNull final Map<XiniPath, Slot> target, @NotNull final KeyTable.Item item,
                        final int start) {
            target.merge(item.path(), new Slot(item, start), (first, second) -> {
                final Slot later = second.start() >= first.start() ? second : first;
                final KeyTable.Item kept = later.item();
                final boolean secret = first.item().secret() || second.item().secret();
                final boolean declared = first.item().declaredSecret() || second.item().declaredSecret();
                return kept.secret() == secret && kept.declaredSecret() == declared ? later
                        : new Slot(new KeyTable.Item(kept.path(), kept.kind(), kept.local(), secret, declared,
                        kept.deprecated(), kept.readOnly(), kept.dependent()), later.start());
            });
        }
    }

    /**
     * Holds the modifiers that matter to a script.
     *
     * @param local whether only the own file sees the definition
     * @param secret whether the value is secret
     * @param deprecated the deprecation message, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Marks(boolean local, boolean secret, @Nullable String deprecated) {

        /**
         * Marks of an element without modifiers.
         */
        @NotNull private static final Marks NONE = new Marks(false, false, null);

        /**
         * Reads the marks of a modifier set.
         *
         * @param modifiers the set
         * @return its marks
         */
        @NotNull
        static Marks of(@NotNull final ModifierSet modifiers) {
            return modifiers.isEmpty() ? NONE : new Marks(modifiers.contains(XiniModifier.LOCAL),
                    modifiers.contains(XiniModifier.SECRET), KeyFactsBuilder.deprecation(modifiers));
        }

        /**
         * Unites two sets; the message of the other one wins, because it stands closer to the definition.
         *
         * @param other marks of a closer element
         * @return the union
         */
        @NotNull
        Marks with(@NotNull final Marks other) {
            return new Marks(this.local || other.local, this.secret || other.secret,
                    other.deprecated == null ? this.deprecated : other.deprecated);
        }
    }

    /**
     * Keeps the header modifiers of one path and of the longer ones.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scope {
        /**
         * Longer paths by their next segment.
         */
        @NotNull private final Map<String, Scope> children = new HashMap<>(2);
        /**
         * Marks by rank of the file that writes the header.
         */
        @NotNull private final Map<Integer, Marks> own = new HashMap<>(2);
        /**
         * Protective marks of all public headers of this path.
         */
        @NotNull private Marks shared = Marks.NONE;

        /**
         * Creates an empty scope.
         */
        Scope() {
        }

        /**
         * Adds one header.
         *
         * @param path path of the section
         * @param rank rank of the file
         * @param marks modifiers of the header
         */
        private void add(@NotNull final XiniPath path, final int rank, @NotNull final Marks marks) {
            if (marks.equals(Marks.NONE)) {
                return;
            }
            Scope scope = this;
            for (final String segment : path.segments()) {
                scope = scope.children.computeIfAbsent(segment, _ -> new Scope());
            }
            scope.own.merge(rank, marks, Marks::with);
            if (!marks.local()) {
                scope.shared = scope.shared.with(marks);
            }
        }

        /**
         * Unites the modifiers of the sections around a path.
         *
         * @param path path of an item
         * @param rank rank of the file that holds the item
         * @param others whether the public headers of other files count
         * @return the marks that the item inherits
         */
        @NotNull
        private Marks at(@NotNull final XiniPath path, final int rank, final boolean others) {
            Marks result = Marks.NONE;
            Scope scope = this;
            final List<String> segments = path.segments();
            for (int index = 0; index < segments.size() - 1; index++) {
                scope = scope.children.get(segments.get(index));
                if (scope == null) {
                    break;
                }
                result = result.with(others ? scope.shared : Marks.NONE).with(scope.own.getOrDefault(rank, Marks.NONE));
            }
            return result;
        }
    }
}
