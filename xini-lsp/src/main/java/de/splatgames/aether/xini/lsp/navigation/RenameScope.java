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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.ModuleDoors;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Collects every place of a name in every file that can read it.
 *
 * <p>The files are those of each load that can hold the name: the load of the requesting document and the loads of all
 * files, open or closed, that include a declaring file or a file in which something is changed. Without a folder of the
 * workspace only open files are searched. A search that cannot be complete refuses the rename.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameScope {

    /**
     * Largest number of loads that one rename reads.
     */
    static final int MAX_ROOTS = 256;

    /**
     * The time in seconds that the search for files may take.
     */
    static final int SECONDS = 5;

    /**
     * The word that stands for the type inside its own methods.
     */
    @NotNull
    private static final String SELF = "Self";

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The renamed target.
     */
    @NotNull
    private final NameTarget target;

    /**
     * The normalized name that the target has.
     */
    @NotNull
    private final String oldName;

    /**
     * The name that the target gets.
     */
    @NotNull
    private final String newName;

    /**
     * The file that the target cannot leave, or {@code null} when other files can use it.
     */
    @Nullable
    private final ResourceId only;

    /**
     * The roots of the searched loads, the requesting document first.
     */
    @NotNull
    private final Set<VfsPath> roots = new LinkedHashSet<>();

    /**
     * The places to write, by file and range.
     */
    @NotNull
    private final Map<ResourceId, Map<Long, NamePlace>> places = new LinkedHashMap<>();

    /**
     * Places that were found without a known meaning.
     */
    @NotNull
    private final List<NameObstacle> obstacles = new ArrayList<>();

    /**
     * The search behind include lines that are not active.
     */
    @NotNull
    private final InactiveIncludes behind;

    /**
     * Knows what the scripts declare under every condition.
     */
    @NotNull
    private final ConditionalItems conditional;

    /**
     * Files whose including files still have to be searched.
     */
    @NotNull
    private final ArrayDeque<ResourceId> waiting = new ArrayDeque<>();

    /**
     * Files that are searched as roots of their own after the present load: those with a place of a path, and those
     * behind include lines that are not active.
     */
    @NotNull
    private final ArrayDeque<VfsPath> further = new ArrayDeque<>();

    /**
     * Texts of scripts that spell the name and stay as they are.
     */
    @NotNull
    private final Set<NameText> texts = new LinkedHashSet<>();

    /**
     * Files that were given to the search.
     */
    @NotNull
    private final Set<ResourceId> asked = new LinkedHashSet<>();

    /**
     * Why the rename cannot be done, or {@code null} while nothing speaks against it.
     */
    @Nullable
    private RenameRefusal refusal;

    /**
     * Creates an empty scope.
     *
     * @param own the load of the requesting document
     * @param target the renamed target
     * @param oldName the normalized name that the target has
     * @param newName the name that it gets
     * @param spent tells whether the time for the search is over
     */
    private RenameScope(@NotNull final NavigationLoad own, @NotNull final NameTarget target,
                        @NotNull final String oldName, @NotNull final String newName,
                        @NotNull final BooleanSupplier spent) {
        this.context = own.context();
        this.target = target;
        this.oldName = oldName;
        this.newName = newName;
        this.behind = new InactiveIncludes(this.context, target, oldName, own.moduleName(NameTarget.home(target)),
                spent);
        this.conditional = new ConditionalItems(this.context, spent);
        this.only = NameTarget.onlyFile(own, target);
    }

    /**
     * Collects the places of a target.
     *
     * @param own the load of the requesting document
     * @param target the renamed target
     * @param file the file of the site under the caret
     * @param oldName the normalized name that the target has
     * @param newName the name that it gets
     * @param spent tells whether the time for the search is over
     * @return the scope; ask {@link #refusal()} first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static RenameScope of(@NotNull final NavigationLoad own, @NotNull final NameTarget target,
                          @NotNull final ResourceId file, @NotNull final String oldName, @NotNull final String newName,
                          @NotNull final BooleanSupplier spent) {
        final RenameScope scope = new RenameScope(own, target, oldName, newName, spent);
        scope.roots.add(scope.context.path());
        scope.visit(own);
        if (scope.only == null) {
            for (final ResourceId home : NameTarget.declaringFiles(own, target, file)) {
                scope.open(VfsPath.of(home));
                scope.ask(home);
            }
            scope.openReaders(NameTarget.declaringFiles(own, target, file), spent);
            scope.spread(spent);
        }
        scope.decide();
        return scope;
    }

    /**
     * Returns why the rename cannot be done.
     *
     * @return the refusal, or {@code null} when every place was found
     */
    @Nullable
    RenameRefusal refusal() {
        return this.refusal;
    }

    /**
     * Returns the roots of the loads that can hold the name.
     *
     * @return the roots, the requesting document first
     */
    @NotNull
    @Unmodifiable
    List<VfsPath> roots() {
        return List.copyOf(this.roots);
    }

    /**
     * Returns the places to write.
     *
     * @return the places by file, each file's in no particular order
     */
    @NotNull
    @Unmodifiable
    Map<ResourceId, List<NamePlace>> places() {
        final Map<ResourceId, List<NamePlace>> result = new LinkedHashMap<>();
        this.places.forEach((file, found) -> result.put(file, List.copyOf(found.values())));
        return Map.copyOf(result);
    }

    /**
     * Returns the texts of scripts that spell the name and may mean it.
     *
     * @return the texts in the order in which they were found
     */
    @NotNull
    @Unmodifiable
    List<NameText> texts() {
        return List.copyOf(this.texts);
    }

    /**
     * Says that the time for the search is over.
     *
     * @return the refusal, with the time and what it was enough for
     */
    @NotNull
    private RenameRefusal late() {
        return RenameRefusal.of("The search for this name took longer than " + SECONDS + " seconds. By then it had "
                + "read " + this.roots.size() + (this.roots.size() == 1 ? " file" : " files")
                + " and what they include, so nothing was renamed.");
    }

    /**
     * Says that a file that the search needs cannot be read.
     *
     * @param file the file
     * @return the refusal
     */
    @NotNull
    static RenameRefusal unread(@NotNull final String file) {
        return RenameRefusal.of("`" + file + "` may use this name and cannot be read, so nothing was renamed.");
    }

    /**
     * Searches the open documents that read a declaring file, as the references do: the files between such a document
     * and the declaring one need not stand in a folder of the workspace.
     *
     * @param homes the declaring files
     * @param spent tells whether the time is over
     */
    private void openReaders(@NotNull final Set<ResourceId> homes, @NotNull final BooleanSupplier spent) {
        final List<IncludingFiles.Open> open = IncludingFiles.open(this.context,
                (@NotNull final String file) -> this.refusal = unread(file));
        if (open == null) {
            return;
        }
        for (final IncludingFiles.Open document : open) {
            if (this.refusal != null || this.roots.contains(document.path())) {
                continue;
            }
            if (spent.getAsBoolean()) {
                this.refusal = this.late();
                return;
            }
            this.context.cancellation().checkCancelled();
            final boolean reads;
            try (NavigationLoad load = NavigationLoad.openOther(this.context, document.path())) {
                reads = load != null && homes.stream().anyMatch(home -> load.load().graph().find(home) != null);
            }
            if (reads) {
                this.open(document.path());
            }
        }
    }

    /**
     * Opens the loads of all including files until no file is changed whose including files are unknown.
     *
     * @param spent tells whether the time is over
     */
    private void spread(@NotNull final BooleanSupplier spent) {
        final List<IncludingFiles.Open> open = IncludingFiles.open(this.context,
                (@NotNull final String file) -> this.refusal = unread(file));
        if (open == null) {
            return;
        }
        final List<Path> folders = IncludingFiles.folders(this.context);
        while (this.refusal == null && !(this.waiting.isEmpty() && this.further.isEmpty())) {
            this.context.cancellation().checkCancelled();
            if (!this.further.isEmpty()) {
                if (spent.getAsBoolean()) {
                    this.refusal = this.late();
                    return;
                }
                this.open(this.further.remove(), true);
                continue;
            }
            final IncludingFiles.Found found = IncludingFiles.SHARED.find(VfsPath.of(this.waiting.remove()),
                    open, folders, this.context.cancellation(), spent);
            final long more = found.roots().stream().filter(root -> !this.roots.contains(root)).count();
            if (!found.complete()) {
                this.refusal = spent.getAsBoolean() ? this.late() : RenameRefusal.of(IncludingFiles.TOO_MANY
                        + ", so nothing was renamed.");
            } else if (found.unread() != null) {
                this.refusal = unread(UsesSearch.shown(found.unread()));
            } else if (this.roots.size() + more > MAX_ROOTS) {
                this.refusal = tooMany(this.roots.size() + more);
            }
            // whoever includes one of these files includes the asked one too, so the search has them already
            for (final VfsPath root : found.roots()) {
                this.asked.add(root.resource());
            }
            for (final VfsPath root : found.roots()) {
                if (this.refusal != null) {
                    return;
                }
                if (spent.getAsBoolean()) {
                    this.refusal = this.late();
                    return;
                }
                this.open(root);
            }
        }
    }

    /**
     * Says that more files can use the name than one rename reads.
     *
     * @param files how many were found
     * @return the refusal
     */
    @NotNull
    private static RenameRefusal tooMany(final long files) {
        return RenameRefusal.of("At least " + files + " files can use this name, and one rename reads at most "
                + MAX_ROOTS + ", so nothing was renamed.");
    }

    /**
     * Searches the load of one more root.
     *
     * @param root the root, which may be known already
     */
    private void open(@NotNull final VfsPath root) {
        this.open(root, false);
    }

    /**
     * Searches the load of one more root.
     *
     * @param root the root, which may be known already
     * @param optional whether a root that does not exist is passed over
     */
    private void open(@NotNull final VfsPath root, final boolean optional) {
        if (this.refusal != null || !this.roots.add(root)) {
            return;
        }
        if (this.roots.size() > MAX_ROOTS) {
            this.refusal = tooMany(this.roots.size());
            return;
        }
        this.context.cancellation().checkCancelled();
        try (NavigationLoad load = NavigationLoad.openOther(this.context, root)) {
            if (load == null) {
                final Path path = root.resource().toPath();
                if (optional && (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS))) {
                    this.roots.remove(root);
                    return;
                }
                this.refusal = unread(UsesSearch.shown(root));
                return;
            }
            this.visit(load);
        }
    }

    /**
     * Collects what one load holds of a segment of a path.
     *
     * <p>Paths of the same text are the same key in every load that reads both files. A file that stands behind an
     * include line that is not active is therefore searched and changed like every other one.
     *
     * @param load the load
     * @param segment the renamed segment
     */
    private void visit(@NotNull final NavigationLoad load, @NotNull final NameTarget.SegmentTarget segment) {
        for (final NamePlace place : RenamePaths.collect(load, segment, this.newName, this.obstacles,
                this.texts, this.conditional)) {
            this.places.computeIfAbsent(place.file(), _ -> new LinkedHashMap<>())
                    .putIfAbsent(place.range().packed(), place);
            this.ask(place.file());
            this.further.add(VfsPath.of(place.file()));
        }
        this.further.addAll(InactiveIncludes.targets(load));
    }

    /**
     * Collects the places of a module name in a load: the {@code #module} line of every file of the module and every
     * path that leads to the module. A file of another module, or a stranger with the same name, keeps its own.
     *
     * @param load the load
     * @param module the module
     */
    private void visit(@NotNull final NavigationLoad load, @NotNull final NameTarget.ModuleTarget module) {
        final Set<ResourceId> members = new LinkedHashSet<>(ModuleDoors.siblings(load.load(), module.resource()));
        members.add(module.resource());
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId file = document.unit().resource();
            if (file == null) {
                continue;
            }
            for (final Site site : load.index(file).all()) {
                final boolean named = site instanceof final Site.HeaderName header
                        ? header.module() && header.name().equals(module.name()) && members.contains(file)
                        : site instanceof final Site.ModulePart part && part.module().equals(module.name())
                        && part.target() != null && members.contains(part.target());
                final NamePlace place = named
                        ? NamePlace.of(load, site, module, this.oldName, this.newName) : null;
                if (place != null) {
                    this.places.computeIfAbsent(place.file(), _ -> new LinkedHashMap<>())
                            .putIfAbsent(place.range().packed(), place);
                    this.ask(place.file());
                }
            }
        }
    }

    /**
     * Collects what one load holds.
     *
     * @param load the load
     */
    private void visit(@NotNull final NavigationLoad load) {
        if (this.target instanceof final NameTarget.SegmentTarget segment) {
            this.visit(load, segment);
            return;
        }
        if (this.target instanceof final NameTarget.SymbolTarget symbol) {
            final Map<Long, NamePlace> found = this.places.computeIfAbsent(symbol.resource(),
                    _ -> new LinkedHashMap<>());
            for (final NamePlace place : RenameSymbols.collect(load, symbol, this.newName, this.obstacles)) {
                found.put(place.range().packed(), place);
            }
            return;
        }
        if (this.target instanceof final NameTarget.ModuleTarget module) {
            this.visit(load, module);
            return;
        }
        final Map<ResourceId, XiniLevel> levels = new HashMap<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource != null) {
                levels.put(resource, document.level());
            }
        }
        for (final Site site : TargetSites.in(load, this.target)) {
            final NamePlace place = NamePlace.of(load, site, this.target, this.oldName, this.newName);
            if (place == null) {
                if (ScriptIdentifiers.normalize(load.text(site.file(), site.nameSpan())).equals(SELF)) {
                    // the word stands for the type and stays right under every name
                    continue;
                }
                this.refusal = new NameObstacle(site.file(), site.nameSpan().range(),
                        load.load().locate(site.nameSpan()), "A place in `" + UsesSearch.shown(VfsPath.of(site.file()))
                        + "` uses `" + this.oldName + "` and cannot be changed, so nothing was renamed.", true)
                        .refusal();
                return;
            }
            if (levels.get(place.file()) == XiniLevel.INI) {
                this.refusal = RenameRefusal.of("`" + this.oldName + "` also stands in this INI file, in which "
                        + "nothing is renamed.").withPlace(place.host());
                return;
            }
            this.places.computeIfAbsent(place.file(), _ -> new LinkedHashMap<>())
                    .putIfAbsent(place.range().packed(), place);
            this.ask(place.file());
        }
        this.obstacles.addAll(NameScan.in(load, this.target, this.oldName, this.newName, this.only));
        // a name that cannot leave its file means nothing in another one
        if (this.only == null && !this.behind.collect(load, this.obstacles)) {
            this.refusal = this.behind.isFull() ? RenameRefusal.of("More than " + InactiveIncludes.MAX_FILES
                    + " files stand behind include lines that are not active, which is more than one rename reads, so "
                    + "nothing was renamed.") : this.late();
        }
    }

    /**
     * Notes a file whose including files have to be searched.
     *
     * @param file the file
     */
    private void ask(@NotNull final ResourceId file) {
        if (this.asked.add(file)) {
            this.waiting.add(file);
        }
    }

    /**
     * Refuses for the first place in the way. One whose meaning another load knows is none, unless it is firm.
     */
    private void decide() {
        for (final NameObstacle obstacle : this.obstacles) {
            if (this.refusal != null) {
                return;
            }
            final TextRange range = obstacle.range();
            if (obstacle.firm() || !this.places.getOrDefault(obstacle.file(), Map.of()).containsKey(range.packed())) {
                this.refusal = obstacle.refusal();
            }
        }
    }
}
